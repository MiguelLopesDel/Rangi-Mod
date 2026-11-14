package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.LegionClusterPacket;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Prospecting: all the arms of shadow, out of their tears in the air behind their owner, go after
 * a kind of block (chosen on the search screen) wherever it is in the ground their owner has about
 * them (all of it that is loaded), all at once, each after a different one: each takes the nearest
 * no other has taken, reaches into the ground to it, tears it out with the rest of its vein, crushes
 * it in its fist (as breaking it would), and sends what it gives back to its owner the way loot is
 * carried (see {@link ArmLoot}); then goes after the next, until there is none near or they are bid
 * to stop.
 *
 * <p>It breaks only what its owner could break there themselves (the same checks a hand breaking a
 * block meets), never what holds things or cannot be broken. Clients draw it as one arm of the
 * legion, under a number of its own.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Prospect {
    /** How much of a vein one fistful takes, and how many arms there are (all of them: the legion's). */
    static final int VEIN = 12, ARMS = Legion.COUNT;
    /**
     * What keeps a hundred arms from stalling the server: one search of the loaded ground gives a
     * whole queue of places (POOL), made again only once it is empty and not more often than every
     * SEARCH ticks (DRY when the last one found nothing); so many veins torn out a tick at most
     * (TEARS), the rest waiting at theirs; and so many blocks of a fistful shown in it (SHOWN).
     */
    static final int POOL = 256, SEARCH = 40, DRY = 100, TEARS = 6, SHOWN = 4;
    private static final int GROW = 8;
    /**
     * Where the choice is kept, on the player: the kinds chosen, in the order they were (joined by
     * "|"), and whether the arms are shared out by that order (more to the first) or alike.
     */
    private static final String CHOICE = "rangi:prospect", PRIORITY = "rangi:prospectPriority";

    /** What one can choose on the wheel (after "what I am looking at"): the ores, by their tags (any stone they are in). */
    public static final List<String> PRESETS = List.of(
            "#forge:ores/coal", "#forge:ores/iron", "#forge:ores/copper", "#forge:ores/gold", "#forge:ores/redstone",
            "#forge:ores/lapis", "#forge:ores/diamond", "#forge:ores/emerald", "#forge:ores/quartz", "#forge:ores/netherite_scrap");
    /** A block standing for each choice, for its name and look. */
    public static final List<Block> FACES = List.of(Blocks.COAL_ORE, Blocks.IRON_ORE, Blocks.COPPER_ORE, Blocks.GOLD_ORE,
            Blocks.REDSTONE_ORE, Blocks.LAPIS_ORE, Blocks.DIAMOND_ORE, Blocks.EMERALD_ORE, Blocks.NETHER_QUARTZ_ORE, Blocks.ANCIENT_DEBRIS);

    private enum Task { SEEK, REACH, GRIP, CRUSH, GONE }

    private static final class Hand {
        final int index;
        /** The kind (of those chosen) that is this arm's share; the kind it is after now (another's, when its own is all gone near). */
        int kind, job;
        Vec3 root, tip, goal;
        Task task = Task.SEEK;
        int timer;
        Legion.Grip grip = Legion.Grip.OPEN;
        final long born;
        BlockPos target;
        final List<BlockState> torn = new ArrayList<>();
        final List<BlockPos> tornAt = new ArrayList<>();

        Hand(ServerPlayer player, int index) {
            this.index = index;
            root = tear(player, index);
            tip = root;
            goal = root;
            born = player.level().getGameTime();
        }
    }

    /** One owner's prospecting arms, and the places they have taken (so no two go after the same). */
    private static final class Crew {
        /** The world its hands work in (what they tore out goes back there, whatever world their owner is in by then). */
        ServerLevel world;
        final Hand[] hands = new Hand[ARMS];
        final java.util.Set<Long> taken = new java.util.HashSet<>();
        /** Per kind: the places found last, nearest first, and when they were looked for (the next search not before). */
        final Map<Integer, ArrayDeque<BlockPos>> pool = new HashMap<>();
        final Map<Integer, Long> nextSearch = new HashMap<>();
        /** Veins torn out this tick, and the tick it is. */
        int tears;
        long tearTick = -1;
        long fading = -1;
        int idle;

        Crew(ServerPlayer player) {
            for (int i = 0; i < ARMS; i++) hands[i] = new Hand(player, i);
        }
    }

    private static final Map<UUID, Crew> HANDS = new HashMap<>();

    private static boolean listening;

    private Prospect() {
    }

    /** A class added while the game runs is not on the event bus by itself (called from a tick that always runs); twice is ignored. */
    public static void listen() {
        if (listening) return;
        listening = true;
        MinecraftForge.EVENT_BUS.register(Prospect.class);
    }

    /** The number clients know the prospecting hand by (apart from a legion's, the hand's and a ward's). */
    public static int key(int owner) {
        return HandKeys.of(owner, HandKeys.PROSPECT);
    }

    public static boolean active(ServerPlayer player) {
        Crew crew = HANDS.get(player.getUUID());
        return crew != null && crew.fading < 0;
    }

    // ------------------------------------------------------------------ choosing

    /** What a choice is: a tag (any block in it) or one block. */
    static Predicate<BlockState> wanted(String choice) {
        if (choice == null || choice.isEmpty()) return null;
        if (choice.startsWith("#")) {
            TagKey<Block> tag = net.minecraft.tags.BlockTags.create(new ResourceLocation(choice.substring(1)));
            return s -> s.is(tag);
        }
        Block block = BuiltInRegistries.BLOCK.get(new ResourceLocation(choice));
        return block == Blocks.AIR ? null : s -> s.is(block);
    }

    /** A choice's name, to show. */
    static Component name(String choice) {
        int preset = PRESETS.indexOf(choice);
        if (preset >= 0) return FACES.get(preset).getName();
        Block block = choice == null ? Blocks.AIR : BuiltInRegistries.BLOCK.get(new ResourceLocation(choice.startsWith("#") ? "air" : choice));
        return block.getName();
    }

    /** The kinds chosen, in the order they were chosen (only those still known). */
    static List<String> kinds(ServerPlayer player) {
        List<String> out = new ArrayList<>();
        for (String k : player.getPersistentData().getString(CHOICE).split("\\|")) if (wanted(k) != null && !out.contains(k)) out.add(k);
        return out;
    }

    /** Their names, to show: "Iron Ore, Gold Ore". */
    static Component names(List<String> kinds) {
        net.minecraft.network.chat.MutableComponent all = Component.empty();
        for (int i = 0; i < kinds.size(); i++) {
            if (i > 0) all.append(", ");
            all.append(name(kinds.get(i)));
        }
        return all;
    }

    /** What a block stands for when chosen: an ore, its kind wherever it is (its tag, so in any stone); anything else, itself. */
    static String kindOf(Block block) {
        String choice = BuiltInRegistries.BLOCK.getKey(block).toString();
        BlockState state = block.defaultBlockState();
        for (String preset : PRESETS) if (wanted(preset).test(state)) return preset;
        // an ore not among the usual ones still goes by its kind, if it has one (forge:ores/<kind>)
        for (TagKey<Block> tag : (Iterable<TagKey<Block>>) state.getTags()::iterator) {
            ResourceLocation t = tag.location();
            if (t.getNamespace().equals("forge") && t.getPath().startsWith("ores/")) choice = "#" + t;
        }
        return choice;
    }

    private static void choose(ServerPlayer player, String choice) {
        player.getPersistentData().putString(CHOICE, choice);
        List<String> kinds = kinds(player);
        player.displayClientMessage(Component.translatable("rangi.prospect.seeking", names(kinds)).withStyle(ChatFormatting.DARK_PURPLE), true);
        Crew crew = HANDS.get(player.getUUID());
        if (crew != null && crew.fading < 0) {
            for (Hand hand : crew.hands) {
                letGo(player, crew, hand);
                hand.task = Task.SEEK;
            }
            share(crew, kinds.size(), player.getPersistentData().getBoolean(PRIORITY));
            crew.idle = 0;
        }
    }

    /** A block chosen on the search screen. */
    public static void chooseBlock(ServerPlayer player, ResourceLocation id) {
        chooseBlocks(player, List.of(id), false);
    }

    /**
     * Blocks chosen on the search screen (with Ctrl, many): the arms are shared out among their
     * kinds, alike, or by the order they were chosen in (more to the first) when `priority`.
     */
    public static void chooseBlocks(ServerPlayer player, List<ResourceLocation> ids, boolean priority) {
        if (!RangiPowers.can(player, RangiAbility.ARMS)) return;
        List<String> kinds = new ArrayList<>();
        for (ResourceLocation id : ids) {
            Block block = BuiltInRegistries.BLOCK.get(id);
            if (block == Blocks.AIR) continue;
            String kind = kindOf(block);
            if (!kinds.contains(kind)) kinds.add(kind);
        }
        if (kinds.isEmpty()) return;
        player.getPersistentData().putBoolean(PRIORITY, priority);
        choose(player, String.join("|", kinds));
        if (!active(player)) start(player);
    }

    /**
     * The arms shared out among so many kinds: alike, or by their order (the first n parts, the
     * next n-1, ...) when by priority; each arm's share taken in turn along the fan, so every kind
     * has arms all round its owner.
     */
    /** How many of so many arms each of so many kinds gets: alike, or by priority (the first n parts, the next n-1, ...). */
    static int[] split(int kinds, boolean priority, int arms) {
        int[] weights = new int[kinds];
        for (int k = 0; k < kinds; k++) weights[k] = priority ? kinds - k : 1;
        return Legion.share(weights, arms);
    }

    private static void share(Crew crew, int kinds, boolean priority) {
        if (kinds <= 0) return;
        int[] quota = split(kinds, priority, ARMS), given = new int[kinds];
        for (Hand hand : crew.hands) {
            int best = 0;
            double most = -1;
            for (int k = 0; k < kinds; k++) {
                double owed = quota[k] == 0 ? -1 : (quota[k] - given[k]) / (double) quota[k];
                if (owed > most) {
                    most = owed;
                    best = k;
                }
            }
            hand.kind = hand.job = best;
            given[best]++;
        }
    }

    /** From a wheel of the usual ores (1 onward; 0 means nothing here, choosing is on the search screen). */
    public static void choose(ServerPlayer player, int index) {
        if (index >= 1 && index - 1 < PRESETS.size()) choose(player, PRESETS.get(index - 1));
    }

    /** B, while it is at work: the next ore. */
    public static void cycle(ServerPlayer player) {
        List<String> now = kinds(player);
        int at = now.isEmpty() ? -1 : PRESETS.indexOf(now.get(0));
        choose(player, PRESETS.get((at + 1) % PRESETS.size()));
    }

    /** The choice on the wheel now (0: something looked at; then the ores). */
    public static int chosen(ServerPlayer player) {
        List<String> kinds = kinds(player);
        return kinds.isEmpty() ? 0 : PRESETS.indexOf(kinds.get(0)) + 1;
    }

    // ------------------------------------------------------------------ bidding

    /**
     * V, with the arms at work: they are sent away. (Not at work, V opens the search screen on the
     * owner's side, to choose what they go after; should it come here anyway, they go after what was
     * chosen last, if anything was.)
     */
    public static void use(ServerPlayer player) {
        Crew crew = HANDS.get(player.getUUID());
        if (crew != null && crew.fading < 0) {
            fade(player, crew, player.level().getGameTime());
            return;
        }
        if (kinds(player).isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.prospect.choose").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        start(player);
    }

    private static void start(ServerPlayer player) {
        Crew crew = new Crew(player);
        crew.world = player.serverLevel();
        List<String> kinds = kinds(player);
        share(crew, kinds.size(), player.getPersistentData().getBoolean(PRIORITY));
        HANDS.put(player.getUUID(), crew);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 0.9F, 1.4F);
        player.displayClientMessage(Component.translatable("rangi.prospect.seeking", names(kinds)).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    public static void dismiss(ServerPlayer player) {
        Crew crew = HANDS.remove(player.getUUID());
        if (crew == null) return;
        for (Hand hand : crew.hands) letGo(player, crew, hand);
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
    }

    private static void fade(ServerPlayer player, Crew crew, long now) {
        for (Hand hand : crew.hands) {
            letGo(player, crew, hand);
            hand.task = Task.GONE;
            hand.grip = Legion.Grip.OPEN;
        }
        crew.fading = now;
    }

    /** Whatever a hand tore out and holds goes back where it was (sent away mid-work, nothing is lost); what it had taken is free again. */
    private static void letGo(ServerPlayer player, Crew crew, Hand hand) {
        if (hand.target != null) crew.taken.remove(hand.target.asLong());
        if (hand.torn.isEmpty()) return;
        ServerLevel level = crew.world != null ? crew.world : player.serverLevel();
        for (int i = 0; i < hand.torn.size(); i++) {
            if (level.getBlockState(hand.tornAt.get(i)).isAir()) level.setBlock(hand.tornAt.get(i), hand.torn.get(i), 3);
        }
        hand.torn.clear();
        hand.tornAt.clear();
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionClusterPacket.gone(key(player.getId()), hand.index));
    }

    // ------------------------------------------------------------------ the shape of it

    /** Where an arm comes out of the air: its tear behind its owner (the legion's own). */
    private static Vec3 tear(ServerPlayer player, int index) {
        Vec3 fwd = Vec3.directionFromRotation(0, player.yBodyRot);
        Vec3 right = fwd.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 l = Legion.behind(index);
        return player.position().add(right.scale(l.x)).add(0, l.y, 0).add(fwd.scale(l.z));
    }

    /**
     * The nearest block of a kind about a point (within `reach` across, at any depth), or null. Each
     * section is looked into only if its palette has the kind at all, the nearest sections first,
     * and no further once nothing in them could be nearer than what was found.
     */
    static BlockPos nearest(ServerLevel level, BlockPos from, Predicate<BlockState> wanted, int reach) {
        return nearest(level, from, wanted, reach, java.util.Set.of());
    }

    /** The same, passing over the places in `taken` (already some other arm's). */
    static BlockPos nearest(ServerLevel level, BlockPos from, Predicate<BlockState> wanted, int reach, java.util.Set<Long> taken) {
        List<BlockPos> one = nearest(level, from, wanted, reach, taken, 1);
        return one.isEmpty() ? null : one.get(0);
    }

    /**
     * The `count` nearest blocks of a kind about a point (within `reach` across, at any depth),
     * nearest first, passing over the places in `taken`. Each section is looked into only if its
     * palette has the kind at all, the nearest sections first, and no further once nothing in them
     * could be nearer than the farthest of those found.
     */
    static List<BlockPos> nearest(ServerLevel level, BlockPos from, Predicate<BlockState> wanted, int reach, java.util.Set<Long> taken, int count) {
        record Section(LevelChunkSection section, int x, int y, int z, double near) { }
        List<Section> sections = new ArrayList<>();
        for (int cx = (from.getX() - reach) >> 4; cx <= (from.getX() + reach) >> 4; cx++)
            for (int cz = (from.getZ() - reach) >> 4; cz <= (from.getZ() + reach) >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (int i = 0; i < chunk.getSectionsCount(); i++) {
                    LevelChunkSection section = chunk.getSection(i);
                    if (section.hasOnlyAir() || !section.maybeHas(wanted)) continue;
                    int x = cx << 4, y = level.getSectionYFromSectionIndex(i) << 4, z = cz << 4;
                    double nx = Math.max(x, Math.min(from.getX(), x + 15)) - from.getX();
                    double ny = Math.max(y, Math.min(from.getY(), y + 15)) - from.getY();
                    double nz = Math.max(z, Math.min(from.getZ(), z + 15)) - from.getZ();
                    sections.add(new Section(section, x, y, z, nx * nx + ny * ny + nz * nz));
                }
            }
        sections.sort(Comparator.comparingDouble(Section::near));
        // the nearest found so far, the farthest of them on top
        java.util.PriorityQueue<long[]> best = new java.util.PriorityQueue<>((a, b) -> Long.compare(b[0], a[0]));
        for (Section s : sections) {
            if (best.size() >= count && s.near() >= best.peek()[0]) break;
            for (int y = 0; y < 16; y++)
                for (int z = 0; z < 16; z++)
                    for (int x = 0; x < 16; x++) {
                        if (!wanted.test(s.section().getBlockState(x, y, z))) continue;
                        int bx = s.x() + x, by = s.y() + y, bz = s.z() + z;
                        long ax = bx - from.getX(), az = bz - from.getZ(), ay = by - from.getY();
                        if (ax * ax + az * az > (long) reach * reach) continue;
                        long d = ax * ax + ay * ay + az * az, at = BlockPos.asLong(bx, by, bz);
                        if (taken.contains(at) || best.size() >= count && d >= best.peek()[0]) continue;
                        best.add(new long[]{d, at});
                        if (best.size() > count) best.poll();
                    }
        }
        List<long[]> found = new ArrayList<>(best);
        found.sort(Comparator.comparingLong(f -> f[0]));
        List<BlockPos> out = new ArrayList<>(found.size());
        for (long[] f : found) out.add(BlockPos.of(f[1]));
        return out;
    }

    /** Whether its owner may break a block there (any block of the kind they chose, unbreakable or not, but the heart of a living tree; where they may act). */
    private static boolean mayBreak(ServerLevel level, ServerPlayer player, BlockPos pos, BlockState state) {
        if (state.isAir() || state.is(io.github.miguellopesdel.rangi.registry.ModFlora.ANCESTRAL_HEART.get())) return false;
        if (!level.mayInteract(player, pos) || player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer())) return false;
        if (!LimboProtection.allowed(level, pos, player)) return false;
        return !MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, player));
    }

    /** A block and the rest of its vein (touching, of the same kind), as many as one fistful takes. */
    private static List<BlockPos> vein(ServerLevel level, ServerPlayer player, BlockPos start, Predicate<BlockState> wanted) {
        List<BlockPos> out = new ArrayList<>();
        ArrayDeque<BlockPos> next = new ArrayDeque<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        next.add(start);
        seen.add(start.asLong());
        while (!next.isEmpty() && out.size() < VEIN) {
            BlockPos p = next.poll();
            BlockState state = level.getBlockState(p);
            if (!wanted.test(state) || !mayBreak(level, player, p, state)) continue;
            out.add(p);
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos n = p.offset(dx, dy, dz);
                        if (level.isLoaded(n) && seen.add(n.asLong())) next.add(n);
                    }
        }
        return out;
    }

    // ------------------------------------------------------------------ the life of it

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Crew crew = HANDS.get(player.getUUID());
        if (crew == null) return;
        if (!player.isAlive() || player.isSpectator() || !RangiPowers.can(player, RangiAbility.ARMS)) {
            dismiss(player);
            return;
        }
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        if (crew.fading >= 0 && now - crew.fading > GROW) {
            dismiss(player);
            return;
        }
        List<String> kinds = kinds(player);
        if (kinds.isEmpty() && crew.fading < 0) fade(player, crew, now);
        List<Predicate<BlockState>> wanted = new ArrayList<>();
        for (String k : kinds) wanted.add(wanted(k));
        boolean anyAtWork = false;
        // the arms looking, each after the nearest free one of its own kind; those whose kind is all gone near
        // help with the others, the first chosen first (all of it in the ground loaded about their owner)
        if (crew.fading < 0 && !kinds.isEmpty() && now % 5 == 0) {
            int reach = player.server.getPlayerList().getViewDistance() * 16;
            List<Hand> unserved = new ArrayList<>();
            for (int k = 0; k < kinds.size(); k++) {
                List<Hand> looking = new ArrayList<>();
                for (Hand hand : crew.hands) if (hand.task == Task.SEEK && Math.min(hand.kind, kinds.size() - 1) == k) looking.add(hand);
                if (looking.isEmpty()) continue;
                List<BlockPos> found = take(level, player, wanted.get(k), k, reach, crew, looking.size(), now);
                for (int n = 0; n < looking.size(); n++) {
                    if (n < found.size()) send(crew, looking.get(n), found.get(n), k);
                    else unserved.add(looking.get(n));
                }
            }
            for (int k = 0; k < kinds.size() && !unserved.isEmpty(); k++) {
                List<BlockPos> found = take(level, player, wanted.get(k), k, reach, crew, unserved.size(), now);
                for (int n = 0; n < found.size(); n++) send(crew, unserved.get(n), found.get(n), k);
                unserved.subList(0, found.size()).clear();
            }
        }
        LimboProtection.push(player);
        // every vein torn this tick written at once (one packet a section, light and heightmaps once)
        try (io.github.miguellopesdel.rangi.launch.TerrainBatch batch = new io.github.miguellopesdel.rangi.launch.TerrainBatch(level)) {
            for (Hand hand : crew.hands) {
                hand.root = hand.root.lerp(tear(player, hand.index), 0.3);
                if (crew.fading >= 0) hand.goal = hand.root;
                else if (!wanted.isEmpty()) step(level, batch, player, crew, hand, wanted.get(Math.min(hand.job, wanted.size() - 1)), now);
                anyAtWork |= hand.task != Task.SEEK;
                double speed = hand.task == Task.REACH ? 2.0 : 1.2;
                Vec3 to = hand.goal.subtract(hand.tip);
                double d = to.length();
                hand.tip = d <= speed ? hand.goal : hand.tip.add(to.scale(speed / d));
            }
        } finally {
            LimboProtection.pop();
        }
        // nothing left near for any of them: they say so, wait a little in case their owner moves on, then go
        if (crew.fading < 0) {
            if (anyAtWork || !crew.taken.isEmpty()) crew.idle = 0;
            else if (now % 5 == 0) {
                if (crew.idle++ == 1) {
                    player.displayClientMessage(Component.translatable("rangi.prospect.nothing", names(kinds)).withStyle(ChatFormatting.GRAY), true);
                }
                if (crew.idle > 14) fade(player, crew, now);
            }
        }
        if (now % 2 == 0) sync(player, crew, now);
    }

    /** The nearest free blocks of a kind, so many, about the owner. */
    private static List<BlockPos> find(ServerLevel level, ServerPlayer player, Predicate<BlockState> wanted, int reach, Crew crew, int count) {
        return nearest(level, player.blockPosition(), wanted, reach, crew.taken, count);
    }

    /**
     * So many free blocks of a kind, from what the last search found (each looked at again, since the
     * ground may have changed); the loaded ground searched again only when that is used up, and not
     * too often, since a search of all of it is what costs.
     */
    private static List<BlockPos> take(ServerLevel level, ServerPlayer player, Predicate<BlockState> wanted, int kind, int reach, Crew crew, int count, long now) {
        ArrayDeque<BlockPos> pool = crew.pool.computeIfAbsent(kind, k -> new ArrayDeque<>());
        List<BlockPos> out = new ArrayList<>(Math.min(count, 64));
        for (int pass = 0; pass < 2 && out.size() < count; pass++) {
            while (out.size() < count && !pool.isEmpty()) {
                BlockPos p = pool.poll();
                if (crew.taken.contains(p.asLong()) || !level.isLoaded(p)) continue;
                BlockState state = level.getBlockState(p);
                if (wanted.test(state)) out.add(p);
            }
            if (out.size() >= count || pass > 0 || now < crew.nextSearch.getOrDefault(kind, Long.MIN_VALUE)) break;
            List<BlockPos> found = find(level, player, wanted, reach, crew, Math.max(POOL, count * 2));
            crew.nextSearch.put(kind, now + (found.isEmpty() ? DRY : SEARCH));
            pool.addAll(found);
        }
        return out;
    }

    /** An arm sent after a block (of the kind it now works for), which is then taken. */
    private static void send(Crew crew, Hand hand, BlockPos target, int job) {
        crew.taken.add(target.asLong());
        hand.target = target;
        hand.job = job;
        hand.task = Task.REACH;
        hand.timer = 20 + (int) Math.ceil(Math.sqrt(target.distSqr(BlockPos.containing(hand.tip))) / 2.0);
        hand.grip = Legion.Grip.REACH;
    }

    private static void step(ServerLevel level, io.github.miguellopesdel.rangi.launch.TerrainBatch batch, ServerPlayer player, Crew crew, Hand hand, Predicate<BlockState> wanted, long now) {
        switch (hand.task) {
            case SEEK -> { // hanging over its owner, looking about for one no other has taken
                hand.grip = Legion.Grip.OPEN;
                // waiting by its tear, a little out of it
                hand.goal = hand.root.add(hand.root.subtract(player.position()).multiply(1, 0, 1).normalize().scale(1.5)).add(0, 1, 0);
                // (the search for all of them is made once a while, in tick)
            }
            case REACH -> { // down into the ground to it
                hand.goal = Vec3.atCenterOf(hand.target);
                if (!wanted.test(level.getBlockState(hand.target))) { // gone meanwhile
                    crew.taken.remove(hand.target.asLong());
                    hand.task = Task.SEEK;
                    return;
                }
                if (--hand.timer > 0 && hand.tip.distanceTo(hand.goal) > 0.8) return;
                // only so many torn out a tick: the rest wait at theirs for the next
                if (crew.tearTick != now) {
                    crew.tearTick = now;
                    crew.tears = 0;
                }
                if (crew.tears >= TEARS) return;
                crew.tears++;
                List<BlockPos> vein = vein(level, player, hand.target, wanted);
                crew.taken.remove(hand.target.asLong());
                // torn out, the whole vein in the fist (a few of its blocks shown in it)
                Legion.Cluster cluster = new Legion.Cluster(1);
                for (BlockPos p : vein) {
                    BlockState state = level.getBlockState(p);
                    if (!batch.remove(p, state)) continue;
                    hand.torn.add(state);
                    hand.tornAt.add(p);
                    if (cluster.states.size() >= SHOWN) continue;
                    cluster.states.add(state);
                    cluster.offsets.add(new Vec3(p.getX() - hand.target.getX(), p.getY() - hand.target.getY(), p.getZ() - hand.target.getZ()).scale(0.6));
                }
                if (hand.torn.isEmpty()) { // not its owner's to break: the next
                    hand.task = Task.SEEK;
                    return;
                }
                level.playSound(null, hand.target, SoundEvents.WARDEN_DIG, SoundSource.PLAYERS, 1.0F, 1.3F);
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, hand.torn.get(0)), hand.tip.x, hand.tip.y, hand.tip.z, 20, 0.5, 0.5, 0.5, 0.15);
                RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionClusterPacket.of(key(player.getId()), hand.index, cluster));
                hand.task = Task.GRIP;
                hand.timer = 10;
                hand.grip = Legion.Grip.HOLD;
            }
            case GRIP -> { // drawn up out of the ground with it
                hand.goal = Vec3.atCenterOf(hand.target).add(0, 3, 0);
                if (--hand.timer <= 0) {
                    hand.task = Task.CRUSH;
                    hand.timer = 8;
                    hand.grip = Legion.Grip.FIST;
                }
            }
            case CRUSH -> { // crushed in the fist
                hand.goal = hand.tip;
                // the grinding shown a few times, not every tick (a hundred fists at once flood the network)
                if (hand.timer % 4 == 0) {
                    level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, hand.torn.get(0)), hand.tip.x, hand.tip.y, hand.tip.z, 8, 0.4, 0.4, 0.4, 0.1);
                    if (hand.timer == 8) level.playSound(null, BlockPos.containing(hand.tip), hand.torn.get(0).getSoundType().getBreakSound(), SoundSource.PLAYERS, 1.0F, 0.7F + level.random.nextFloat() * 0.3F);
                }
                if (--hand.timer > 0) return;
                crush(level, player, hand);
                hand.target = null;
                hand.job = hand.kind;
                hand.task = Task.SEEK;
            }
            default -> { }
        }
    }

    /**
     * What it tore out, broken as a block is broken: dropping what it drops with its owner's tool if
     * that is the right one for it (its fortune and touch with it), or else as with a pickaxe that
     * can break anything; the experience straight to its owner; the drops carried back to them.
     */
    private static void crush(ServerLevel level, ServerPlayer player, Hand hand) {
        ItemStack own = player.getMainHandItem();
        // a vein's drops are mostly the same few things: put together as full stacks, so few items are carried
        List<ItemStack> merged = new ArrayList<>();
        int experience = 0;
        for (int i = 0; i < hand.torn.size(); i++) {
            BlockState state = hand.torn.get(i);
            BlockPos at = hand.tornAt.get(i);
            ItemStack tool = !own.isEmpty() && own.isCorrectToolForDrops(state) ? own : new ItemStack(Items.NETHERITE_PICKAXE);
            for (ItemStack stack : Block.getDrops(state, level, at, null, player, tool)) {
                for (ItemStack into : merged) {
                    if (stack.isEmpty()) break;
                    if (!ItemStack.isSameItemSameTags(into, stack) || into.getCount() >= into.getMaxStackSize()) continue;
                    int moved = Math.min(stack.getCount(), into.getMaxStackSize() - into.getCount());
                    into.grow(moved);
                    stack.shrink(moved);
                }
                if (!stack.isEmpty()) merged.add(stack.copy());
            }
            int fortune = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.BLOCK_FORTUNE, tool);
            int silk = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SILK_TOUCH, tool);
            experience += state.getExpDrop(level, level.random, at, fortune, silk);
        }
        for (ItemStack stack : merged) {
            ItemEntity item = new ItemEntity(level, hand.tip.x, hand.tip.y, hand.tip.z, stack);
            item.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(item);
            ArmLoot.deliver(player, item);
        }
        if (experience > 0) player.giveExperiencePoints(experience);
        level.playSound(null, BlockPos.containing(hand.tip), SoundEvents.GRAVEL_BREAK, SoundSource.PLAYERS, 1.0F, 0.6F);
        level.playSound(null, BlockPos.containing(hand.tip), SoundEvents.STONE_BREAK, SoundSource.PLAYERS, 0.8F, 0.5F);
        hand.torn.clear();
        hand.tornAt.clear();
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionClusterPacket.gone(key(player.getId()), hand.index));
    }

    // ------------------------------------------------------------------ telling the clients

    private static void sync(ServerPlayer player, Crew crew, long now) {
        long born = crew.hands[0].born;
        float grow = (float) (crew.fading >= 0 ? Mth.clamp(1 - (now - crew.fading) / (double) GROW, 0, 1)
                : Mth.clamp((now - born) / (double) GROW, 0, 1));
        Vec3 anchor = player.position();
        float[] arms = new float[Legion.STRIDE * ARMS];
        int[] captives = new int[ARMS];
        java.util.Arrays.fill(captives, -1); // they hold no creature
        for (Hand hand : crew.hands) {
            int o = hand.index * Legion.STRIDE;
            arms[o] = (float) (hand.root.x - anchor.x);
            arms[o + 1] = (float) (hand.root.y - anchor.y);
            arms[o + 2] = (float) (hand.root.z - anchor.z);
            arms[o + 3] = (float) (hand.tip.x - anchor.x);
            arms[o + 4] = (float) (hand.tip.y - anchor.y);
            arms[o + 5] = (float) (hand.tip.z - anchor.z);
            arms[o + 6] = hand.grip.ordinal();
            arms[o + 7] = arms[o + 3];
            arms[o + 8] = arms[o + 4];
            arms[o + 9] = arms[o + 5];
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LegionPacket(key(player.getId()), true, chosen(player), grow, anchor, arms, captives));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) dismiss(p);
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) dismiss(p);
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        HANDS.clear();
    }
}
