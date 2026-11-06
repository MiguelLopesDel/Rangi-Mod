package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.client.ClientHyperspace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A respawn through a rift opens no "loading terrain" screen: the player just goes on. The screen
 * is refused where screens are set, not where the respawn asks for it, so other mods that change
 * that call (some remove the same screen their own way) are left untouched.
 */
@Mixin(Minecraft.class)
public abstract class SeamlessRespawnMixin {
    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void rangi$noLoadingScreen(Screen screen, CallbackInfo ci) {
        if (screen instanceof ReceivingLevelScreen && ClientHyperspace.seamless()) {
            ClientHyperspace.done();
            ci.cancel();
        }
    }
}
