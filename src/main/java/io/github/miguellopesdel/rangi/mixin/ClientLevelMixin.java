package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.client.CosmicSky;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The Cosmic Eye lights up the night sky around it. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true)
    private void rangi$litSky(Vec3 pos, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        cir.setReturnValue(io.github.miguellopesdel.rangi.client.ClientFirmament.tintSky(CosmicSky.tintSky(cir.getReturnValue(), partialTick), partialTick));
    }
}
