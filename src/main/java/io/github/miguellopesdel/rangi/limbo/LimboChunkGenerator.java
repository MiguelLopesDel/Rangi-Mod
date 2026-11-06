package io.github.miguellopesdel.rangi.limbo;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** The Limbo: no ground, only what {@link LimboArchitecture} places in the void. */
public class LimboChunkGenerator extends ChunkGenerator {
    public static final ResourceKey<Biome> BIOME = ResourceKey.create(Registries.BIOME, Rangi.id("limbo"));
    public static final Codec<LimboChunkGenerator> CODEC = RecordCodecBuilder.create(instance -> instance
            .group(RegistryOps.retrieveElement(BIOME))
            .apply(instance, instance.stable(LimboChunkGenerator::new)));

    public LimboChunkGenerator(Holder.Reference<Biome> biome) {
        super(new FixedBiomeSource(biome));
    }

    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender, RandomState random,
                                                        StructureManager structureManager, ChunkAccess chunk) {
        List<long[]> origins = LimboData.origins();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int minY = chunk.getMinBuildHeight();
        int maxY = chunk.getMaxBuildHeight();
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int x = baseX + lx;
                int z = baseZ + lz;
                LimboArchitecture.column(x, z, origins, (y, state) -> {
                    if (y >= minY && y < maxY && !state.isAir()) {
                        chunk.setBlockState(pos.set(x, y, z), state, false);
                    }
                });
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** Decoration step: stamp the ready-made structures (neighbours writable, block entities work). */
    @Override
    public void applyBiomeDecoration(net.minecraft.world.level.WorldGenLevel level, ChunkAccess chunk, StructureManager structureManager) {
        LimboStructures.stamp(level, chunk, LimboData.origins());
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        int top = LimboArchitecture.top(x, z, LimboData.origins());
        return top == Integer.MIN_VALUE ? level.getMinBuildHeight() : top + 1;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        BlockState[] states = new BlockState[level.getHeight()];
        java.util.Arrays.fill(states, Blocks.AIR.defaultBlockState());
        int minY = level.getMinBuildHeight();
        LimboArchitecture.column(x, z, LimboData.origins(), (y, state) -> {
            if (y >= minY && y < minY + states.length) {
                states[y - minY] = state;
            }
        });
        return new NoiseColumn(minY, states);
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState random, BlockPos pos) {
        info.add("Limbo");
    }

    @Override
    public void applyCarvers(WorldGenRegion level, long seed, RandomState random, BiomeManager biomes,
                             StructureManager structureManager, ChunkAccess chunk, GenerationStep.Carving step) {
    }

    @Override
    public void buildSurface(WorldGenRegion level, StructureManager structureManager, RandomState random, ChunkAccess chunk) {
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {
    }

    @Override
    public int getGenDepth() {
        return 768;
    }

    @Override
    public int getSeaLevel() {
        return -256;
    }

    @Override
    public int getMinY() {
        return -256;
    }
}
