package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.keep.Keep;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A client's copy of what is kept leaves its world only as the game says (see keep.Keep#foreign). */
@Mixin(targets = "net.minecraft.world.level.entity.TransientEntitySectionManager$Callback")
public abstract class KeepTransientCallbackMixin {
    @Shadow
    @Final
    private EntityAccess entity;

    @Inject(method = "onRemove", at = @At("HEAD"), cancellable = true)
    private void rangi$keep(Entity.RemovalReason reason, CallbackInfo ci) {
        if (Keep.foreign(entity, this.getClass())) ci.cancel();
    }
}
