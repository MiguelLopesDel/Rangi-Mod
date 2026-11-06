package io.github.miguellopesdel.rangi.shrine;

import com.mojang.serialization.Codec;
import io.github.miguellopesdel.rangi.registry.ModShrine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;

import java.util.Optional;

/**
 * The Black Heart shrine: a ruined blackstone plaza with an altar at its heart. One in each
 * spread cell (see the structure set), centred on the chunk's middle so its place can be told
 * from the seed alone ({@link Shrines#nearest}).
 */
public final class ShrineStructure extends Structure {
    public static final Codec<ShrineStructure> CODEC = simpleCodec(ShrineStructure::new);

    public ShrineStructure(StructureSettings settings) {
        super(settings);
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        int x = context.chunkPos().getMiddleBlockX();
        int z = context.chunkPos().getMiddleBlockZ();
        int y = context.chunkGenerator().getFirstOccupiedHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG,
                context.heightAccessor(), context.randomState());
        BlockPos centre = new BlockPos(x, y, z);
        return Optional.of(new GenerationStub(centre, builder -> builder.addPiece(new ShrinePiece(centre))));
    }

    @Override
    public StructureType<?> type() {
        return ModShrine.SHRINE.get();
    }
}
