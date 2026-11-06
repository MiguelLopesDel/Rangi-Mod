package io.github.miguellopesdel.rangi.revelation;

import com.mojang.datafixers.util.Pair;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.RevelationGuidePacket;
import io.github.miguellopesdel.rangi.network.RevelationInfoPacket;
import io.github.miguellopesdel.rangi.network.RevelationRevealPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureSpawnOverride;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas;
import io.github.miguellopesdel.rangi.beyond.BeyondWorlds;
import io.github.miguellopesdel.rangi.firmament.Hyperspace;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The far-seeing side of Revelation: where a creature is born (from the spawn lists of biomes
 * and structures, other mods' additions included), where an item comes from (every loot table
 * that can give it) and where a structure stands (the same search the game's own locator uses).
 * This mod's own structures are never shown.
 */
public final class Seeker {
    /** Three times the game's own locator (biomes sampled more coarsely to keep it quick). */
    private static final int STRUCTURE_CHUNKS = 300, BIOME_RADIUS = 20000, BIOME_STEP = 64, BIOME_Y_STEP = 64;
    /** Living creatures already in the world are looked for this far first. */
    private static final double LIVING_RADIUS = 2048.0;
    /** Blocks that drop the item are looked for in the loaded world this far. */
    private static final int DROP_BLOCK_RADIUS = 160;
    private static final int LIST_MAX = 8;

    private Seeker() {
    }

    // ------------------------------------------------------------------ catalog

    /** What the search screen needs from the server: structures and which entries have a known source. */
    public record Catalog(List<ResourceLocation> structures, List<ResourceLocation> naturalMobs, List<ResourceLocation> droppedItems) { }

    private static Object catalogFor;
    private static Catalog catalog;

    public static synchronized Catalog catalog(MinecraftServer server) {
        Object key = server.getLootData();
        if (catalog != null && catalogFor == key) return catalog;
        Registry<Structure> structures = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        List<ResourceLocation> visible = structures.keySet().stream().filter(Seeker::visible).sorted().toList();
        Set<ResourceLocation> mobs = new HashSet<>();
        Registry<Biome> biomes = server.registryAccess().registryOrThrow(Registries.BIOME);
        for (Biome biome : biomes) {
            for (MobCategory category : MobCategory.values()) {
                for (MobSpawnSettings.SpawnerData data : biome.getMobSettings().getMobs(category).unwrap()) mobs.add(EntityType.getKey(data.type));
            }
        }
        for (Map.Entry<ResourceKey<Structure>, Structure> e : structures.entrySet()) {
            if (!visible(e.getKey().location())) continue;
            for (StructureSpawnOverride override : e.getValue().getModifiedStructureSettings().spawnOverrides().values()) {
                for (MobSpawnSettings.SpawnerData data : override.spawns().unwrap()) mobs.add(EntityType.getKey(data.type));
            }
        }
        LootIndex.Index loot = LootIndex.get(server);
        List<ResourceLocation> items = loot.byItem().keySet().stream().map(ForgeRegistries.ITEMS::getKey).filter(java.util.Objects::nonNull).sorted().toList();
        // the places of the hyperversal space are sought like structures
        List<ResourceLocation> places = new ArrayList<>(visible);
        for (BeyondAtlas.Kind k : BeyondAtlas.Kind.values()) places.add(BeyondAtlas.seekId(k));
        catalog = new Catalog(places, mobs.stream().sorted().toList(), items);
        catalogFor = key;
        return catalog;
    }

    /** This mod's own structures stay hidden. */
    public static boolean visible(ResourceLocation structure) {
        return !Rangi.MOD_ID.equals(structure.getNamespace());
    }

    public static boolean valid(MinecraftServer server, Revelation.Kind kind, ResourceLocation id) {
        if (id == null) return false;
        return switch (kind) {
            case BLOCK -> ForgeRegistries.BLOCKS.containsKey(id);
            case ITEM -> ForgeRegistries.ITEMS.containsKey(id);
            case MOB -> ForgeRegistries.ENTITY_TYPES.containsKey(id) && living(ForgeRegistries.ENTITY_TYPES.getValue(id));
            case STRUCTURE -> BeyondAtlas.seekKind(id) != null
                    || (visible(id) && server.registryAccess().registryOrThrow(Registries.STRUCTURE).containsKey(id));
            case PLAYER -> Finder.playerOf(server, id) != null;
        };
    }

    @SuppressWarnings("unchecked")
    public static boolean living(EntityType<?> type) {
        return type != null && type != EntityType.PLAYER && DefaultAttributes.hasSupplier((EntityType<? extends LivingEntity>) type);
    }

    // ------------------------------------------------------------------ where a creature is born

    /** A biome or a structure where the creature appears naturally. */
    record Birthplace(Holder<Biome> biome, Holder<Structure> structure, MobSpawnSettings.SpawnerData data) { }

    static List<Birthplace> birthplaces(MinecraftServer server, EntityType<?> type) {
        List<Birthplace> out = new ArrayList<>();
        Registry<Biome> biomes = server.registryAccess().registryOrThrow(Registries.BIOME);
        for (Holder.Reference<Biome> biome : biomes.holders().toList()) {
            for (MobCategory category : MobCategory.values()) {
                for (MobSpawnSettings.SpawnerData data : biome.value().getMobSettings().getMobs(category).unwrap()) {
                    if (data.type == type) out.add(new Birthplace(biome, null, data));
                }
            }
        }
        Registry<Structure> structures = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (Holder.Reference<Structure> s : structures.holders().toList()) {
            if (!visible(s.key().location())) continue;
            for (StructureSpawnOverride override : s.value().getModifiedStructureSettings().spawnOverrides().values()) {
                for (MobSpawnSettings.SpawnerData data : override.spawns().unwrap()) {
                    if (data.type == type) out.add(new Birthplace(null, s, data));
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ where an item comes from

    /** Every known source of an item, sorted by kind. */
    record Sources(Set<Block> blocks, Set<EntityType<?>> mobs, Set<ResourceLocation> chests, List<Holder<Structure>> structures,
                   Set<ResourceLocation> other) {
        boolean empty() {
            return blocks.isEmpty() && mobs.isEmpty() && chests.isEmpty() && other.isEmpty();
        }
    }

    static Sources sources(MinecraftServer server, Item item) {
        Set<ResourceLocation> tables = LootIndex.get(server).tablesFor(item);
        Set<Block> blocks = new LinkedHashSet<>();
        for (Block block : ForgeRegistries.BLOCKS) if (tables.contains(block.getLootTable())) blocks.add(block);
        Set<EntityType<?>> mobs = new LinkedHashSet<>();
        for (EntityType<?> type : ForgeRegistries.ENTITY_TYPES) {
            if (!living(type)) continue;
            ResourceLocation own = type.getDefaultLootTable();
            ResourceLocation key = EntityType.getKey(type);
            String variants = "entities/" + key.getPath() + "/"; // e.g. one table per sheep colour
            for (ResourceLocation t : tables) {
                if (t.equals(own) || (t.getNamespace().equals(key.getNamespace()) && t.getPath().startsWith(variants))) {
                    mobs.add(type);
                    break;
                }
            }
        }
        Set<ResourceLocation> chests = new LinkedHashSet<>(), other = new LinkedHashSet<>();
        Set<ResourceLocation> blockTables = new HashSet<>();
        for (Block b : blocks) blockTables.add(b.getLootTable());
        Set<ResourceLocation> mobTables = new HashSet<>();
        for (EntityType<?> m : mobs) mobTables.add(m.getDefaultLootTable());
        Registry<Structure> registry = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        List<Holder<Structure>> structures = new ArrayList<>();
        for (ResourceLocation t : tables) {
            if (blockTables.contains(t) || mobTables.contains(t) || t.getPath().startsWith("blocks/") || t.getPath().startsWith("entities/")) continue;
            List<Holder<Structure>> found = structuresForChest(t, registry);
            if (!found.isEmpty()) {
                chests.add(t);
                for (Holder<Structure> s : found) if (!structures.contains(s)) structures.add(s);
            } else {
                other.add(t);
            }
        }
        return new Sources(blocks, mobs, chests, structures, other);
    }

    /** Vanilla chest tables whose name does not match their structure's. */
    private static final Map<String, String> CHEST_ALIASES = Map.of(
            "nether_bridge", "fortress",
            "jungle_temple", "jungle_pyramid",
            "woodland_mansion", "mansion",
            "underwater_ruin", "ocean_ruin",
            "abandoned_mineshaft", "mineshaft",
            "desert_well", "",
            "simple_dungeon", "",
            "spawn_bonus_chest", "");

    /**
     * The structures a chest (or dig-site) table belongs to, read from the names: tables are
     * almost always named after their structure ({@code chests/<structure>_<room>}). The
     * longest leading part of the name that names structures of the same namespace wins.
     */
    public static List<Holder<Structure>> structuresForChest(ResourceLocation table, Registry<Structure> registry) {
        String path = table.getPath();
        int slash = path.indexOf('/');
        if (slash < 0) return List.of();
        String rest = path.substring(slash + 1);
        String group = path.substring(0, slash);
        if (!group.equals("chests") && !group.equals("archaeology")) return List.of();
        for (Map.Entry<String, String> alias : CHEST_ALIASES.entrySet()) {
            if (rest.startsWith(alias.getKey()) && "minecraft".equals(table.getNamespace())) {
                if (alias.getValue().isEmpty()) return List.of();
                rest = alias.getValue() + rest.substring(alias.getKey().length());
                break;
            }
        }
        String[] tokens = rest.replace('/', '_').split("_");
        List<Holder.Reference<Structure>> all = registry.holders().filter(h -> visible(h.key().location())).toList();
        for (int k = tokens.length; k >= 1; k--) {
            String candidate = String.join("_", java.util.Arrays.copyOf(tokens, k));
            if (candidate.length() < 4) break;
            List<Holder<Structure>> matches = new ArrayList<>();
            for (Holder.Reference<Structure> h : all) {
                ResourceLocation id = h.key().location();
                if (!id.getNamespace().equals(table.getNamespace())) continue;
                String s = id.getPath();
                if (s.equals(candidate) || s.startsWith(candidate + "_") || s.startsWith(candidate + "/") || s.endsWith("/" + candidate)) matches.add(h);
            }
            if (!matches.isEmpty()) return matches;
        }
        return List.of();
    }

    // ------------------------------------------------------------------ the info panel

    public static void sendInfo(ServerPlayer player, Revelation.Kind kind, ResourceLocation id) {
        List<Component> lines = switch (kind) {
            case BLOCK -> blockInfo(player, id);
            case MOB -> mobInfo(player, id);
            case ITEM -> itemInfo(player, id);
            case STRUCTURE -> structureInfo(player, id);
            case PLAYER -> {
                ServerPlayer target = Finder.playerOf(player.server, id);
                yield target == null ? List.<Component>of() : Finder.info(player, target);
            }
        };
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new RevelationInfoPacket(kind.ordinal(), id, lines));
    }

    private static List<Component> blockInfo(ServerPlayer player, ResourceLocation id) {
        Block block = ForgeRegistries.BLOCKS.getValue(id);
        List<Component> lines = new ArrayList<>();
        if (block == null) return lines;
        float hardness = block.defaultBlockState().getDestroySpeed(player.level(), BlockPos.ZERO);
        lines.add(heading("rangi.revelation.info.hardness"));
        lines.add(hardness < 0 ? Component.translatable("rangi.revelation.info.unbreakable").withStyle(ChatFormatting.LIGHT_PURPLE)
                : Component.literal(String.format(Locale.ROOT, "%.1f", hardness)).withStyle(ChatFormatting.WHITE));
        Set<Item> drops = LootIndex.get(player.server).itemsOf(block.getLootTable());
        lines.add(heading("rangi.revelation.info.drops"));
        if (drops.isEmpty()) lines.add(muted("rangi.revelation.info.drops_itself"));
        else lines.addAll(names(drops.stream().map(Item::getDescription).toList()));
        int light = block.defaultBlockState().getLightEmission();
        if (light > 0) {
            lines.add(heading("rangi.revelation.info.light"));
            lines.add(Component.literal(String.valueOf(light)).withStyle(ChatFormatting.YELLOW));
        }
        return lines;
    }

    private static List<Component> mobInfo(ServerPlayer player, ResourceLocation id) {
        EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(id);
        List<Component> lines = new ArrayList<>();
        if (type == null) return lines;
        lines.add(heading("rangi.revelation.info.category"));
        lines.add(Component.translatable("rangi.revelation.category." + type.getCategory().getName()).withStyle(ChatFormatting.WHITE));
        List<Birthplace> births = birthplaces(player.server, type);
        Map<ResourceKey<Level>, List<Component>> byDimension = new LinkedHashMap<>();
        List<Component> structures = new ArrayList<>();
        int minGroup = Integer.MAX_VALUE, maxGroup = 0;
        for (Birthplace b : births) {
            minGroup = Math.min(minGroup, b.data().minCount);
            maxGroup = Math.max(maxGroup, b.data().maxCount);
            if (b.structure() != null) {
                Component name = structureName(b.structure().unwrapKey().orElseThrow().location());
                if (!structures.contains(name)) structures.add(name);
                continue;
            }
            ResourceKey<Level> dim = dimensionOf(player.server, b.biome());
            List<Component> list = byDimension.computeIfAbsent(dim, k -> new ArrayList<>());
            Component name = biomeName(b.biome());
            if (!list.contains(name)) list.add(name);
        }
        if (births.isEmpty()) {
            lines.add(heading("rangi.revelation.info.born"));
            lines.add(muted("rangi.revelation.info.no_natural"));
        } else {
            for (Map.Entry<ResourceKey<Level>, List<Component>> e : byDimension.entrySet()) {
                lines.add(Component.translatable("rangi.revelation.info.born_in", dimensionName(e.getKey())).withStyle(ChatFormatting.GRAY));
                lines.addAll(names(e.getValue()));
            }
            if (!structures.isEmpty()) {
                lines.add(heading("rangi.revelation.info.born_structures"));
                lines.addAll(names(structures));
            }
            lines.add(heading("rangi.revelation.info.group"));
            lines.add(Component.literal(minGroup == maxGroup ? String.valueOf(minGroup) : minGroup + "–" + maxGroup).withStyle(ChatFormatting.WHITE));
            if (type.getCategory() == MobCategory.MONSTER) lines.add(muted("rangi.revelation.info.dark"));
        }
        int alive = player.serverLevel().getEntitiesOfClass(LivingEntity.class, new AABB(player.blockPosition()).inflate(LIVING_RADIUS),
                e -> e.getType() == type && e.isAlive()).size();
        if (alive > 0) {
            lines.add(heading("rangi.revelation.info.alive"));
            lines.add(Component.literal(String.valueOf(alive)).withStyle(ChatFormatting.GREEN));
        }
        Set<Item> drops = LootIndex.get(player.server).itemsOf(type.getDefaultLootTable());
        if (!drops.isEmpty()) {
            lines.add(heading("rangi.revelation.info.drops"));
            lines.addAll(names(drops.stream().map(Item::getDescription).toList()));
        }
        return lines;
    }

    private static List<Component> itemInfo(ServerPlayer player, ResourceLocation id) {
        Item item = ForgeRegistries.ITEMS.getValue(id);
        List<Component> lines = new ArrayList<>();
        if (item == null) return lines;
        Sources s = sources(player.server, item);
        if (s.empty()) {
            lines.add(muted("rangi.revelation.info.no_source"));
            return lines;
        }
        if (!s.blocks().isEmpty()) {
            lines.add(heading("rangi.revelation.info.from_blocks"));
            lines.addAll(names(s.blocks().stream().map(Block::getName).map(c -> (Component) c).toList()));
        }
        if (!s.mobs().isEmpty()) {
            lines.add(heading("rangi.revelation.info.from_mobs"));
            lines.addAll(names(s.mobs().stream().map(EntityType::getDescription).toList()));
        }
        if (!s.structures().isEmpty()) {
            lines.add(heading("rangi.revelation.info.from_chests"));
            lines.addAll(names(s.structures().stream().map(h -> structureName(h.unwrapKey().orElseThrow().location())).toList()));
        }
        if (!s.other().isEmpty()) {
            lines.add(heading("rangi.revelation.info.from_other"));
            lines.addAll(names(s.other().stream().map(Seeker::tableName).toList()));
        }
        return lines;
    }

    private static List<Component> structureInfo(ServerPlayer player, ResourceLocation id) {
        List<Component> lines = new ArrayList<>();
        BeyondAtlas.Kind place = BeyondAtlas.seekKind(id);
        if (place != null) {
            lines.add(heading("rangi.revelation.info.dimensions"));
            lines.addAll(names(List.of(dimensionName(Hyperspace.SPACE))));
            lines.add(muted("rangi.revelation.info.beyond_place"));
            return lines;
        }
        Registry<Structure> registry = player.server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Holder<Structure> holder = registry.getHolder(ResourceKey.create(Registries.STRUCTURE, id)).orElse(null);
        if (holder == null) return lines;
        List<Component> dims = new ArrayList<>();
        for (ServerLevel level : player.server.getAllLevels()) if (generates(level, holder)) dims.add(dimensionName(level.dimension()));
        lines.add(heading("rangi.revelation.info.dimensions"));
        if (dims.isEmpty()) lines.add(muted("rangi.revelation.info.not_generated"));
        else lines.addAll(names(dims));
        HolderSet<Biome> biomes = holder.value().biomes();
        if (biomes.size() > 0) {
            lines.add(heading("rangi.revelation.info.biomes"));
            lines.addAll(names(biomes.stream().map(Seeker::biomeName).toList()));
        }
        List<Component> own = new ArrayList<>();
        for (StructureSpawnOverride o : holder.value().getModifiedStructureSettings().spawnOverrides().values()) {
            for (MobSpawnSettings.SpawnerData d : o.spawns().unwrap()) if (!own.contains(d.type.getDescription())) own.add(d.type.getDescription());
        }
        if (!own.isEmpty()) {
            lines.add(heading("rangi.revelation.info.own_mobs"));
            lines.addAll(names(own));
        }
        return lines;
    }

    // ------------------------------------------------------------------ locating

    public static void locate(ServerPlayer player, Revelation.Kind kind, ResourceLocation id) {
        switch (kind) {
            case MOB -> {
                EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(id);
                if (type != null && living(type)) locateMob(player, type);
            }
            case ITEM -> {
                Item item = ForgeRegistries.ITEMS.getValue(id);
                if (item != null) locateItem(player, item);
            }
            case STRUCTURE -> {
                BeyondAtlas.Kind place = BeyondAtlas.seekKind(id);
                if (place != null) {
                    locatePlace(player, place);
                    return;
                }
                Registry<Structure> registry = player.server.registryAccess().registryOrThrow(Registries.STRUCTURE);
                registry.getHolder(ResourceKey.create(Registries.STRUCTURE, id)).ifPresent(h -> {
                    if (!locateStructures(player, List.of(h), structureName(id))) elsewhere(player, List.of(h), structureName(id));
                });
            }
            default -> { }
        }
    }

    /** A spot found for the guide. */
    private record Found(Vec3 pos, Component label, boolean exact) { }

    /** How many rings of cells of the space are searched for a kind of place (about 190 000 blocks out). */
    private static final int PLACE_RINGS = 60;

    /**
     * The nearest place of that kind in the hyperversal space. From out there the guide points
     * straight at it; from anywhere else the search starts above where one stands (a rift comes
     * out right over it), the guide waits for the space, and one is told where to head.
     */
    private static void locatePlace(ServerPlayer player, BeyondAtlas.Kind kind) {
        long atlas = BeyondWorlds.atlas(player.server);
        boolean inSpace = Hyperspace.isSpace(player.level());
        Vec3 from = inSpace ? player.position() : new Vec3(player.getX(), Hyperspace.RETURN_Y, player.getZ());
        BeyondAtlas.Place p = BeyondAtlas.nearestOfKind(atlas, from, kind, PLACE_RINGS);
        Component name = Component.translatable("rangi.beyond.kind." + kind.id());
        if (p == null) {
            tell(player, Component.translatable("rangi.revelation.guide.place_none", name));
            return;
        }
        Component label = Component.translatable("rangi.revelation.guide.place", name);
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new RevelationGuidePacket(Hyperspace.SPACE.location(), p.centre(), label, true));
        int distance = (int) Math.max(0, p.centre().distanceTo(from) - p.captureRadius());
        if (inSpace) {
            tell(player, Component.translatable("rangi.revelation.guide.found", label, distance));
        } else {
            tell(player, Component.translatable("rangi.revelation.guide.place_elsewhere", name,
                    (int) Math.floor(p.centre().x), (int) Math.floor(p.centre().z), distance));
        }
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.0F, 0.8F);
    }

    private static void locateMob(ServerPlayer player, EntityType<?> type) {
        Component name = type.getDescription();
        LivingEntity alive = nearestLiving(player, e -> e.getType() == type);
        if (alive != null) {
            guide(player, new Found(alive.position(), Component.translatable("rangi.revelation.guide.alive", name), true));
            return;
        }
        Found born = birthplace(player, type, name);
        if (born != null) {
            guide(player, born);
            return;
        }
        // Not in this world: say where else it is born, if anywhere.
        for (Birthplace b : birthplaces(player.server, type)) {
            if (b.biome() == null) continue;
            ResourceKey<Level> dim = dimensionOf(player.server, b.biome());
            if (dim != null && dim != player.level().dimension()) {
                tell(player, Component.translatable("rangi.revelation.guide.other_dimension", name, biomeName(b.biome()), dimensionName(dim)));
                return;
            }
        }
        tell(player, Component.translatable("rangi.revelation.guide.never_born", name));
    }

    /** The nearest biome or structure in the caster's world where the creature is born. */
    private static Found birthplace(ServerPlayer player, EntityType<?> type, Component name) {
        ServerLevel level = player.serverLevel();
        List<Birthplace> births = birthplaces(player.server, type);
        Set<Holder<Biome>> here = level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes();
        Set<ResourceKey<Biome>> wanted = new HashSet<>();
        List<Holder<Structure>> structures = new ArrayList<>();
        for (Birthplace b : births) {
            if (b.biome() != null && here.contains(b.biome())) b.biome().unwrapKey().ifPresent(wanted::add);
            if (b.structure() != null && generates(level, b.structure())) structures.add(b.structure());
        }
        Found best = null;
        if (!structures.isEmpty()) {
            Pair<BlockPos, Holder<Structure>> s = level.getChunkSource().getGenerator()
                    .findNearestMapStructure(level, HolderSet.direct(structures), player.blockPosition(), STRUCTURE_CHUNKS, false);
            if (s != null) best = new Found(Vec3.atCenterOf(s.getFirst()), Component.translatable("rangi.revelation.guide.born_at", name,
                    structureName(s.getSecond().unwrapKey().orElseThrow().location())), false);
        }
        if (!wanted.isEmpty()) {
            Holder<Biome> current = level.getBiome(player.blockPosition());
            if (current.unwrapKey().map(wanted::contains).orElse(false)) {
                // Standing in it already: the guide has nowhere to point, only something to say.
                return new Found(player.position(), Component.translatable("rangi.revelation.guide.born_here", name, biomeName(current)), false);
            }
            Pair<BlockPos, Holder<Biome>> b = level.findClosestBiome3d(h -> h.unwrapKey().map(wanted::contains).orElse(false),
                    player.blockPosition(), BIOME_RADIUS, BIOME_STEP, BIOME_Y_STEP);
            if (b != null) {
                Found f = new Found(Vec3.atCenterOf(b.getFirst()), Component.translatable("rangi.revelation.guide.born_at", name, biomeName(b.getSecond())), false);
                if (best == null || f.pos().distanceToSqr(player.position()) < best.pos().distanceToSqr(player.position())) best = f;
            }
        }
        return best;
    }

    private static void locateItem(ServerPlayer player, Item item) {
        Component name = item.getDescription();
        Sources s = sources(player.server, item);
        if (s.empty()) {
            tell(player, Component.translatable("rangi.revelation.guide.no_source", name));
            return;
        }
        Vec3 here = player.position();
        Found best = null;
        if (!s.blocks().isEmpty()) {
            List<BlockPos> blocks = Mining.scan(player.serverLevel(), player.blockPosition(), DROP_BLOCK_RADIUS, Mining.REVEAL_CAP,
                    st -> s.blocks().contains(st.getBlock()));
            if (!blocks.isEmpty()) {
                RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                        new RevelationRevealPacket(blocks.stream().mapToLong(BlockPos::asLong).toArray(), Mining.REVEAL_TICKS));
                BlockPos p = blocks.get(0);
                best = new Found(Vec3.atCenterOf(p), Component.translatable("rangi.revelation.guide.drop_block", name,
                        player.level().getBlockState(p).getBlock().getName()), true);
            }
        }
        if (!s.mobs().isEmpty()) {
            LivingEntity mob = nearestLiving(player, e -> s.mobs().contains(e.getType()));
            if (mob != null && (best == null || mob.position().distanceToSqr(here) < best.pos().distanceToSqr(here))) {
                best = new Found(mob.position(), Component.translatable("rangi.revelation.guide.drop_mob", name, mob.getType().getDescription()), true);
            }
        }
        if (best == null && !s.structures().isEmpty()) {
            ServerLevel level = player.serverLevel();
            List<Holder<Structure>> here2 = s.structures().stream().filter(h -> generates(level, h)).toList();
            if (!here2.isEmpty()) {
                Pair<BlockPos, Holder<Structure>> found = level.getChunkSource().getGenerator()
                        .findNearestMapStructure(level, HolderSet.direct(here2), player.blockPosition(), STRUCTURE_CHUNKS, false);
                if (found != null) best = new Found(Vec3.atCenterOf(found.getFirst()), Component.translatable("rangi.revelation.guide.drop_chest", name,
                        structureName(found.getSecond().unwrapKey().orElseThrow().location())), false);
            }
        }
        if (best == null) {
            for (EntityType<?> mob : s.mobs()) {
                Found born = birthplace(player, mob, mob.getDescription());
                if (born != null) {
                    best = new Found(born.pos(), Component.translatable("rangi.revelation.guide.drop_mob", name, mob.getDescription()), false);
                    break;
                }
            }
        }
        if (best != null) {
            guide(player, best);
            return;
        }
        if (!s.structures().isEmpty() && elsewhere(player, s.structures(), name)) return;
        if (!s.other().isEmpty()) {
            tell(player, Component.translatable("rangi.revelation.guide.drop_other", name, tableName(s.other().iterator().next())));
            return;
        }
        tell(player, Component.translatable("rangi.revelation.guide.not_here", name));
    }

    /** Guides to the nearest of these structures in the caster's world; false if there is none. */
    private static boolean locateStructures(ServerPlayer player, List<Holder<Structure>> structures, Component name) {
        ServerLevel level = player.serverLevel();
        List<Holder<Structure>> here = structures.stream().filter(h -> generates(level, h)).toList();
        if (here.isEmpty()) return false;
        Pair<BlockPos, Holder<Structure>> found = level.getChunkSource().getGenerator()
                .findNearestMapStructure(level, HolderSet.direct(here), player.blockPosition(), STRUCTURE_CHUNKS, false);
        if (found == null) return false;
        guide(player, new Found(Vec3.atCenterOf(found.getFirst()), name, false));
        return true;
    }

    /** Says in which other world these structures are, when not in this one. */
    private static boolean elsewhere(ServerPlayer player, List<Holder<Structure>> structures, Component name) {
        for (ServerLevel level : player.server.getAllLevels()) {
            if (level == player.level()) continue;
            for (Holder<Structure> h : structures) {
                if (generates(level, h)) {
                    tell(player, Component.translatable("rangi.revelation.guide.structure_elsewhere", name, dimensionName(level.dimension())));
                    return true;
                }
            }
        }
        tell(player, Component.translatable("rangi.revelation.guide.not_here", name));
        return false;
    }

    private static LivingEntity nearestLiving(ServerPlayer player, Predicate<LivingEntity> test) {
        return player.serverLevel().getEntitiesOfClass(LivingEntity.class, new AABB(player.blockPosition()).inflate(LIVING_RADIUS),
                        e -> e != player && e.isAlive() && test.test(e))
                .stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(player))).orElse(null);
    }

    /** Below this distance there is nothing to guide to: the caster is already there. */
    private static final double ARRIVED = 6.0;

    private static void guide(ServerPlayer player, Found found) {
        if (found.pos().distanceTo(player.position()) < ARRIVED) {
            tell(player, found.label());
            return;
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new RevelationGuidePacket(player.level().dimension().location(), found.pos(), found.label(), found.exact()));
        int distance = (int) found.pos().distanceTo(player.position());
        tell(player, Component.translatable("rangi.revelation.guide.found", found.label(), distance));
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.0F, 1.2F);
    }

    private static void tell(ServerPlayer player, Component message) {
        player.displayClientMessage(message.copy().withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

    // ------------------------------------------------------------------ worlds and names

    /** Whether this world can generate the structure at all. */
    static boolean generates(ServerLevel level, Holder<Structure> structure) {
        for (Holder<StructureSet> set : level.getChunkSource().getGeneratorState().possibleStructureSets()) {
            for (StructureSet.StructureSelectionEntry e : set.value().structures()) if (e.structure().value() == structure.value()) return true;
        }
        return false;
    }

    /** The world whose generator can place this biome (the overworld first), or null. */
    static ResourceKey<Level> dimensionOf(MinecraftServer server, Holder<Biome> biome) {
        ServerLevel overworld = server.overworld();
        if (overworld.getChunkSource().getGenerator().getBiomeSource().possibleBiomes().contains(biome)) return overworld.dimension();
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes().contains(biome)) return level.dimension();
        }
        return null;
    }

    static Component dimensionName(ResourceKey<Level> dim) {
        if (dim == null) return Component.translatable("rangi.revelation.info.unknown_world");
        String key = "rangi.dimension." + dim.location().getNamespace() + "." + dim.location().getPath();
        return Component.translatableWithFallback(key, humanize(dim.location().getPath()));
    }

    static Component biomeName(Holder<Biome> biome) {
        ResourceLocation id = biome.unwrapKey().map(ResourceKey::location).orElse(new ResourceLocation("plains"));
        return Component.translatableWithFallback("biome." + id.getNamespace() + "." + id.getPath(), humanize(id.getPath()));
    }

    public static Component structureName(ResourceLocation id) {
        BeyondAtlas.Kind place = BeyondAtlas.seekKind(id);
        if (place != null) return Component.translatable("rangi.beyond.kind." + place.id());
        return Component.translatableWithFallback("structure." + id.getNamespace() + "." + id.getPath().replace('/', '.'), humanize(id.getPath()));
    }

    static Component tableName(ResourceLocation table) {
        String key = "rangi.revelation.table." + table.getPath().replace('/', '.');
        return Component.translatableWithFallback(key, humanize(table.getPath()));
    }

    /** "ruined_portal/desert" -> "Ruined Portal Desert". */
    public static String humanize(String path) {
        String last = path.replace('/', ' ').replace('_', ' ').trim();
        StringBuilder out = new StringBuilder();
        for (String word : last.split(" +")) {
            if (word.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return out.toString();
    }

    private static Component heading(String key) {
        return Component.translatable(key).withStyle(ChatFormatting.GRAY);
    }

    private static Component muted(String key) {
        return Component.translatable(key).withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC);
    }

    /** Bulleted names, at most a handful, then "+N more". */
    private static List<Component> names(Collection<? extends Component> all) {
        List<Component> out = new ArrayList<>();
        int i = 0;
        for (Component c : all) {
            if (i++ == LIST_MAX) {
                out.add(Component.translatable("rangi.revelation.info.more", all.size() - LIST_MAX).withStyle(ChatFormatting.DARK_GRAY));
                break;
            }
            MutableComponent line = Component.literal("• ").withStyle(ChatFormatting.DARK_PURPLE);
            out.add(line.append(c.copy().withStyle(ChatFormatting.WHITE)));
        }
        return out;
    }
}
