package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import io.github.miguellopesdel.rangi.mistress.Vigor;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Her whole life is her own, as her life is (see Vigor): never what an attribute someone lowered says. */
@Mixin(LivingEntity.class)
public abstract class MistressMaxHealthMixin {
    @Inject(method = "getMaxHealth", at = @At("HEAD"), cancellable = true)
    private void rangi$herWhole(CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof ArmsMistress) cir.setReturnValue((float) Vigor.WHOLE);
    }
}
