package io.github.miguellopesdel.rangi.launch;

import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.shorts.ShortOpenHashSet;
import it.unimi.dsi.fastutil.shorts.ShortSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

/**
 * Many blocks cut in one tick, written straight into their chunk sections rather than set one by
 * one through the level: no neighbour updates, no block events, no per-block packets. When the
 * batch closes, each changed section gets its heightmaps fixed, its light checked block by block,
 * its chunk marked for saving, and one packet carrying all its changed blocks to the players who
 * watch it (the way placing blocks is sent, so clients only rebuild what changed).
 *
 * <p>Cutting through a living world needs a little more than that: sections emptied by the cut tell the light
 * engine, as vanilla does; liquids beside a cut get a tick so they flow into it; and blocks that
 * carry more than their state (containers, villagers' points of interest) still go through the
 * level, so nothing they hold is lost or left dangling.
 */
public final class TerrainBatch implements AutoCloseable {
    private static final Heightmap.Types[] HEIGHTMAPS = {Heightmap.Types.MOTION_BLOCKING,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.WORLD_SURFACE};

    private final ServerLevel level;
    /** Per section: the blocks changed in it (section-relative, packed). */
    private final Long2ObjectLinkedOpenHashMap<ShortSet> changes = new Long2ObjectLinkedOpenHashMap<>();
    /** Per section: whether it held only air before this batch touched it. */
    private final Long2BooleanOpenHashMap wasEmpty = new Long2BooleanOpenHashMap();
    /** Break particles sent this batch: a handful show the cut, thousands would only flood the network. */
    private int particles;
    private static final int MAX_PARTICLES = 24;
    private long cachedChunkKey = Long.MIN_VALUE;
    private LevelChunk cachedChunk;
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet invalidated =
            new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

    private void invalidate(BlockPos pos) {
        if (invalidated.add(cachedChunkKey)) {
            io.github.miguellopesdel.rangi.firmament.CraterCarver.invalidate(level, pos);
        }
    }

    public TerrainBatch(ServerLevel level) {
        this.level = level;
    }

    private LevelChunk chunk(BlockPos pos) {
        long key = (long) (pos.getX() >> 4) << 32 | (pos.getZ() >> 4) & 0xFFFFFFFFL;
        if (key != cachedChunkKey) {
            cachedChunkKey = key;
            cachedChunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        }
        return cachedChunk;
    }

    /** Whether one more break puff may be shown this batch (a few, spread over what was cut). */
    public boolean particle() {
        return particles < MAX_PARTICLES && level.random.nextInt(4) == 0 && ++particles > 0;
    }

    /** The block at a position, read from its section (air where nothing is loaded). */
    public BlockState state(BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) {
            return Blocks.AIR.defaultBlockState();
        }
        LevelChunk chunk = chunk(pos);
        return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
    }

    /**
     * Removes a block. Plain blocks are written into their section; blocks that carry more than
     * their state go through the level as usual. Returns whether it was removed.
     */
    public boolean remove(BlockPos pos, BlockState old) {
        return remove(pos, old, io.github.miguellopesdel.rangi.limbo.LimboProtection.actor());
    }

    public boolean remove(BlockPos pos, BlockState old, net.minecraft.world.entity.Entity actor) {
        if (!io.github.miguellopesdel.rangi.germination.AncestralLife.allowSeedWrite(level, pos, old, Blocks.AIR.defaultBlockState(), actor)) return false;
        LevelChunk chunk = chunk(pos);
        if (chunk == null || old.isAir()) {
            return false;
        }
        invalidate(pos);
        if (old.hasBlockEntity() || net.minecraft.world.entity.ai.village.poi.PoiTypes.forState(old).isPresent()) {
            return level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3); // its contents and records handled as usual
        }
        int index = chunk.getSectionIndex(pos.getY());
        LevelChunkSection section = chunk.getSection(index);
        long key = SectionPos.asLong(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
        if (!wasEmpty.containsKey(key)) {
            wasEmpty.put(key, section.hasOnlyAir());
        }
        section.setBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, Blocks.AIR.defaultBlockState(), false);
        changes.computeIfAbsent(key, k -> new ShortOpenHashSet()).add(SectionPos.sectionRelativePos(pos));
        return true;
    }

    /**
     * Sets a block. Plain blocks are written into their section; blocks that carry more than their
     * state (either the old or the new one) go through the level as usual. Returns whether it changed.
     */
    public boolean set(BlockPos pos, BlockState state) {
        LevelChunk chunk = chunk(pos);
        if (chunk == null || level.isOutsideBuildHeight(pos)) {
            return false;
        }
        BlockState old = chunk.getBlockState(pos);
        if (!io.github.miguellopesdel.rangi.germination.AncestralLife.allowSeedWrite(level, pos, old, state,
                io.github.miguellopesdel.rangi.limbo.LimboProtection.actor())) return false;
        if (old == state) {
            return false;
        }
        invalidate(pos);
        if (old.hasBlockEntity() || state.hasBlockEntity() || net.minecraft.world.entity.ai.village.poi.PoiTypes.forState(old).isPresent()) {
            return level.setBlock(pos, state, 3);
        }
        int index = chunk.getSectionIndex(pos.getY());
        LevelChunkSection section = chunk.getSection(index);
        long key = SectionPos.asLong(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
        if (!wasEmpty.containsKey(key)) {
            wasEmpty.put(key, section.hasOnlyAir());
        }
        section.setBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, state, false);
        changes.computeIfAbsent(key, k -> new ShortOpenHashSet()).add(SectionPos.sectionRelativePos(pos));
        return true;
    }

    /** Fixes heightmaps and light, lets liquids flow in, and sends each changed section once. */
    @Override
    public void close() {
        if (changes.isEmpty()) {
            return;
        }
        var light = level.getChunkSource().getLightEngine();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
        for (var entry : changes.long2ObjectEntrySet()) {
            SectionPos section = SectionPos.of(entry.getLongKey());
            LevelChunk chunk = level.getChunkSource().getChunkNow(section.x(), section.z());
            if (chunk == null) {
                continue;
            }
            LevelChunkSection blocks = chunk.getSection(chunk.getSectionIndexFromSectionY(section.y()));
            boolean emptyNow = blocks.hasOnlyAir();
            if (wasEmpty.get(entry.getLongKey()) != emptyNow) {
                light.updateSectionStatus(section, emptyNow);
            }
            for (short packed : entry.getValue()) {
                pos.set(section.relativeToBlockX(packed), section.relativeToBlockY(packed), section.relativeToBlockZ(packed));
                BlockState state = blocks.getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
                for (Heightmap.Types type : HEIGHTMAPS) {
                    chunk.getOrCreateHeightmapUnprimed(type).update(pos.getX() & 15, pos.getY(), pos.getZ() & 15, state);
                }
                // Direct section writes bypass the chunk update that maintains skylight entry columns.
                chunk.getSkyLightSources().update(chunk, pos.getX() & 15, pos.getY(), pos.getZ() & 15);
                light.checkBlock(pos);
                // water or lava beside the cut flows into it
                for (Direction d : Direction.values()) {
                    next.setWithOffset(pos, d);
                    // A cut at a chunk edge must not synchronously generate its neighbours.
                    LevelChunk neighbour = level.getChunkSource().getChunkNow(next.getX() >> 4, next.getZ() >> 4);
                    if (neighbour == null) continue;
                    FluidState fluid = neighbour.getFluidState(next);
                    if (!fluid.isEmpty()) {
                        level.scheduleTick(next.immutable(), fluid.getType(), fluid.getType().getTickDelay(level));
                    }
                }
            }
            chunk.setUnsaved(true);
            var packet = new ClientboundSectionBlocksUpdatePacket(section, entry.getValue(), blocks);
            for (ServerPlayer player : level.getChunkSource().chunkMap.getPlayers(chunk.getPos(), false)) {
                player.connection.send(packet);
            }
        }
        changes.clear();
        wasEmpty.clear();
        invalidated.clear();
    }
}
