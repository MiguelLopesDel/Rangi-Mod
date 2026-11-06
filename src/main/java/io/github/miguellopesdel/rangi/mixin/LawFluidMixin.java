package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.ability.LawRule;
import io.github.miguellopesdel.rangi.law.Laws;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Solid water: inside such a domain every creature stands on water the way a strider stands
 * on lava. Vanilla then gives the water surface a solid collision shape (LiquidBlock) and
 * skips swimming physics; both sides know the domains, so the client predicts it the same.
 */
@Mixin(LivingEntity.class)
public abstract class LawFluidMixin {
    @Inject(method = "canStandOnFluid", at = @At("RETURN"), cancellable = true)
    private void rangi$solidWater(FluidState fluid, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!cir.getReturnValueZ() && fluid.is(FluidTags.WATER)
                && Laws.at(self.level(), self.position(), LawRule.SOLID_WATER) != null) {
            cir.setReturnValue(true);
        }
        // (Impossible Path does not use this: vanilla's fluid "floor" sits half a block under the
        // surface and only on source blocks; walkers stand on the real surface, see ClientPath.)
    }
}
