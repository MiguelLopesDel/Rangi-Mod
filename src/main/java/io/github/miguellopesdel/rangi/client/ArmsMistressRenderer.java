package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The Mistress of the Arms: her figure is built by {@link MistressFigure}; her arms of shadow, drawn with every other
 * arm by {@link ClientMistress}, come out of the tears behind her shoulders ({@link #rift}).
 */
public final class ArmsMistressRenderer extends EntityRenderer<ArmsMistress> {
    public ArmsMistressRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = .45F;
    }

    @Override
    public ResourceLocation getTextureLocation(ArmsMistress mistress) {
        return ResourceLocation.fromNamespaceAndPath("minecraft", "textures/misc/white.png");
    }

    @Override
    public boolean shouldRender(ArmsMistress mistress, Frustum frustum, double x, double y, double z) {
        return mistress.shouldRender(x, y, z) && frustum.isVisible(mistress.getBoundingBox().inflate(1.5));
    }

    @Override
    public void render(ArmsMistress mistress, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        float head = Mth.rotLerp(partial, mistress.yHeadRotO, mistress.yHeadRot);
        float body = Mth.rotLerp(partial, mistress.yBodyRotO, mistress.yBodyRot);
        pose.pushPose();
        VoxelFigure.light(new Matrix4f(pose.last().pose()).invert(), light);
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        MistressFigure.draw(pose, buffers, new MistressFigure.State(mistress.tickCount + partial, mistress.fury(partial),
                Mth.clamp(Mth.wrapDegrees(body - head), -50, 50), mistress.getXRot(), mistress.walkAnimation.position(partial),
                mistress.walkAnimation.speed(partial), mistress.sit(partial),
                ClientMistress.strike(mistress.getId(), mistress.level().getGameTime() + partial)));
        pose.popPose();
        super.render(mistress, yaw, partial, pose, buffers, light);
    }

    /** Where a tear hangs behind her, in blocks from her feet, before her turn (side -1 or 1). */
    static Vec3 rift(int side, float time) {
        return MistressFigure.rift(side);
    }
}
