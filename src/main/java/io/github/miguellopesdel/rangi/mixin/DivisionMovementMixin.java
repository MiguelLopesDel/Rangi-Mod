package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.authority.Division;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hold the body still while allowing damage cooldowns and status effects to advance. */
@Mixin(LivingEntity.class)
public abstract class DivisionMovementMixin {
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void rangi$dividedTravel(Vec3 input, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (Division.divided(self)) {
            self.setDeltaMovement(Vec3.ZERO);
            ci.cancel();
        }
    }

    @Inject(method = "jumpFromGround", at = @At("HEAD"), cancellable = true)
    private void rangi$dividedJump(CallbackInfo ci) {
        if (Division.divided((LivingEntity) (Object) this)) ci.cancel();
    }
}
