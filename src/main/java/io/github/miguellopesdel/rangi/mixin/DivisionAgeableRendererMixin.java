package io.github.miguellopesdel.rangi.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.client.ClientBodyDivision;
import net.minecraft.client.model.AgeableListModel;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.QuadrupedModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Animal overlays (such as sheep wool) use their own model, outside the main renderer's setup. */
@Mixin(AgeableListModel.class)
public abstract class DivisionAgeableRendererMixin {
    @Inject(method="renderToBuffer",at=@At("HEAD"))
    private void rangi$fur(PoseStack pose,VertexConsumer buffer,int light,int overlay,float r,float g,float b,float a,CallbackInfo ci){
        if((Object)this instanceof QuadrupedModel<?>)ClientBodyDivision.pose((EntityModel<?>)(Object)this);
    }
}
