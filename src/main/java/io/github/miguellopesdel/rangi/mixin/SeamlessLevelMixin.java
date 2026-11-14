package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.client.ClientHyperspace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Swapping worlds normally flashes a "joining world" screen for a frame and silences every sound;
 * a crossing through a rift does neither.
 */
@Mixin(Minecraft.class)
public abstract class SeamlessLevelMixin {
    /**
     * Inside the swap of one world for another: only there is the joining screen skipped (leaving the game goes
     * through the same screen change, and skipping that would leave sounds on and the game never let go).
     */
    private static boolean rangi$swapping;

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void rangi$swapBegins(net.minecraft.client.multiplayer.ClientLevel level, CallbackInfo ci) {
        rangi$swapping = true;
    }

    @Inject(method = "setLevel", at = @At("RETURN"))
    private void rangi$swapEnds(net.minecraft.client.multiplayer.ClientLevel level, CallbackInfo ci) {
        rangi$swapping = false;
    }

    @Inject(method = "updateScreenAndTick", at = @At("HEAD"), cancellable = true)
    private void rangi$noJoiningScreen(Screen screen, CallbackInfo ci) {
        if (rangi$swapping && ClientHyperspace.seamless()) ci.cancel();
    }
}
