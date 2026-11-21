package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.keep.Keep;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What is kept stays in its section of the world, unless the game itself moves or takes it (see keep.Keep#foreign). */
@Mixin(EntitySection.class)
public abstract class KeepSectionMixin {
    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void rangi$keep(EntityAccess entity, CallbackInfoReturnable<Boolean> cir) {
        if (Keep.foreign(entity, EntitySection.class)) cir.setReturnValue(false);
    }
}
