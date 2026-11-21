package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.keep.Keep;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where something kept is, and how big: only the game sets them (another mod sending it to no place at all, or
 * shrinking it to nothing, is refused; see keep.Keep#foreign). Both checks cost nothing for anything else.
 */
@Mixin(Entity.class)
public abstract class KeepEntityMixin {
    @Inject(method = "setPosRaw", at = @At("HEAD"), cancellable = true)
    private void rangi$keepPlace(double x, double y, double z, CallbackInfo ci) {
        if (Keep.kept(this) && Keep.foreign(this, Entity.class)) ci.cancel();
    }

    @Inject(method = "setBoundingBox", at = @At("HEAD"), cancellable = true)
    private void rangi$keepSize(AABB box, CallbackInfo ci) {
        if (Keep.kept(this) && Keep.foreign(this, Entity.class)) ci.cancel();
    }
}
