package io.github.miguellopesdel.rangi.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Seeing through the Cosmic Eye zoomed in, the mouse turns the view slower, for a fine aim. */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    private static final String TURN = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V";

    @ModifyArg(method = "turnPlayer", at = @At(value = "INVOKE", target = TURN), index = 0)
    private double rangi$zoomYaw(double dx) {
        return dx * io.github.miguellopesdel.rangi.client.ClientEyeSight.turnScale();
    }

    @ModifyArg(method = "turnPlayer", at = @At(value = "INVOKE", target = TURN), index = 1)
    private double rangi$zoomPitch(double dy) {
        return dy * io.github.miguellopesdel.rangi.client.ClientEyeSight.turnScale();
    }
}
