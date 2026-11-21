package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.keep.Keep;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntityLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What is kept stays in the world's index, unless the game itself takes it out (see keep.Keep#foreign); where the
 * game put it is remembered, so it is put back if another mod empties the index from the inside.
 */
@Mixin(EntityLookup.class)
public abstract class KeepLookupMixin {
    @Inject(method = "add", at = @At("HEAD"))
    private void rangi$indexed(EntityAccess entity, CallbackInfo ci) {
        Keep.indexed(this, entity, true);
    }

    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void rangi$keep(EntityAccess entity, CallbackInfo ci) {
        if (Keep.foreign(entity, EntityLookup.class)) ci.cancel();
        else Keep.indexed(this, entity, false);
    }
}
