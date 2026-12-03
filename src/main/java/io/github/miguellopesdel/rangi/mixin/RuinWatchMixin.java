package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.mistress.mind.Ruin;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Every block a loaded chunk loses, however it was written (blasts, fire, powers that delete the ground outright), told
 * to {@link Ruin} so Amaya can notice destruction. A single static check while she is with no one.
 */
@Mixin(LevelChunk.class)
public abstract class RuinWatchMixin {
    @Shadow public abstract Level getLevel();

    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void rangi$ruin(BlockPos pos, BlockState state, boolean moving, CallbackInfoReturnable<BlockState> cir) {
        if (!Ruin.watching) return;
        BlockState before = cir.getReturnValue();
        if (before != null) Ruin.changed(getLevel(), pos, before, state);
    }
}
