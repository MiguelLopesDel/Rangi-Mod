package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.keep.Keep;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTickList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What is kept stays among what ticks, unless the game itself takes it out (see keep.Keep#foreign); where the
 * game put it is remembered, so it is put back if another mod empties the list from the inside.
 */
@Mixin(EntityTickList.class)
public abstract class KeepTickListMixin {
    @Inject(method = "add", at = @At("HEAD"))
    private void rangi$ticking(Entity entity, CallbackInfo ci) {
        Keep.ticking(this, entity, true);
    }

    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void rangi$keep(Entity entity, CallbackInfo ci) {
        if (Keep.foreign(entity, EntityTickList.class)) ci.cancel();
        else Keep.ticking(this, entity, false);
    }
}
