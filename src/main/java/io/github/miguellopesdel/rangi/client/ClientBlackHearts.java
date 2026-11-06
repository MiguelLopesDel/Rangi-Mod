package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.HashSet;
import java.util.Set;

/**
 * The black hearts: beating in the chest of black-hearted creatures, and floating over the
 * shrine's altar ({@link #drawHeart}, shared with the block entity renderer).
 */
public final class ClientBlackHearts {
    private static final ResourceLocation HEART = Rangi.id("textures/entity/black_heart.png");
    private static final ResourceLocation HEART_SURFACE = Rangi.id("textures/entity/black_heart_surface.png");
    private static final Set<Integer> MARKED = new HashSet<>();
    private static Object world;

    private ClientBlackHearts() {
    }

    public static void mark(int entityId) {
        sync();
        MARKED.add(entityId);
    }

    private static void sync() {
        var level = Minecraft.getInstance().level;
        if (world != level) {
            world = level;
            MARKED.clear();
        }
    }

    public static void render(PoseStack pose, Camera camera, float partial) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        sync();
        if (MARKED.isEmpty()) {
            return;
        }
        Vec3 cam = camera.getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        MARKED.removeIf(id -> {
            Entity e = mc.level.getEntity(id);
            if (!(e instanceof LivingEntity living) || !living.isAlive()) {
                return e == null || e.isRemoved();
            }
            // just in front of the chest, so it shows through the ribs
            float yaw = Mth.rotLerp(partial, living.yBodyRotO, living.yBodyRot) * Mth.DEG_TO_RAD;
            Vec3 forward = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw));
            Vec3 at = e.getPosition(partial).add(0, e.getBbHeight() * (e.getBbHeight() < 1.2F ? 0.55 : 0.68), 0)
                    .add(forward.scale(e.getBbWidth() * 0.5 + 0.04)).subtract(cam);
            pose.pushPose();
            pose.translate(at.x, at.y, at.z);
            drawHeart(pose, buffers, camera, e.tickCount + partial, 0.2F, -yaw * Mth.RAD_TO_DEG);
            pose.popPose();
            return false;
        });
        buffers.endBatch();
    }

    /** A beating 3D black heart with its purple aura, centred on the pose; yaw turns the heart. */
    public static void drawHeart(PoseStack pose, MultiBufferSource buffers, Camera camera, float time, float size, float yaw) {
        // aura: a camera-facing glow
        pose.pushPose();
        pose.mulPose(camera.rotation());
        pose.mulPose(Axis.YP.rotationDegrees(180.0F));
        float pulse = 0.85F + 0.15F * Mth.sin(time * 0.3F);
        glow(buffers.getBuffer(EyeRenderTypes.glow(HEART)), pose, size * 2.2F * pulse, 0.55F * pulse, 0.25F * pulse, 0.9F * pulse);
        pose.popPose();
        // the heart itself
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        float[] beat = HeartModel.beat(time);
        pose.scale(size * beat[0], size * beat[1], size * beat[2]);
        RenderType type = RenderType.entityCutoutNoCull(HEART_SURFACE);
        HeartModel.render(pose, buffers.getBuffer(type), LightTexture.FULL_BRIGHT, 1.0F, 1.0F, 1.0F, 1.0F);
        pose.popPose();
    }

    private static void glow(VertexConsumer vc, PoseStack pose, float size, float r, float g, float b) {
        Matrix4f m = pose.last().pose();
        Matrix3f n = pose.last().normal();
        float h = size / 2.0F;
        vertex(vc, m, n, -h, -h, 0, 1, r, g, b);
        vertex(vc, m, n, h, -h, 1, 1, r, g, b);
        vertex(vc, m, n, h, h, 1, 0, r, g, b);
        vertex(vc, m, n, -h, h, 0, 0, r, g, b);
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, float u, float v, float r, float g, float b) {
        vc.vertex(m, x, y, 0.0F).color(r, g, b, 1.0F).uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT).normal(n, 0.0F, 1.0F, 0.0F).endVertex();
    }
}
