package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.launch.LaunchedObjectEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Carried blocks as a rigid body (trembling as momentum builds up), or a liquid blob. */
public class LaunchedObjectRenderer extends EntityRenderer<LaunchedObjectEntity> {
    public LaunchedObjectRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0F;
    }

    @Override
    public void render(LaunchedObjectEntity entity, float yaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int light) {
        if (entity.isFluid()) {
            FluidBlobRenderer.render(entity, partialTick, poseStack, buffers, light);
            super.render(entity, yaw, partialTick, poseStack, buffers, light);
            return;
        }
        poseStack.pushPose();
        if (!entity.isFlying()) {
            // out of time: a slow drift, plus a tremor that grows with the stored momentum
            float t = entity.tickCount + partialTick;
            float charge = entity.tension();
            float shake = 0.015F + 0.07F * charge * charge;
            poseStack.translate(Mth.sin(t * 2.7F) * shake, Mth.sin(t * 0.12F) * 0.05F + Mth.sin(t * 3.1F) * shake,
                    Mth.cos(t * 2.3F) * shake);
        }
        var blocks = Minecraft.getInstance().getBlockRenderer();
        for (LaunchedObjectEntity.Piece piece : entity.pieces()) {
            poseStack.pushPose();
            poseStack.translate(piece.offset().getX() - 0.5, piece.offset().getY(), piece.offset().getZ() - 0.5);
            blocks.renderSingleBlock(piece.state(), poseStack, buffers, light, OverlayTexture.NO_OVERLAY);
            poseStack.popPose();
        }
        poseStack.popPose();
        super.render(entity, yaw, partialTick, poseStack, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(LaunchedObjectEntity entity) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
