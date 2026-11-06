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
    @Inject(method = "updateScreenAndTick", at = @At("HEAD"), cancellable = true)
    private void rangi$noJoiningScreen(Screen screen, CallbackInfo ci) {
        if (ClientHyperspace.seamless()) ci.cancel();
    }
}
