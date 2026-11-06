package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.List;

/**
 * Only a tree's owner can find its seed: a pulsing amber box drawn through every block around
 * the seed, with a thread of light rising from it, for owners within range.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class AncestralSeedMarker {
    private static final double RANGE = 160.0, THREAD = 48.0;

    private AncestralSeedMarker() {
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        List<BlockPos> seeds = AncestralClientState.ownSeeds(mc.player.getUUID());
        Vec3 cam = event.getCamera().getPosition();
        seeds.removeIf(s -> Vec3.atCenterOf(s).distanceToSqr(cam) > RANGE * RANGE);
        if (seeds.isEmpty()) {
            return;
        }
        float pulse = 0.55F + 0.45F * Mth.sin((mc.level.getGameTime() + event.getPartialTick()) * 0.15F);
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = pose.last().pose();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        // a faint filled box, then its bright edges and the thread above it
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (BlockPos s : seeds) {
            faces(b, m, s.getX() - 0.05F, s.getY() - 0.05F, s.getZ() - 0.05F, s.getX() + 1.05F, s.getY() + 1.05F, s.getZ() + 1.05F, (int) (0x50 * pulse));
        }
        BufferUploader.drawWithShader(b.end());
        b.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
        int alpha = (int) (0xFF * (0.5F + 0.5F * pulse));
        for (BlockPos s : seeds) {
            edges(b, m, s.getX() - 0.05F, s.getY() - 0.05F, s.getZ() - 0.05F, s.getX() + 1.05F, s.getY() + 1.05F, s.getZ() + 1.05F, alpha);
            float cx = s.getX() + 0.5F, cz = s.getZ() + 0.5F;
            line(b, m, cx, s.getY() + 1.05F, cz, cx, (float) (s.getY() + 1 + THREAD), cz, alpha);
        }
        BufferUploader.drawWithShader(b.end());
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        pose.popPose();
    }

    private static void v(BufferBuilder b, Matrix4f m, float x, float y, float z, int alpha) {
        b.vertex(m, x, y, z).color(0xFF, 0xB0, 0x30, alpha).endVertex();
    }

    private static void line(BufferBuilder b, Matrix4f m, float x0, float y0, float z0, float x1, float y1, float z1, int alpha) {
        v(b, m, x0, y0, z0, alpha);
        v(b, m, x1, y1, z1, alpha);
    }

    private static void edges(BufferBuilder b, Matrix4f m, float x0, float y0, float z0, float x1, float y1, float z1, int a) {
        line(b, m, x0, y0, z0, x1, y0, z0, a); line(b, m, x1, y0, z0, x1, y0, z1, a);
        line(b, m, x1, y0, z1, x0, y0, z1, a); line(b, m, x0, y0, z1, x0, y0, z0, a);
        line(b, m, x0, y1, z0, x1, y1, z0, a); line(b, m, x1, y1, z0, x1, y1, z1, a);
        line(b, m, x1, y1, z1, x0, y1, z1, a); line(b, m, x0, y1, z1, x0, y1, z0, a);
        line(b, m, x0, y0, z0, x0, y1, z0, a); line(b, m, x1, y0, z0, x1, y1, z0, a);
        line(b, m, x1, y0, z1, x1, y1, z1, a); line(b, m, x0, y0, z1, x0, y1, z1, a);
    }

    private static void faces(BufferBuilder b, Matrix4f m, float x0, float y0, float z0, float x1, float y1, float z1, int a) {
        v(b, m, x0, y0, z0, a); v(b, m, x1, y0, z0, a); v(b, m, x1, y0, z1, a); v(b, m, x0, y0, z1, a);
        v(b, m, x0, y1, z0, a); v(b, m, x0, y1, z1, a); v(b, m, x1, y1, z1, a); v(b, m, x1, y1, z0, a);
        v(b, m, x0, y0, z0, a); v(b, m, x0, y1, z0, a); v(b, m, x1, y1, z0, a); v(b, m, x1, y0, z0, a);
        v(b, m, x0, y0, z1, a); v(b, m, x1, y0, z1, a); v(b, m, x1, y1, z1, a); v(b, m, x0, y1, z1, a);
        v(b, m, x0, y0, z0, a); v(b, m, x0, y0, z1, a); v(b, m, x0, y1, z1, a); v(b, m, x0, y1, z0, a);
        v(b, m, x1, y0, z0, a); v(b, m, x1, y1, z0, a); v(b, m, x1, y1, z1, a); v(b, m, x1, y0, z1, a);
    }
}
