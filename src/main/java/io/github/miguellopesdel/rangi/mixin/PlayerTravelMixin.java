package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.client.ClientFlight;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The local player's time-flight replaces vanilla flying movement entirely (client only). */
@Mixin(Player.class)
public abstract class PlayerTravelMixin {
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void rangi$timeFlight(Vec3 input, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player && (io.github.miguellopesdel.rangi.client.ClientPetrify.isHelpless(player) || io.github.miguellopesdel.rangi.authority.Division.divided(player))) {
            // A statue does not move by itself; only what the server does to it moves it.
            player.setDeltaMovement(Vec3.ZERO);
            ci.cancel();
        } else if ((Object) this instanceof LocalPlayer player && ClientFlight.controls(player)) {
            ClientFlight.travel(player);
            player.calculateEntityAnimation(false);
            ci.cancel();
        } else if ((Object) this instanceof LocalPlayer player && io.github.miguellopesdel.rangi.client.ClientPath.controls(player)) {
            io.github.miguellopesdel.rangi.client.ClientPath.travel(player);
            player.calculateEntityAnimation(false);
            ci.cancel();
        }
    }
}
