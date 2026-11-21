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

/** An entity's own way out of the world's sections: only the game takes it for what is kept (see keep.Keep#foreign). */
@Mixin(targets = "net.minecraft.world.level.entity.PersistentEntitySectionManager$Callback")
public abstract class KeepInLevelCallbackMixin {
    @Shadow
    @Final
    private EntityAccess entity;

    @Inject(method = "onRemove", at = @At("HEAD"), cancellable = true)
    private void rangi$keep(Entity.RemovalReason reason, CallbackInfo ci) {
        if (Keep.foreign(entity, this.getClass())) ci.cancel();
    }
}
