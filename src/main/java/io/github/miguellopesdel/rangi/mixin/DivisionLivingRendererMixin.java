package io.github.miguellopesdel.rangi.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.client.ClientBodyDivision;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Apply separation after animation setup, so held equipment and armour inherit the same joint pose. */
@Mixin(LivingEntityRenderer.class)
public abstract class DivisionLivingRendererMixin {
    private static final String RENDER="render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
    @Inject(method=RENDER,at=@At("HEAD"))
    private void rangi$begin(LivingEntity entity,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light,CallbackInfo ci){ClientBodyDivision.begin(entity,partial);}
    @Inject(method=RENDER,at=@At(value="INVOKE",target="Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V",shift=At.Shift.AFTER))
    private void rangi$pose(LivingEntity entity,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light,CallbackInfo ci){ClientBodyDivision.pose(((LivingEntityRenderer<?,?>)(Object)this).getModel());}
    @Inject(method=RENDER,at=@At("RETURN"))
    private void rangi$end(LivingEntity entity,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light,CallbackInfo ci){ClientBodyDivision.end();}
}
