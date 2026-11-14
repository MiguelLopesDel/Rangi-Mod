package io.github.miguellopesdel.rangi.firmament;

import io.github.miguellopesdel.rangi.Rangi;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Digs an impact crater a chunk at a time, writing into the chunk sections instead of placing blocks
 * one by one through the level (no block updates, no neighbour notifications, no per-block light):
 *
 * <ul>
 *   <li>A section that lies wholly above the crater floor is swapped for a fresh, empty one; the
 *       others are cut column by column straight in their palette.</li>
 *   <li>The crater opens from ground zero outward, following the shock wave. Chunks the wave has not
 *       reached yet are built ahead on worker threads, from copies of their sections; when the wave
 *       gets there, the server thread only swaps the finished sections in. A per-chunk stamp throws
 *       away a copy that went stale meanwhile (another blast, a player's edit), and that chunk is cut
 *       on the spot instead.</li>
 *   <li>Chunks that are not loaded are never loaded or generated for it (thousands of them, for a
 *       crater hundreds of blocks wide, would stall the server): they are cut when they load of
 *       themselves, whenever that is, someone coming near; craters still waiting on some are kept
 *       with the world, so a crater is as wide as it is however long it takes to see all of it.</li>
 *   <li>Light is fixed in one batch per tick: once all of the tick's chunks are written, their
 *       heightmaps and light sources are rebuilt, the light engine relights them, and each chunk is
 *       sent once to the players watching it.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CraterCarver {
    /** Server time each tick may spend writing craters. */
    private static final long BUDGET_NANOS = 15_000_000L;
    /** Ticks the opening takes to reach the rim: it rides the shock wave out. */
    static final int WAVE_TICKS = 30;
    /** How far past the wave front chunks are built ahead. */
    private static final double BUILD_AHEAD = 48;
    private static final int MAX_CHUNKS_PER_TICK = 32;
    private static final int MAX_BUILDS_IN_FLIGHT = 96;
    private static final TicketType<ChunkPos> TICKET =
            TicketType.create("rangi_crater", Comparator.comparingLong(ChunkPos::toLong));
    private static final ExecutorService BUILDERS = Executors.newFixedThreadPool(
            Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors() - 2)), runnable -> {
                Thread thread = new Thread(runnable, "Rangi crater builder");
                thread.setDaemon(true);
                thread.setPriority(Thread.NORM_PRIORITY - 1);
                return thread;
            });

    private static final List<Job> JOBS = new ArrayList<>();
    /** Chunks that have loaded (by their level and position), to be cut by whichever crater waits on them. */
    private static final java.util.concurrent.ConcurrentLinkedQueue<Object[]> LOADED = new java.util.concurrent.ConcurrentLinkedQueue<>();
    /** Bumped whenever a chunk's blocks change under a build: a build made before is stale. */
    private static final Map<ResourceKey<Level>, Long2IntOpenHashMap> STAMPS = new HashMap<>();

    private CraterCarver() {}

    /** Starts digging a bowl of the given radius around the centre; it opens over the next ticks. */
    public static void start(ServerLevel level, BlockPos centre, int radius) {
        if (radius <= 0) return;
        JOBS.add(new Job(level, centre, radius));
    }

    /** Starts a crater whose rim takes this many ticks to open all the way out. */
    public static void start(ServerLevel level, BlockPos centre, int radius, int waveTicks) {
        if (radius <= 0) return;
        Job job = new Job(level, centre, radius);
        job.waveTicks = Math.max(1, waveTicks);
        JOBS.add(job);
    }

    /** An impact crater opening as fast as a crater that size forms (its rim out in so many ticks). */
    public static java.util.function.BooleanSupplier startImpact(ServerLevel level, BlockPos centre, int radius, int waveTicks) {
        if (radius <= 0) return () -> true;
        Job job = new Job(level, centre, radius);
        job.waveTicks = Math.max(1, waveTicks);
        JOBS.add(job);
        return () -> job.finished;
    }

    /** Starts an impact crater with a faster front, using the same shared work budget. */
    public static java.util.function.BooleanSupplier startImpact(ServerLevel level, BlockPos centre, int radius) {
        if (radius <= 0) return () -> true;
        Job job = new Job(level, centre, radius);
        job.waveTicks = 10;
        JOBS.add(job);
        return () -> job.finished;
    }

    /**
     * A pit dug by something other than a falling star: as deep as asked (all the way down, if need
     * be), opening over so many ticks, never touching a sphere about a point that may move while it
     * opens, and leaving the blocks `keep` names as they are. Its floor is not scorched.
     */
    public static java.util.function.BooleanSupplier startPit(ServerLevel level, BlockPos centre, int radius, int depth, int waveTicks,
                                                             java.util.function.Supplier<net.minecraft.world.phys.Vec3> spare, double spareRadius,
                                                             java.util.function.Predicate<BlockState> keep) {
        if (radius <= 0) return () -> true;
        Job job = new Job(level, centre, radius);
        job.waveTicks = Math.max(1, waveTicks);
        job.depth = Math.max(1, depth);
        job.scorch = false;
        job.spareSource = spare;
        job.spare = spare == null ? null : spare.get();
        job.spareRadius = spareRadius;
        job.keep = keep;
        JOBS.add(job);
        return () -> job.finished;
    }

    /**
     * Everything above a floor of one's own choosing taken out of a stretch of ground (a whole mountain,
     * down to the bedrock): `floor` gives, for a column, the highest block left (Integer.MIN_VALUE: the
     * column is left alone), opening out from the centre over so many ticks as far as `radius`. Nothing is
     * scorched; what cannot be broken stays.
     */
    public static java.util.function.BooleanSupplier startColumns(ServerLevel level, BlockPos centre, int radius, int waveTicks,
                                                                  java.util.function.IntBinaryOperator floor) {
        return startColumns(level, centre, radius, waveTicks, floor, null);
    }

    /**
     * The same, counting what it takes out, kind by kind, into `tally` as it goes (from wherever it cuts; a
     * section wholly taken is counted by its palette, never block by block).
     */
    public static java.util.function.BooleanSupplier startColumns(ServerLevel level, BlockPos centre, int radius, int waveTicks,
                                                                  java.util.function.IntBinaryOperator floor,
                                                                  java.util.Map<BlockState, java.util.concurrent.atomic.LongAdder> tally) {
        return startColumns(level, centre, radius, waveTicks, floor, tally, Integer.MAX_VALUE);
    }

    /** The same, nothing above `ceiling` touched (a box cut out of the world, not everything up to the sky). */
    public static java.util.function.BooleanSupplier startColumns(ServerLevel level, BlockPos centre, int radius, int waveTicks,
                                                                  java.util.function.IntBinaryOperator floor,
                                                                  java.util.Map<BlockState, java.util.concurrent.atomic.LongAdder> tally, int ceiling) {
        if (radius <= 0) return () -> true;
        Job job = new Job(level, centre, radius);
        job.ceiling = ceiling;
        job.waveTicks = Math.max(1, waveTicks);
        job.scorch = false;
        job.floorOf = floor;
        job.tally = tally;
        JOBS.add(job);
        return () -> job.finished;
    }

    /** Pits of every kind in progress, as a bound for whoever starts many of them. */
    public static int running() {
        return JOBS.size();
    }

    /**
     * The crater floor at a column, or {@link Integer#MIN_VALUE} outside the crater: a bowl as deep as
     * a third of its radius, dug down from the centre's height.
     */
    static int floorAt(int centreX, int centreY, int centreZ, int radius, int x, int z) {
        return floorAt(centreX, centreY, centreZ, radius, radius * 0.32, x, z);
    }

    /** The same bowl, as deep as asked. */
    static int floorAt(int centreX, int centreY, int centreZ, int radius, double depth, int x, int z) {
        double dx = x - centreX;
        double dz = z - centreZ;
        double d2 = (dx * dx + dz * dz) / ((double) radius * radius);
        if (d2 >= 1) return Integer.MIN_VALUE;
        return (int) Math.floor(centreY - depth * (1 - d2));
    }

    /** Feather the moving rim by one chunk instead of clearing a whole chunk on first contact. */
    static int floorAtWave(int centreX, int centreY, int centreZ, int radius, double wave, int x, int z) {
        return floorAtWave(centreX, centreY, centreZ, radius, radius * 0.32, wave, x, z);
    }

    static int floorAtWave(int centreX, int centreY, int centreZ, int radius, double depth, double wave, int x, int z) {
        int floor = floorAt(centreX, centreY, centreZ, radius, depth, x, z);
        if (floor == Integer.MIN_VALUE || wave >= radius) return floor;
        double distance = Math.hypot((double) x - centreX, (double) z - centreZ);
        if (distance >= wave) return Integer.MIN_VALUE;
        double t = Math.min(1, Math.max(0, (wave - distance) / 16.0));
        double opened = t * t * (3 - 2 * t);
        return (int) Math.floor(centreY + (floor - centreY) * opened);
    }

    /** The radius the opening has reached `ticks` after the blast. */
    static double waveRadius(int radius, int ticks) {
        double t = Math.min(1, Math.max(0, ticks) / (double) WAVE_TICKS);
        // fast at first, like the shock front
        return radius * (1 - (1 - t) * (1 - t));
    }

    // ---------------------------------------------------------------- events

    /** A chunk loaded: any crater still waiting on it cuts it (in the next tick, on the server thread). */
    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (JOBS.isEmpty() || !(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        LOADED.add(new Object[]{level.dimension(), chunk.getPos().toLong()});
    }

    /** A level loaded: the craters it was left with, still waiting on chunks not yet loaded, go on waiting. */
    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Saved saved = saved(level);
        for (Saved.Record r : saved.records) {
            Job job = new Job(level, new BlockPos(r.x, r.y, r.z), r.radius);
            job.depth = r.depth;
            job.scorch = r.scorch;
            job.waveTicks = 1;
            job.cursor = job.chunks.size();
            for (long key : r.pending) job.deferred.put(key, false);
            if (!job.deferred.isEmpty()) JOBS.add(job);
        }
        saved.records.clear();
        // (what was read is running now: written again as it goes, never left on disk to be dug a second time)
        saved.setDirty();
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (Object[] loaded; (loaded = LOADED.poll()) != null; ) {
            for (Job job : JOBS)
                if (job.level.dimension() == loaded[0] && job.deferred.containsKey((Long) loaded[1])) job.ready.add((Long) loaded[1]);
        }
        if (JOBS.isEmpty()) return;
        // (what is waiting kept with the world, now and then, so a save finds it as it is)
        if (event.getServer().getTickCount() % 100 == 0)
            for (Job job : JOBS) if (job.keepable()) saved(job.level).setDirty();
        long deadline = System.nanoTime() + BUDGET_NANOS;
        Iterator<Job> iterator = JOBS.iterator();
        while (iterator.hasNext()) {
            Job job = iterator.next();
            job.tick(deadline);
            if (job.isDone()) {
                job.finish();
                iterator.remove();
            }
        }
    }

    /** Someone else changed a chunk: anything built ahead from it is out of date. */
    @SubscribeEvent
    public static void onBlockPlaced(BlockEvent.EntityPlaceEvent event) {
        bump(event.getLevel(), event.getPos());
    }

    @SubscribeEvent
    public static void onBlockBroken(BlockEvent.BreakEvent event) {
        bump(event.getLevel(), event.getPos());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        // what is loaded is finished now so the crater is saved whole; what is not is kept with the world,
        // to be cut when it loads next time
        for (Job job : JOBS) {
            job.finishLoaded();
            if (job.keepable() && !job.deferred.isEmpty()) {
                Saved saved = saved(job.level);
                saved.records.add(Saved.Record.of(job));
                saved.setDirty();
            }
        }
        JOBS.clear();
        STAMPS.clear();
        LOADED.clear();
    }

    private static Saved saved(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Saved::load, Saved::new, "rangi_craters");
    }

    /** The craters a level was left with, still waiting on chunks that have not loaded since. */
    static final class Saved extends net.minecraft.world.level.saveddata.SavedData {
        record Record(int x, int y, int z, int radius, double depth, boolean scorch, long[] pending) {
            static Record of(Job job) {
                long[] pending = new long[job.deferred.size()];
                int i = 0;
                for (long key : job.deferred.keySet()) pending[i++] = key;
                return new Record(job.cx, job.cy, job.cz, job.radius, job.depth, job.scorch, pending);
            }
        }

        final List<Record> records = new ArrayList<>();

        static Saved load(net.minecraft.nbt.CompoundTag tag) {
            Saved saved = new Saved();
            for (net.minecraft.nbt.Tag t : tag.getList("craters", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                net.minecraft.nbt.CompoundTag c = (net.minecraft.nbt.CompoundTag) t;
                saved.records.add(new Record(c.getInt("x"), c.getInt("y"), c.getInt("z"), c.getInt("radius"), c.getDouble("depth"),
                        c.getBoolean("scorch"), c.getLongArray("pending")));
            }
            return saved;
        }

        @Override
        public net.minecraft.nbt.CompoundTag save(net.minecraft.nbt.CompoundTag tag) {
            net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
            List<Record> all = new ArrayList<>(records);
            // the craters running now in the level it is kept for, as they are
            for (Job job : JOBS)
                if (job.keepable() && !job.deferred.isEmpty() && saved(job.level) == this) all.add(Record.of(job));
            for (Record r : all) {
                net.minecraft.nbt.CompoundTag c = new net.minecraft.nbt.CompoundTag();
                c.putInt("x", r.x());
                c.putInt("y", r.y());
                c.putInt("z", r.z());
                c.putInt("radius", r.radius());
                c.putDouble("depth", r.depth());
                c.putBoolean("scorch", r.scorch());
                c.putLongArray("pending", r.pending());
                list.add(c);
            }
            tag.put("craters", list);
            return tag;
        }
    }

    static void bump(LevelAccessor accessor, BlockPos pos) {
        if (JOBS.isEmpty() || !(accessor instanceof ServerLevel level)) return;
        bump(level, ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
    }

    /** Direct section writers must invalidate worker snapshots before changing a chunk. */
    public static void invalidate(ServerLevel level, BlockPos pos) {
        bump(level, pos);
    }

    private static void bump(ServerLevel level, long chunk) {
        STAMPS.computeIfAbsent(level.dimension(), key -> new Long2IntOpenHashMap()).addTo(chunk, 1);
    }

    private static int stamp(ServerLevel level, long chunk) {
        Long2IntOpenHashMap stamps = STAMPS.get(level.dimension());
        return stamps == null ? 0 : stamps.get(chunk);
    }

    // ---------------------------------------------------------------- one crater

    /** A chunk built ahead: the job and the stamp of the chunk when its sections were copied. */
    private record Build(LevelChunk chunk, CompletableFuture<Built> job, int stamp) {}

    /** The sections a builder produced: `dirty` ones replace the chunk's, `lit` ones need their light status refreshed. */
    private record Built(LevelChunkSection[] sections, boolean[] dirty, boolean[] lit) {}

    private static final class Job {
        final ServerLevel level;
        final int cx, cy, cz, radius;
        final long startTick;
        int waveTicks = WAVE_TICKS;
        boolean finished;
        /** How deep the middle goes; whether the floor is scorched as a star's is. */
        double depth;
        boolean scorch = true;
        /** A sphere left whole (where whoever dug it stands), followed as it moves; blocks left whole. */
        java.util.function.Supplier<net.minecraft.world.phys.Vec3> spareSource;
        volatile net.minecraft.world.phys.Vec3 spare;
        double spareRadius;
        java.util.function.Predicate<BlockState> keep;
        /** Where its floor is, column by column, if it is not a bowl (see startColumns). */
        java.util.function.IntBinaryOperator floorOf;
        /** What it took out, kind by kind, if it is to be counted (see startColumns). */
        java.util.Map<BlockState, java.util.concurrent.atomic.LongAdder> tally;
        /** Nothing above this is cut (columns cut up to the sky if it is not set). */
        int ceiling = Integer.MAX_VALUE;
        final int minY, maxY;
        final BlockState air = Blocks.AIR.defaultBlockState();
        /** Chunks in the order the wave reaches them, with the distance at which it does. */
        final List<ChunkPos> chunks = new ArrayList<>();
        final List<Double> distances = new ArrayList<>();
        int cursor;
        /** Chunks the wave reached while they were not loaded, with whether they hold a ticket. */
        final Map<Long, Boolean> deferred = new LinkedHashMap<>();
        /** Chunks intersecting the moving rim, with the last radius applied to their columns. */
        final Map<Long, Double> frontier = new LinkedHashMap<>();
        final Long2ObjectOpenHashMap<Build> builds = new Long2ObjectOpenHashMap<>();
        final LongOpenHashSet built = new LongOpenHashSet();
        /** Chunks it waits on that have loaded since, to be cut in turn. */
        final java.util.ArrayDeque<Long> ready = new java.util.ArrayDeque<>();

        /** Whether it can be kept with the world while it waits (nothing about it that cannot be written down). */
        boolean keepable() {
            return floorOf == null && keep == null && spareSource == null && tally == null && ceiling == Integer.MAX_VALUE;
        }

        Job(ServerLevel level, BlockPos centre, int radius) {
            this.level = level;
            this.cx = centre.getX();
            this.cy = centre.getY();
            this.cz = centre.getZ();
            this.radius = radius;
            this.depth = radius * 0.32;
            this.startTick = level.getGameTime();
            this.minY = level.getMinBuildHeight();
            this.maxY = level.getMaxBuildHeight() - 1;
            int reach = (radius >> 4) + 1;
            ChunkPos middle = new ChunkPos(centre);
            List<ChunkPos> all = new ArrayList<>();
            Map<ChunkPos, Double> near = new HashMap<>();
            for (int x = -reach; x <= reach; x++)
                for (int z = -reach; z <= reach; z++) {
                    ChunkPos pos = new ChunkPos(middle.x + x, middle.z + z);
                    // the nearest point of the chunk to the centre: the wave reaches it there first
                    double nx = Math.max(pos.getMinBlockX(), Math.min(cx, pos.getMaxBlockX())) - cx;
                    double nz = Math.max(pos.getMinBlockZ(), Math.min(cz, pos.getMaxBlockZ())) - cz;
                    double d = Math.sqrt(nx * nx + nz * nz);
                    if (d < radius) {
                        all.add(pos);
                        near.put(pos, d);
                    }
                }
            all.sort(Comparator.comparingDouble(near::get));
            for (ChunkPos pos : all) {
                chunks.add(pos);
                distances.add(near.get(pos));
            }
        }

        boolean isDone() {
            return cursor >= chunks.size() && deferred.isEmpty() && frontier.isEmpty();
        }

        void tick(long deadline) {
            if (spareSource != null) {
                net.minecraft.world.phys.Vec3 now = spareSource.get();
                if (now != null) spare = now;
            }
            double wave = waveRadius(radius, (int) ((level.getGameTime() - startTick) * WAVE_TICKS / waveTicks));
            buildAhead(wave + BUILD_AHEAD);

            List<LevelChunk> written = new ArrayList<>();
            int budget = MAX_CHUNKS_PER_TICK;
            // first the chunks that were waiting and have loaded since
            while (!ready.isEmpty() && budget > 0 && System.nanoTime() < deadline) {
                long key = ready.poll();
                Boolean ticketed = deferred.get(key);
                if (ticketed == null) continue;
                ChunkPos pos = new ChunkPos(key);
                LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
                if (chunk == null) continue; // (gone again before its turn: it waits for the next time)
                if (write(chunk, wave)) written.add(chunk);
                if (ticketed) level.getChunkSource().removeRegionTicket(TICKET, pos, 0, pos);
                deferred.remove(key);
                budget--;
            }
            // Revisit only the thin moving rim. Reserve half the chunk budget for new chunks.
            int revisits = MAX_CHUNKS_PER_TICK / 2;
            for (Map.Entry<Long, Double> entry : new ArrayList<>(frontier.entrySet())) {
                if (budget <= 0 || revisits <= 0 || System.nanoTime() >= deadline) break;
                if (wave < radius && wave - entry.getValue() < 4) continue;
                ChunkPos pos = new ChunkPos(entry.getKey());
                LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
                if (chunk == null) {
                    frontier.remove(entry.getKey());
                    deferred.putIfAbsent(entry.getKey(), false);
                    continue;
                }
                if (write(chunk, wave) && !written.contains(chunk)) written.add(chunk);
                budget--;
                revisits--;
            }
            // then the wave front
            while (cursor < chunks.size() && distances.get(cursor) <= wave && budget > 0 && System.nanoTime() < deadline) {
                ChunkPos pos = chunks.get(cursor++);
                LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
                if (chunk == null) {
                    deferred.put(pos.toLong(), false);
                    continue;
                }
                if (write(chunk, wave)) written.add(chunk);
                budget--;
            }
            relightAndResend(level, written);
        }

        /** Copies the sections of loaded chunks the wave is about to reach and cuts them on worker threads. */
        private void buildAhead(double reach) {
            for (int i = cursor; i < chunks.size() && distances.get(i) <= reach && builds.size() < MAX_BUILDS_IN_FLIGHT; i++) {
                ChunkPos pos = chunks.get(i);
                long key = pos.toLong();
                if (built.contains(key)) continue;
                LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
                if (chunk == null) continue;
                // where the spared sphere may wander, the chunk is cut on the spot, as it is then
                if (nearSpare(pos, 48)) continue;
                built.add(key);
                LevelChunkSection[] live = chunk.getSections();
                List<PalettedContainer<BlockState>> states = new ArrayList<>(live.length);
                List<PalettedContainerRO<Holder<Biome>>> biomes = new ArrayList<>(live.length);
                for (LevelChunkSection section : live) {
                    states.add(section.hasOnlyAir() ? null : copy(section.getStates()));
                    biomes.add(section.getBiomes());
                }
                builds.put(key, new Build(chunk, CompletableFuture.supplyAsync(() -> build(pos, states, biomes), BUILDERS),
                        stamp(level, key)));
            }
        }

        /** On a worker thread: cuts the copied sections; touches nothing shared. */
        private Built build(ChunkPos pos, List<PalettedContainer<BlockState>> states,
                            List<PalettedContainerRO<Holder<Biome>>> biomes) {
            LevelChunkSection[] sections = new LevelChunkSection[states.size()];
            for (int i = 0; i < sections.length; i++)
                if (states.get(i) != null) sections[i] = new LevelChunkSection(states.get(i), biomes.get(i));
            boolean[] dirty = new boolean[sections.length];
            boolean[] lit = new boolean[sections.length];
            carve(pos, sections, floors(pos), dirty, lit, scorch);
            return new Built(sections, dirty, lit);
        }

        /** Writes the crater into a loaded chunk: swaps in what was built ahead, or cuts it now. */
        private boolean write(LevelChunk chunk, double wave) {
            ChunkPos pos = chunk.getPos();
            long key = pos.toLong();
            boolean complete = wave >= radius || wave >= farthestColumn(pos) + 16;
            int[] floor = complete ? floors(pos) : floors(pos, wave);
            if (floor == null) {
                // Not opened yet, though the wave has reached the chunk: the centre chunk on the
                // blast's first tick (a wave of radius 0 opens no column). It stays on the rim to be
                // revisited; dropped here, the cursor has passed it and it was never cut, leaving an
                // untouched chunk standing in the crater.
                if (complete) frontier.remove(key);
                else frontier.put(key, wave);
                return false;
            }
            if (complete) frontier.remove(key);
            else frontier.put(key, wave);
            LevelChunkSection[] sections = chunk.getSections();
            boolean[] dirty;
            boolean[] lit;
            Build build = builds.remove(key);
            Built ready = null;
            if (build != null) {
                if (complete && build.chunk() == chunk && build.stamp() == stamp(level, key) && build.job().isDone()
                        && !build.job().isCompletedExceptionally() && !nearSpare(pos, 32)) ready = build.job().join();
                else build.job().cancel(false);
            }
            if (ready != null) {
                dirty = ready.dirty();
                lit = ready.lit();
                for (int i = 0; i < sections.length; i++)
                    if (dirty[i]) sections[i] = ready.sections()[i];
            } else {
                dirty = new boolean[sections.length];
                lit = new boolean[sections.length];
                carve(pos, sections, floor, dirty, lit, complete && scorch);
            }
            boolean any = false;
            ThreadedLevelLightEngine light = level.getChunkSource().getLightEngine();
            for (int i = 0; i < sections.length; i++) {
                any |= dirty[i];
                // as the light engine expects after a direct write: only sections still holding blocks
                // are reported, an emptied one keeps its light data until the relight settles it
                if (lit[i] && !sections[i].hasOnlyAir())
                    light.updateSectionStatus(SectionPos.of(pos, level.getSectionYFromSectionIndex(i)), false);
            }
            if (!any) return false;
            bump(level, key);
            for (BlockPos entity : new ArrayList<>(chunk.getBlockEntitiesPos())) {
                int f = floor[(entity.getX() & 15) * 16 + (entity.getZ() & 15)];
                if (f != Integer.MIN_VALUE && entity.getY() > f && !spared(entity.getX(), entity.getY(), entity.getZ())
                        && !kept(chunk.getBlockState(entity))) chunk.removeBlockEntity(entity);
            }
            return true;
        }

        /** The floor of each column of a chunk (x * 16 + z), or null when none lies in the crater. */
        private double farthestColumn(ChunkPos pos) {
            double dx = Math.max(Math.abs((double) pos.getMinBlockX() - cx), Math.abs((double) pos.getMaxBlockX() - cx));
            double dz = Math.max(Math.abs((double) pos.getMinBlockZ() - cz), Math.abs((double) pos.getMaxBlockZ() - cz));
            return Math.hypot(dx, dz);
        }

        private int[] floors(ChunkPos pos) { return floors(pos, radius); }

        private int[] floors(ChunkPos pos, double wave) {
            int[] floor = new int[256];
            boolean any = false;
            for (int x = 0; x < 16; x++)
                for (int z = 0; z < 16; z++) {
                    int wx = pos.getMinBlockX() + x, wz = pos.getMinBlockZ() + z;
                    int f;
                    if (floorOf == null) f = floorAtWave(cx, cy, cz, radius, depth, wave, wx, wz);
                    else f = Math.hypot(wx - cx, wz - cz) <= wave ? floorOf.applyAsInt(wx, wz) : Integer.MIN_VALUE;
                    if (f != Integer.MIN_VALUE) {
                        f = Math.max(f, minY);
                        any = true;
                    }
                    floor[x * 16 + z] = f;
                }
            return any ? floor : null;
        }

        /** Cuts the sections down to the floor and scorches it; marks what changed. Safe off-thread on copies. */
        private void carve(ChunkPos pos, LevelChunkSection[] sections, int[] floor, boolean[] dirty, boolean[] lit, boolean scorch) {
            if (floor == null) return;
            int columns = 0;
            int highest = Integer.MIN_VALUE;
            for (int f : floor)
                if (f != Integer.MIN_VALUE) {
                    columns++;
                    highest = Math.max(highest, f);
                }
            int sectionMinY = minY >> 4;
            for (int i = 0; i < sections.length; i++) {
                LevelChunkSection section = sections[i];
                if (section == null || section.hasOnlyAir()) continue;
                int bottom = (sectionMinY + i) << 4;
                boolean unbreakable = section.maybeHas(this::kept);
                if (bottom > ceiling) continue;
                if (columns == 256 && bottom > highest && bottom + 15 <= ceiling && !unbreakable && !spareTouches(pos, bottom)) {
                    // wholly above the floor: a fresh empty section, in one go
                    if (tally != null) section.getStates().count((state, n) -> {
                        if (!state.isAir()) count(state, n);
                    });
                    sections[i] = new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, air,
                            PalettedContainer.Strategy.SECTION_STATES), section.getBiomes());
                    dirty[i] = true;
                    continue;
                }
                boolean changed = false;
                for (int x = 0; x < 16; x++)
                    for (int z = 0; z < 16; z++) {
                        int f = floor[x * 16 + z];
                        if (f == Integer.MIN_VALUE || f >= bottom + 15) continue;
                        // the spared sphere's span in this column, if it crosses it
                        int spareLow = Integer.MAX_VALUE, spareHigh = Integer.MIN_VALUE;
                        net.minecraft.world.phys.Vec3 keepOut = spare;
                        if (keepOut != null) {
                            double hx = pos.getMinBlockX() + x + 0.5 - keepOut.x, hz = pos.getMinBlockZ() + z + 0.5 - keepOut.z;
                            double h2 = spareRadius * spareRadius - hx * hx - hz * hz;
                            if (h2 > 0) {
                                double half = Math.sqrt(h2);
                                spareLow = (int) Math.floor(keepOut.y - half);
                                spareHigh = (int) Math.ceil(keepOut.y + half);
                            }
                        }
                        for (int y = Math.max(0, f - bottom + 1); y < 16; y++) {
                            int wy = bottom + y;
                            if (wy > ceiling) break;
                            if (wy >= spareLow && wy <= spareHigh) continue;
                            BlockState old = section.getBlockState(x, y, z);
                            if (old.isAir() || kept(old)) continue;
                            section.setBlockState(x, y, z, air, false);
                            if (tally != null) count(old, 1);
                            changed = true;
                        }
                    }
                if (changed) dirty[i] = lit[i] = true;
            }
            // Only scorch the final floor, never the temporary heights along the moving rim.
            if (!scorch) return;
            for (int x = 0; x < 16; x++)
                for (int z = 0; z < 16; z++) {
                    int f = floor[x * 16 + z];
                    if (f == Integer.MIN_VALUE || f < minY || f > maxY) continue;
                    int index = (f >> 4) - sectionMinY;
                    LevelChunkSection section = sections[index];
                    if (section == null || section.hasOnlyAir()) continue;
                    BlockState old = section.getBlockState(x, f & 15, z);
                    if (old.isAir() || kept(old)) continue;
                    int wx = pos.getMinBlockX() + x;
                    int wz = pos.getMinBlockZ() + z;
                    double d = Math.sqrt((double) (wx - cx) * (wx - cx) + (double) (wz - cz) * (wz - cz)) / radius;
                    BlockState burnt = scorched(d, wx, wz);
                    if (burnt != old) {
                        section.setBlockState(x, f & 15, z, burnt, false);
                        dirty[index] = lit[index] = true;
                    }
                }
        }

        private void count(BlockState state, long n) {
            tally.computeIfAbsent(state, k -> new java.util.concurrent.atomic.LongAdder()).add(n);
        }

        /** Whether a block stays: nothing breaks what cannot be broken, nor what this pit was told to leave. */
        boolean kept(BlockState state) {
            return unbreakable(state) || keep != null && keep.test(state);
        }

        /** Whether a point lies in the spared sphere. */
        boolean spared(double x, double y, double z) {
            net.minecraft.world.phys.Vec3 s = spare;
            if (s == null) return false;
            double dx = x + 0.5 - s.x, dy = y + 0.5 - s.y, dz = z + 0.5 - s.z;
            return dx * dx + dy * dy + dz * dz <= spareRadius * spareRadius;
        }

        /** Whether the spared sphere reaches into the section of this chunk starting at `bottom`. */
        boolean spareTouches(ChunkPos pos, int bottom) {
            net.minecraft.world.phys.Vec3 s = spare;
            if (s == null) return false;
            double nx = Math.max(pos.getMinBlockX(), Math.min(s.x, pos.getMaxBlockX() + 1)) - s.x;
            double ny = Math.max(bottom, Math.min(s.y, bottom + 16)) - s.y;
            double nz = Math.max(pos.getMinBlockZ(), Math.min(s.z, pos.getMaxBlockZ() + 1)) - s.z;
            return nx * nx + ny * ny + nz * nz <= spareRadius * spareRadius;
        }

        /** Whether the spared sphere is within `margin` of the chunk (sideways). */
        boolean nearSpare(ChunkPos pos, double margin) {
            net.minecraft.world.phys.Vec3 s = spare;
            if (s == null) return false;
            double nx = Math.max(pos.getMinBlockX(), Math.min(s.x, pos.getMaxBlockX() + 1)) - s.x;
            double nz = Math.max(pos.getMinBlockZ(), Math.min(s.z, pos.getMaxBlockZ() + 1)) - s.z;
            double r = spareRadius + margin;
            return nx * nx + nz * nz <= r * r;
        }

        /** Asks the server to load the chunks the wave is waiting on, a bounded number at a time. */
        void finish() {
            finished = true;
            // (done: kept with the world no more, so a later load does not dig it all over again)
            if (keepable()) saved(level).setDirty();
            for (Build build : builds.values()) build.job().cancel(false);
            builds.clear();
            Rangi.LOGGER.debug("Crater of radius {} finished in {} ticks", radius, level.getGameTime() - startTick);
        }

        void finishLoaded() {
            List<LevelChunk> written = new ArrayList<>();
            while (cursor < chunks.size()) deferred.putIfAbsent(chunks.get(cursor++).toLong(), false);
            for (long key : frontier.keySet()) deferred.putIfAbsent(key, false);
            frontier.clear();
            for (Map.Entry<Long, Boolean> entry : deferred.entrySet()) {
                ChunkPos pos = new ChunkPos(entry.getKey());
                LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
                if (chunk != null && write(chunk, radius)) written.add(chunk);
                if (entry.getValue()) level.getChunkSource().removeRegionTicket(TICKET, pos, 0, pos);
            }
            deferred.clear();
            relightAndResend(level, written);
            finish();
        }
    }

    /**
     * A copy of a section's blocks that a worker thread may change on its own. Not
     * {@link PalettedContainer#copy()}: that copy's palette still reports its growth to the
     * original container, so a worker adding a block kind (the scorched floor does) would resize the
     * live chunk's storage from another thread and leave the copy too narrow for its own ids. A
     * round trip through the network format builds a container that is wholly its own.
     */
    static PalettedContainer<BlockState> copy(PalettedContainer<BlockState> source) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer(source.getSerializedSize()));
        try {
            source.write(buffer);
            PalettedContainer<BlockState> copy = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY,
                    Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
            copy.read(buffer);
            return copy;
        } finally {
            buffer.release();
        }
    }

    /** The scorched ground at a fraction `d` of the radius from ground zero, speckled per column. */
    static BlockState scorched(double d, int x, int z) {
        int hash = (x * 73_428_767) ^ (z * 912_931);
        double speckle = ((hash >>> 8) & 1023) / 1023.0;
        if (d < 0.25) return speckle < 0.18 ? Blocks.MAGMA_BLOCK.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState();
        if (d < 0.6) return speckle < 0.5 ? Blocks.BASALT.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState();
        return speckle < 0.55 ? Blocks.COARSE_DIRT.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
    }

    private static boolean unbreakable(BlockState state) {
        return state.getBlock().defaultDestroyTime() < 0;
    }

    /**
     * The batched light fix for the chunks written this tick: heightmaps and sky-light sources are
     * rebuilt for all of them, each chunk is sent at once to whoever watches it (so the crater shows
     * straight away), the light engine is asked to relight them, and once it has, their light is sent
     * again. The server's light engine works on its own thread, so the light in the first packet is
     * still the old light (dark where the ground was); and the server only sends later light changes to
     * players at the edge of their view (the rest are expected to work light out themselves from the
     * blocks changing, which a whole chunk sent does not make them do): without the second packet the
     * carved ground stays dark for them until the chunk is loaded again.
     */
    public static void relightAndResend(ServerLevel level, List<LevelChunk> chunks) {
        if (chunks.isEmpty()) return;
        ThreadedLevelLightEngine light = level.getChunkSource().getLightEngine();
        for (LevelChunk chunk : chunks) {
            Heightmap.primeHeightmaps(chunk, EnumSet.allOf(Heightmap.Types.class));
            chunk.initializeLightSources();
            chunk.setUnsaved(true);
        }
        for (LevelChunk chunk : chunks) {
            ClientboundLevelChunkWithLightPacket packet = new ClientboundLevelChunkWithLightPacket(chunk, light, null, null);
            for (ServerPlayer player : level.getChunkSource().chunkMap.getPlayers(chunk.getPos(), false))
                player.connection.send(packet);
        }
        for (LevelChunk chunk : chunks) {
            net.minecraft.world.level.ChunkPos pos = chunk.getPos();
            light.lightChunk(chunk, false).thenRunAsync(() -> {
                if (level.getChunkSource().getChunkNow(pos.x, pos.z) == null) return;
                var lit = new net.minecraft.network.protocol.game.ClientboundLightUpdatePacket(pos, light, null, null);
                for (ServerPlayer player : level.getChunkSource().chunkMap.getPlayers(pos, false))
                    player.connection.send(lit);
            }, level.getServer());
        }
        light.tryScheduleUpdate();
    }
}
