package io.github.miguellopesdel.rangi.beyond;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Place;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

import java.util.List;

/**
 * A world of the beyond: the game's own terrain, made of that world's blocks over its own
 * biomes ({@link BeyondRecipe}), and once the biomes have grown their features, the great
 * pieces of its kind laid over everything ({@link BeyondPieces}).
 */
public class BeyondChunkGenerator extends NoiseBasedChunkGenerator {
    public static final Codec<BeyondChunkGenerator> CODEC = RecordCodecBuilder.create(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource),
            NoiseGeneratorSettings.CODEC.fieldOf("settings").forGetter(NoiseBasedChunkGenerator::generatorSettings),
            Codec.LONG.fieldOf("atlas").forGetter(g -> g.atlas),
            Codec.INT.fieldOf("cx").forGetter(g -> g.cx),
            Codec.INT.fieldOf("cz").forGetter(g -> g.cz)
    ).apply(i, i.stable(BeyondChunkGenerator::new)));

    private final long atlas;
    private final int cx, cz;
    private final Place place;

    public BeyondChunkGenerator(BiomeSource biomes, Holder<NoiseGeneratorSettings> settings, long atlas, int cx, int cz) {
        super(biomes, settings);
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
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
        super.applyBiomeDecoration(level, chunk, structures);
        if (place != null) BeyondPieces.stamp(chunk, place);
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState random, BlockPos pos) {
        super.addDebugScreenInfo(info, random, pos);
        if (place != null) info.add("Beyond: " + place.kind().id() + (place.bizarre() ? " (twisted)" : "") + " cell " + cx + "," + cz);
    }
}
