package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.authority.ImpossiblePath;
import io.github.miguellopesdel.rangi.client.ClientPath;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** On a wall or a ceiling, the mouse turns the view around the walker's own up, not the world's. */
@Mixin(Entity.class)
public abstract class PathTurnMixin {
    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void rangi$surfaceLook(double yaw, double pitch, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer p && ImpossiblePath.turned(p)) {
            ClientPath.look(p, yaw, pitch);
            ci.cancel();
        }
    }
}
