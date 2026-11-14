package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.heart.HeartGuard;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A player made anew (out of the End by its portal, which keeps everything) is given the old one's health: that
 * write is not a blow, and the heart must not take it as one (see HeartGuard).
 */
@Mixin(ServerPlayer.class)
public abstract class RestoreHealthMixin {
    @Inject(method = "restoreFrom", at = @At("HEAD"))
    private void rangi$restoreBegins(ServerPlayer old, boolean keepEverything, CallbackInfo ci) {
        HeartGuard.enterRestore();
    }

    @Inject(method = "restoreFrom", at = @At("RETURN"))
    private void rangi$restoreEnds(ServerPlayer old, boolean keepEverything, CallbackInfo ci) {
        HeartGuard.exitRestore();
    }
}
