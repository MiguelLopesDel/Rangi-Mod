package io.github.miguellopesdel.rangi.beyond;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Place;
import io.github.miguellopesdel.rangi.firmament.Hyperspace;
import io.github.miguellopesdel.rangi.mixin.MinecraftServerAccessor;
import io.github.miguellopesdel.rangi.network.FirmamentPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.WorldData;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The worlds of the beyond on the server. A world is made the first time someone flies close
 * to its place in the space (made while the server runs, like the worlds it started with, and
 * remembered, so it is made again on every start); whoever comes into the place falls out of
 * that world's sky, and whoever flies up past the top of it (or falls out of its bottom) is back
 * in the space beside it. Each world has its own pull, and its own life.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class BeyondWorlds {
    /** The worlds made so far, by their dimension. */
    private static final Map<ResourceKey<Level>, Place> OPEN = new ConcurrentHashMap<>();
    private static final Map<ResourceKey<Level>, List<EntityType<?>>> ROSTERS = new ConcurrentHashMap<>();
    /** Holds the ground one is about to fall onto, so the arrival does not wait on it. */
    private static final TicketType<ChunkPos> AHEAD = TicketType.create("rangi_beyond", Comparator.comparingLong(ChunkPos::toLong), 300);
    private static final UUID GRAVITY = UUID.fromString("5b0d8e43-77a1-4c52-9a2e-1f4be9d0c6a1");
    private static final UUID STRONG_HEALTH = UUID.fromString("0f6c2d8e-3a5b-4e7f-9c1d-2b8a4e6f0d3c");
    private static final UUID STRONG_DAMAGE = UUID.fromString("7e3a9c1b-5d2f-4a8e-b6c0-9f1e3d5a7b2c");
    private static final UUID STRONG_SPEED = UUID.fromString("2c8e4a6f-1b3d-4f5a-8e7c-6d0b2a4f8e1c");
    private static final String NATIVE = "rangi:beyondNative";
    /** Leave above the top of the world by this much, or below its bottom. */
    private static final int LEAVE_ABOVE = 48, LEAVE_BELOW = 40;
    /** One falls in from this high above the ground. */
    private static final int ARRIVE_ABOVE = 70;
    /** Life: so many near each player, so many in a world at most. */
    private static final int NEAR_PLAYER = 6, PER_WORLD = 60;
    /** Within this many radii of a place, the world is made and its ground held ready. */
    private static final double READY_WITHIN = 2.5;

    private static final ChunkProgressListener QUIET = new ChunkProgressListener() {
        @Override
        public void updateSpawnPos(ChunkPos pos) {
        }

        @Override
        public void onStatusChange(ChunkPos pos, ChunkStatus status) {
        }

        @Override
        public void start() {
        }

        @Override
        public void stop() {
        }
    };

    private BeyondWorlds() {
    }

    public static long atlas(MinecraftServer server) {
        return BeyondAtlas.seedOf(server.getWorldData().worldGenOptions().seed());
    }

    /** The place a world of the beyond stands for, or null for any other world. */
    public static Place placeOf(Level level) {
        return OPEN.get(level.dimension());
    }

    /** A world of the beyond's own seed, for its terrain and what is placed in it; null for others. */
    public static Long seedOf(ResourceKey<Level> dimension) {
        Place p = OPEN.get(dimension);
        return p == null ? null : BeyondRecipe.terrainSeed(p);
    }

    /** The world of that place, made now if it was not yet. Null if it cannot be made. */
    public static ServerLevel open(MinecraftServer server, Place p) {
        ResourceKey<Level> key = p.dimension();
        ServerLevel existing = server.getLevel(key);
        if (existing != null) {
            OPEN.putIfAbsent(key, p);
            return existing;
        }
        RegistryAccess access = server.registryAccess();
        Holder<DimensionType> type = access.registryOrThrow(Registries.DIMENSION_TYPE).getHolder(BeyondLook.of(p).type()).orElse(null);
        if (type == null) {
            Rangi.LOGGER.error("Beyond: dimension type {} missing, cannot make {}", BeyondLook.of(p).type().location(), key.location());
            return null;
        }
        // known before the world is built: its terrain asks for its seed while it is being made
        OPEN.put(key, p);
        try {
            ChunkGenerator generator = BeyondRecipe.generator(access, atlas(server), p);
            MinecraftServerAccessor inner = (MinecraftServerAccessor) server;
            WorldData data = server.getWorldData();
            ServerLevel level = new ServerLevel(server, inner.rangi$executor(), inner.rangi$storageSource(),
                    new DerivedLevelData(data, data.overworldData()), key, new LevelStem(type, generator), QUIET, data.isDebugWorld(),
                    BiomeManager.obfuscateSeed(BeyondRecipe.terrainSeed(p)), List.of(), false, server.overworld().getRandomSequences());
            server.overworld().getWorldBorder().addListener(new BorderChangeListener.DelegateBorderChangeListener(level.getWorldBorder()));
            server.forgeGetWorldMap().put(key, level);
            server.markWorldsDirty();
            MinecraftForge.EVENT_BUS.post(new LevelEvent.Load(level));
            Remembered.of(server).remember(p);
            Rangi.LOGGER.info("Beyond: made {} ({}{})", key.location(), p.kind().id(), p.bizarre() ? ", twisted" : "");
            return level;
        } catch (RuntimeException e) {
            OPEN.remove(key);
            Rangi.LOGGER.error("Beyond: could not make {}", key.location(), e);
            return null;
        }
    }

    // ------------------------------------------------------------------ the server's life

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        OPEN.clear();
        ROSTERS.clear();
        MinecraftServer server = event.getServer();
        long atlas = atlas(server);
        for (long cell : Remembered.of(server).cells) {
            Place p = BeyondAtlas.at(atlas, (int) (cell >> 32), (int) cell);
            if (p != null) open(server, p);
        }
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        OPEN.clear();
        ROSTERS.clear();
    }

    /** The client draws the places itself; it needs only the atlas seed. */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && player.getServer() != null) {
            RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), FirmamentPacket.atlas(atlas(player.getServer())));
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        MinecraftServer server = event.getServer();
        long atlas = atlas(server);
        ServerLevel space = server.getLevel(Hyperspace.SPACE);
        if (space != null) {
            for (ServerPlayer player : List.copyOf(space.players())) {
                Place p = BeyondAtlas.nearest(atlas, player.position());
                if (p == null) continue;
                if (p.captures(player.position())) {
                    enter(server, player, p);
                } else if (p.centre().distanceToSqr(player.position()) < Mth.square(p.radius() * READY_WITHIN)
                        && (server.getTickCount() + player.getId()) % 20 == 0) {
                    ready(server, player, p);
                }
            }
        }
        for (Map.Entry<ResourceKey<Level>, Place> e : OPEN.entrySet()) {
            ServerLevel level = server.getLevel(e.getKey());
            if (level == null || level.players().isEmpty()) continue;
            boolean endless = e.getValue().kind() == BeyondAtlas.Kind.TESSERACT && BeyondRealms.special(e.getValue());
            if (endless) fallForever(level);
            for (ServerPlayer player : List.copyOf(level.players())) {
                if (player.getY() > level.getMaxBuildHeight() + LEAVE_ABOVE || (!endless && player.getY() < level.getMinBuildHeight() - LEAVE_BELOW)) {
                    leave(server, player, e.getValue());
                }
            }
            if (server.getTickCount() % 100 == 0) populate(level, e.getValue());
        }
    }

    // ------------------------------------------------------------------ in and out

    /** Made, and the ground one would land on held ready, while one is still on the way. */
    private static void ready(MinecraftServer server, ServerPlayer player, Place p) {
        ServerLevel level = open(server, p);
        if (level == null) return;
        double[] s = p.surfacePoint(player.position());
        Vec3 near = BeyondRealms.special(p) ? BeyondRealms.arrival(p, s[0], s[1]) : new Vec3(s[0], 0, s[1]);
        ChunkPos chunk = new ChunkPos(BlockPos.containing(near));
        level.getChunkSource().addRegionTicket(AHEAD, chunk, 3, chunk);
    }

    private static void enter(MinecraftServer server, ServerPlayer player, Place p) {
        ServerLevel level = open(server, p);
        if (level == null) return;
        double[] s = p.surfacePoint(player.position());
        Vec3 at;
        if (BeyondRealms.special(p)) {
            at = BeyondRealms.arrival(p, s[0], s[1]);
        } else {
            BlockPos ground = landing(level, Mth.floor(s[0]), Mth.floor(s[1]));
            at = new Vec3(ground.getX() + 0.5, Math.min(level.getMaxBuildHeight() - 2, ground.getY() + ARRIVE_ABOVE), ground.getZ() + 0.5);
        }
        Hyperspace.carry(player, level, at, true);
        player.setDeltaMovement(Vec3.ZERO);
        player.hurtMarked = true;
        player.displayClientMessage(name(p).withStyle(p.bizarre() ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.AQUA), true);
    }

    /** Somewhere near to land on; on floating land, the nearest island under the sky. */
    private static BlockPos landing(ServerLevel level, int x, int z) {
        int[][] around = {{0, 0}, {40, 0}, {-40, 0}, {0, 40}, {0, -40}, {40, 40}, {-40, -40}, {40, -40}, {-40, 40}};
        for (int[] d : around) {
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x + d[0], z + d[1]);
            if (y > level.getMinBuildHeight() + 1) return new BlockPos(x + d[0], y, z + d[1]);
        }
        return new BlockPos(x, 100, z);
    }

    private static void leave(MinecraftServer server, ServerPlayer player, Place p) {
        ServerLevel space = server.getLevel(Hyperspace.SPACE);
        if (space == null) return;
        Vec3 at = p.spacePoint(player.getX(), player.getZ(), p.captureRadius() + 60);
        Hyperspace.carry(player, space, at, false);
        player.setDeltaMovement(at.subtract(p.centre()).normalize().scale(0.6));
        player.hurtMarked = true;
    }

    /**
     * Inside the tesseract, down is also up: whatever falls out of the bottom comes in again over
     * the top, at the same speed, and the landing that ends the fall does not hurt.
     */
    private static void fallForever(ServerLevel level) {
        double bottom = level.getMinBuildHeight() - 8, back = BeyondRealms.LAYERS * BeyondRealms.ROOM + 40 - bottom;
        for (Entity e : level.getAllEntities()) {
            if (e.getY() >= bottom || e.isPassenger() || e.isRemoved()) continue;
            e.fallDistance = 0;
            e.getPersistentData().putBoolean("rangi:skyfall", true); // the same mark the space's way back leaves
            if (e instanceof ServerPlayer player) {
                player.connection.teleport(0, back, 0, 0, 0, java.util.EnumSet.allOf(net.minecraft.world.entity.RelativeMovement.class));
            } else {
                e.teleportTo(e.getX(), e.getY() + back, e.getZ());
            }
        }
    }

    public static net.minecraft.network.chat.MutableComponent name(Place p) {
        Component kind = Component.translatable("rangi.beyond.kind." + p.kind().id());
        return p.bizarre() ? Component.translatable("rangi.beyond.twisted", kind) : kind.copy();
    }

    // ------------------------------------------------------------------ its pull

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof LivingEntity living)) return;
        AttributeInstance pull = living.getAttribute(ForgeMod.ENTITY_GRAVITY.get());
        if (pull == null) return;
        pull.removeModifier(GRAVITY);
        Place p = OPEN.get(event.getLevel().dimension());
        if (p == null) return;
        float gravity = BeyondLook.of(p).gravity();
        if (Math.abs(gravity - 1) > 0.01F) {
            pull.addTransientModifier(new AttributeModifier(GRAVITY, "rangi beyond gravity", gravity - 1, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
    }

    /** A fall hurts by the pull of the world it happens in. */
    @SubscribeEvent
    public static void onFall(LivingFallEvent event) {
        Place p = OPEN.get(event.getEntity().level().dimension());
        if (p != null) event.setDistance(event.getDistance() * BeyondLook.of(p).gravity());
    }

    // ------------------------------------------------------------------ its life

    /** What lives in the world turns up around whoever is there, now and then one stronger. */
    private static void populate(ServerLevel level, Place p) {
        List<EntityType<?>> roster = ROSTERS.computeIfAbsent(level.dimension(), k -> BeyondRecipe.roster(p));
        if (roster.isEmpty()) return;
        int all = 0;
        for (Entity e : level.getAllEntities()) {
            if (e instanceof Mob && e.getPersistentData().getBoolean(NATIVE)) all++;
        }
        RandomSource random = level.random;
        for (ServerPlayer player : level.players()) {
            if (all >= PER_WORLD || player.isSpectator()) return;
            int near = level.getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(96), m -> m.getPersistentData().getBoolean(NATIVE)).size();
            if (near >= NEAR_PLAYER) continue;
            for (int attempt = 0; attempt < 4; attempt++) {
                double a = random.nextDouble() * Mth.TWO_PI, d = 24 + random.nextDouble() * 32;
                int x = Mth.floor(player.getX() + Math.cos(a) * d), z = Mth.floor(player.getZ() + Math.sin(a) * d);
                if (!level.isLoaded(new BlockPos(x, 0, z))) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                if (y <= level.getMinBuildHeight() + 1) continue;
                BlockPos pos = new BlockPos(x, y, z);
                if (!level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP) || !level.getFluidState(pos).isEmpty()) continue;
                if (spawn(level, roster.get(random.nextInt(roster.size())), pos, random)) {
                    all++;
                    break;
                }
            }
        }
    }

    private static boolean spawn(ServerLevel level, EntityType<?> type, BlockPos pos, RandomSource random) {
        Entity e = type.create(level);
        if (!(e instanceof Mob mob)) {
            if (e != null) e.discard();
            return false;
        }
        mob.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, random.nextFloat() * 360, 0);
        if (!level.noCollision(mob)) {
            mob.discard();
            return false;
        }
        ForgeEventFactory.onFinalizeSpawn(mob, level, level.getCurrentDifficultyAt(pos), MobSpawnType.NATURAL, null, null);
        if (mob.isSpawnCancelled()) {
            mob.discard();
            return false;
        }
        mob.getPersistentData().putBoolean(NATIVE, true);
        if (random.nextFloat() < 0.12F) strengthen(mob);
        level.addFreshEntity(mob);
        return true;
    }

    /** One of the strong: far tougher, harder hitting, quicker, and named for it. */
    private static void strengthen(Mob mob) {
        boost(mob, Attributes.MAX_HEALTH, STRONG_HEALTH, 3.0);
        boost(mob, Attributes.ATTACK_DAMAGE, STRONG_DAMAGE, 1.5);
        boost(mob, Attributes.MOVEMENT_SPEED, STRONG_SPEED, 0.25);
        mob.setHealth(mob.getMaxHealth());
        mob.setCustomName(Component.translatable("rangi.beyond.strong", mob.getType().getDescription()).withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    private static void boost(Mob mob, Attribute attribute, UUID id, double by) {
        AttributeInstance a = mob.getAttribute(attribute);
        if (a != null && a.getModifier(id) == null) {
            a.addPermanentModifier(new AttributeModifier(id, "rangi beyond strong", by, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
    }

    // ------------------------------------------------------------------ remembered

    /** Which worlds have been made in this save, to be made again when it starts. */
    static final class Remembered extends SavedData {
        private static final String NAME = "rangi_beyond_worlds";
        final Set<Long> cells = new LinkedHashSet<>();

        static Remembered of(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(Remembered::load, Remembered::new, NAME);
        }

        static Remembered load(CompoundTag tag) {
            Remembered r = new Remembered();
            for (long cell : tag.getLongArray("cells")) r.cells.add(cell);
            return r;
        }

        void remember(Place p) {
            if (cells.add((long) p.cx() << 32 | (p.cz() & 0xFFFFFFFFL))) setDirty();
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putLongArray("cells", cells.stream().mapToLong(Long::longValue).toArray());
            return tag;
        }
    }
}
