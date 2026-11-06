package io.github.miguellopesdel.rangi.shrine;

import io.github.miguellopesdel.rangi.registry.ModShrine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Holds nothing: it only lets the client draw the beating heart above the altar. */
public final class BlackHeartBlockEntity extends BlockEntity {
    public BlackHeartBlockEntity(BlockPos pos, BlockState state) {
        super(ModShrine.BLACK_HEART_ENTITY.get(), pos, state);
    }
}
