package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.keep.Keep;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What a kept entity shows the world (its pose, its life, its flags) is written only by the game or this mod:
 * another mod setting it dying, or its life to nothing, is refused (see keep.Keep#foreign). A check of the
 * entity's kind costs nothing for anything else.
 */
@Mixin(SynchedEntityData.class)
public abstract class KeepEntityDataMixin {
    @Shadow
    @Final
    private Entity entity;

    @Inject(method = "set(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;Z)V", at = @At("HEAD"), cancellable = true)
    private <T> void rangi$keep(EntityDataAccessor<T> key, T value, boolean force, CallbackInfo ci) {
        if (Keep.kept(entity) && Keep.foreign(entity, SynchedEntityData.class)) ci.cancel();
    }
}
