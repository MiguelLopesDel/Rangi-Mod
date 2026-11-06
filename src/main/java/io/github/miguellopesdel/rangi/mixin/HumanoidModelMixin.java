package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.client.ClientHeartAnim;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Third-person poses: time-flight (any player) and the heart gesture (local player only). */
@Mixin(HumanoidModel.class)
public abstract class HumanoidModelMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void rangi$heartGesture(LivingEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks,
                                   float netHeadYaw, float headPitch, CallbackInfo ci) {
        // Flight first: a heart gesture made mid-flight still raises its arm.
        io.github.miguellopesdel.rangi.client.FlightPose.poseLimbs((HumanoidModel<?>) (Object) this, entity, ageInTicks, headPitch);
        io.github.miguellopesdel.rangi.client.ClientPocket.poseArm((HumanoidModel<?>) (Object) this, entity, ageInTicks);
        ClientHeartAnim.poseArm((HumanoidModel<?>) (Object) this, entity);
    }
}
