package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Also covers mods writing to a loaded chunk directly instead of using Level.setBlock. */
@Mixin(LevelChunk.class)
public abstract class LimboChunkMixin {
    @Shadow public abstract Level getLevel();
    @Shadow public abstract BlockState getBlockState(BlockPos pos);
    @Inject(method = "setBlockState", at = @At("HEAD"), cancellable = true)
    private void rangi$protect(BlockPos pos, BlockState state, boolean moving, CallbackInfoReturnable<BlockState> ci) {
        BlockState before = getBlockState(pos);
        if (!LimboProtection.allowWrite(getLevel(), pos, before, state)
                || !io.github.miguellopesdel.rangi.germination.AncestralLife.allowSeedWrite(getLevel(), pos, before, state, LimboProtection.actor())) ci.setReturnValue(null);
    }
}
