package io.github.miguellopesdel.rangi.beyond;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Place;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * The world tree and the inside of the tesseract: no land, no biome growth, nothing but what
 * {@link BeyondRealms} builds, in the dark of the void.
 */
public class BeyondRealmGenerator extends ChunkGenerator {
    public static final Codec<BeyondRealmGenerator> CODEC = RecordCodecBuilder.create(i -> i.group(
            RegistryOps.retrieveElement(Biomes.THE_VOID),
            Codec.LONG.fieldOf("atlas").forGetter(g -> g.atlas),
            Codec.INT.fieldOf("cx").forGetter(g -> g.cx),
            Codec.INT.fieldOf("cz").forGetter(g -> g.cz)
    ).apply(i, i.stable(BeyondRealmGenerator::new)));

    private final long atlas;
    private final int cx, cz;
    private final Place place;

    public BeyondRealmGenerator(Holder.Reference<Biome> biome, long atlas, int cx, int cz) {
        super(new FixedBiomeSource(biome));
        this.atlas = atlas;
        this.cx = cx;
        this.cz = cz;
        this.place = BeyondAtlas.at(atlas, cx, cz);
    }

    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender, RandomState random,
                                                        StructureManager structures, ChunkAccess chunk) {
        if (place != null) BeyondRealms.fill(chunk, place);
        return CompletableFuture.completedFuture(chunk);
    }

    /** Nothing grows here (the void's own platform least of all). */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
    }

    @Override
    public void applyCarvers(WorldGenRegion level, long seed, RandomState random, BiomeManager biomes,
                             StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) {
    }

    @Override
    public void buildSurface(WorldGenRegion level, StructureManager structures, RandomState random, ChunkAccess chunk) {
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        return level.getMinBuildHeight();
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        BlockState[] states = new BlockState[level.getHeight()];
        Arrays.fill(states, Blocks.AIR.defaultBlockState());
        return new NoiseColumn(level.getMinBuildHeight(), states);
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState random, BlockPos pos) {
        if (place != null) info.add("Beyond: " + place.kind().id() + " cell " + cx + "," + cz);
    }

    @Override
    public int getGenDepth() {
        return 448;
    }

    @Override
    public int getSeaLevel() {
        return -64;
    }

    @Override
    public int getMinY() {
        return -64;
    }
}
