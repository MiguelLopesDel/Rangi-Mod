package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.beyond.BeyondWorlds;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Every world shares the save's seed, so two worlds of the beyond shaped alike would have the
 * very same hills. Each of them answers with its own seed instead: its terrain, its caves and
 * where its structures stand all come out its own.
 */
@Mixin(ServerLevel.class)
public abstract class BeyondSeedMixin {
    @Inject(method = "getSeed", at = @At("HEAD"), cancellable = true)
    private void rangi$beyondSeed(CallbackInfoReturnable<Long> cir) {
        Long seed = BeyondWorlds.seedOf(((ServerLevel) (Object) this).dimension());
        if (seed != null) cir.setReturnValue(seed);
    }
}
