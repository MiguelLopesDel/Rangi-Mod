package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.shrine.BlackHeartBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.util.Mth;

/** The Black Heart over the shrine's altar: floating, slowly turning, beating. */
public final class BlackHeartRenderer implements BlockEntityRenderer<BlackHeartBlockEntity> {
    public BlackHeartRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(BlackHeartBlockEntity heart, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var level = heart.getLevel();
        if (level == null) {
            return;
        }
        float t = level.getGameTime() + partial;
        pose.pushPose();
        pose.translate(0.5, 0.55 + Mth.sin(t * 0.05F) * 0.08, 0.5);
        ClientBlackHearts.drawHeart(pose, buffers, Minecraft.getInstance().gameRenderer.getMainCamera(), t, 0.55F, t * 0.8F);
        pose.popPose();
    }

    @Override
    public boolean shouldRenderOffScreen(BlackHeartBlockEntity heart) {
        return true;
    }
}
