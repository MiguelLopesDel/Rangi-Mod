package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.launch.FlightIntent;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Distinguishes vanilla flight toggles from flight stripped by external tick handlers. */
@Mixin(LocalPlayer.class)
public abstract class FlightIntentMixin {
    @Inject(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;onUpdateAbilities()V"))
    private void rangi$vanillaFlightIntent(CallbackInfo ci) {
        // Only vanilla call sites count: external ability updates must remain protected.
        ((FlightIntent) this).rangi$acceptFlightIntent();
    }
}
