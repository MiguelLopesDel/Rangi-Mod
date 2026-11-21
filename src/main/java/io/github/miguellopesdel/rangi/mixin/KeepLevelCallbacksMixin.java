package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.keep.Keep;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The world's own notices that an entity is destroyed, stops ticking or stops being tracked: only the game
 * gives them for what is kept (see keep.Keep#foreign).
 */
@Mixin(targets = "net.minecraft.server.level.ServerLevel$EntityCallbacks")
public abstract class KeepLevelCallbacksMixin {
    @Inject(method = {"onDestroyed(Lnet/minecraft/world/entity/Entity;)V", "onTickingEnd(Lnet/minecraft/world/entity/Entity;)V",
            "onTrackingEnd(Lnet/minecraft/world/entity/Entity;)V"}, at = @At("HEAD"), cancellable = true)
    private void rangi$keep(Entity entity, CallbackInfo ci) {
        if (Keep.foreign(entity, this.getClass())) ci.cancel();
    }
}
