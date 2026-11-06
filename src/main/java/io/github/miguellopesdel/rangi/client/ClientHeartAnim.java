package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderHandEvent;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The caster pulls a black heart out of their chest and pushes it into the target. Client
 * side only, and only the caster gets it: nobody else sees that a heart was placed.
 *
 * <p>Timeline (ticks): 0-12 the hand reaches the chest while the heart materialises there
 * and beats; 12-20 the hand pulls it out; 20-34 the heart flies into the target and sinks
 * in; 34 a burst marks where it now beats.
 */
public final class ClientHeartAnim {
    private static final ResourceLocation HEART = Rangi.id("textures/entity/black_heart.png");
    private static final ResourceLocation HEART_SURFACE = Rangi.id("textures/entity/black_heart_surface.png");
    private static final int REACH = 12;
    private static final int PULL = 20;
    private static final int FLY_END = 34;
    private static final int TOTAL = 40;
    private static final Vector3f PURPLE = new Vector3f(0.6F, 0.12F, 0.95F);

    private static int targetId = -1;
    private static long start = -1;
    private static Vec3 lastTarget = Vec3.ZERO;

    private ClientHeartAnim() {
    }

    public static void start(int entityId) {
        ClientLevel level = Minecraft.getInstance().level;
        LocalPlayer player = Minecraft.getInstance().player;
        if (level == null || player == null) {
            return;
        }
        targetId = entityId;
        start = level.getGameTime();
        Entity target = level.getEntity(entityId);
        lastTarget = target != null ? target.getBoundingBox().getCenter() : player.getEyePosition();
        level.playLocalSound(player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 1.0F, 0.8F, false);
    }

    public static boolean active() {
        return start >= 0 && Minecraft.getInstance().level != null;
    }

    private static float time(float partialTick) {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? TOTAL : level.getGameTime() - start + partialTick;
    }

    /** The heart's floating label stays hidden until the heart is actually inside. */
    public static boolean hidesLabel(int entityId) {
        return active() && entityId == targetId && time(0.0F) < FLY_END;
    }

    private static float ease(float x) {
        x = Mth.clamp(x, 0.0F, 1.0F);
        return x * x * (3.0F - 2.0F * x);
    }

    // ------------------------------------------------------------------ ticking

    public static void tick() {
        if (!active()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        float t = time(0.0F);
        Entity target = level.getEntity(targetId);
        if (target != null) {
            lastTarget = target.getBoundingBox().getCenter();
        }
        if ((int) t == 10) {
            level.playLocalSound(player.getX(), player.getY(), player.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 1.2F, 0.7F, false);
        }
        if (t >= PULL && t < FLY_END) {
            Vec3 p = heartPos(mc.gameRenderer.getMainCamera(), 0.0F);
            level.addParticle(new DustParticleOptions(PURPLE, 0.9F), p.x, p.y, p.z, 0, 0, 0);
            level.addParticle(ParticleTypes.SMOKE, p.x, p.y, p.z, 0, 0.01, 0);
        }
        if ((int) t == FLY_END) {
            for (int i = 0; i < 30; i++) {
                double a = i / 30.0 * Mth.TWO_PI;
                level.addParticle(new DustParticleOptions(PURPLE, 1.3F), lastTarget.x + Math.cos(a) * 0.5, lastTarget.y,
                        lastTarget.z + Math.sin(a) * 0.5, 0, 0, 0);
            }
            for (int i = 0; i < 12; i++) {
                level.addParticle(ParticleTypes.REVERSE_PORTAL, lastTarget.x, lastTarget.y, lastTarget.z,
                        (level.random.nextDouble() - 0.5) * 0.3, level.random.nextDouble() * 0.2, (level.random.nextDouble() - 0.5) * 0.3);
            }
            level.playLocalSound(lastTarget.x, lastTarget.y, lastTarget.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.5F, 0.5F, false);
            level.playLocalSound(lastTarget.x, lastTarget.y, lastTarget.z, SoundEvents.WARDEN_HEARTBEAT, SoundSource.PLAYERS, 1.0F, 1.0F, false);
        }
        if (t > TOTAL) {
            start = -1;
            targetId = -1;
        }
    }

    // ------------------------------------------------------------------ heart path

    private static Vec3 heartPos(Camera camera, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        float t = time(partialTick);
        Vec3 chest;
        Vec3 hand;
        if (mc.options.getCameraType().isFirstPerson()) {
            Vec3 cam = camera.getPosition();
            Vec3 look = new Vec3(camera.getLookVector());
            Vec3 up = new Vec3(camera.getUpVector());
            Vec3 right = new Vec3(camera.getLeftVector()).scale(-1.0);
            chest = cam.add(look.scale(0.45)).subtract(up.scale(0.36));
            hand = cam.add(look.scale(0.7)).add(right.scale(0.2)).subtract(up.scale(0.18));
        } else {
            Vec3 body = player.getPosition(partialTick);
            Vec3 view = player.getViewVector(partialTick);
            Vec3 f = new Vec3(view.x, 0, view.z).normalize();
            Vec3 right = new Vec3(-f.z, 0, f.x);
            chest = body.add(0, player.getBbHeight() * 0.72, 0).add(f.scale(0.3));
            hand = chest.add(f.scale(0.45)).add(right.scale(0.3)).add(0, 0.05, 0);
        }
        Entity target = mc.level.getEntity(targetId);
        Vec3 goal = target != null ? target.getPosition(partialTick).add(0, target.getBbHeight() * 0.55, 0) : lastTarget;
        if (t < REACH) {
            return chest;
        }
        if (t < PULL) {
            return chest.lerp(hand, ease((t - REACH) / (PULL - REACH)));
        }
        float u = Mth.clamp((t - PULL) / (FLY_END - PULL), 0.0F, 1.0F);
        double arc = Math.min(1.2, hand.distanceTo(goal) * 0.12);
        return hand.lerp(goal, u * u).add(0, Math.sin(u * Math.PI) * arc, 0);
    }

    /** Heart scale: grows in the chest, beats, shrinks as it sinks into the target. */
    private static float heartScale(float t) {
        float beat = 1.0F;
        if (t < REACH) {
            return ease(t / REACH) * beat;
        }
        if (t < PULL) {
            return beat;
        }
        return Mth.lerp((t - PULL) / (FLY_END - PULL), 1.0F, 0.45F) * beat;
    }

    public static void render(PoseStack poseStack, Camera camera, float partialTick) {
        if (!active()) {
            return;
        }
        float t = time(partialTick);
        if (t >= FLY_END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean firstPerson = mc.options.getCameraType().isFirstPerson();
        float size = (firstPerson && t < PULL ? 0.16F : 0.38F) * heartScale(t);
        Vec3 p = heartPos(camera, partialTick).subtract(camera.getPosition());
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        poseStack.pushPose();
        poseStack.translate(p.x, p.y, p.z);
        poseStack.mulPose(camera.rotation());
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
        // purple aura behind the heart
        quad(buffers.getBuffer(EyeRenderTypes.glow(HEART)), poseStack, size * 2.1F, 0.55F, 0.25F, 0.9F, 1.0F);
        buffers.endBatch(EyeRenderTypes.glow(HEART));
        // the 3D heart: sways to show its volume in the hand, spins while flying, beats
        poseStack.pushPose();
        float sway = t < PULL ? Mth.sin(t * 0.18F) * 30.0F : (t - PULL) * 28.0F;
        poseStack.mulPose(Axis.YP.rotationDegrees(sway));
        poseStack.mulPose(Axis.XP.rotationDegrees(-8.0F));
        float[] beat = HeartModel.beat(t);
        poseStack.scale(size * beat[0], size * beat[1], size * beat[2]);
        RenderType type = RenderType.entityCutoutNoCull(HEART_SURFACE);
        HeartModel.render(poseStack, buffers.getBuffer(type), LightTexture.FULL_BRIGHT, 1.0F, 1.0F, 1.0F, 1.0F);
        buffers.endBatch(type);
        poseStack.popPose();
        poseStack.popPose();
    }

    private static void quad(VertexConsumer vc, PoseStack poseStack, float size, float r, float g, float b, float a) {
        Matrix4f m = poseStack.last().pose();
        Matrix3f n = poseStack.last().normal();
        float h = size / 2.0F;
        vertex(vc, m, n, -h, -h, 0, 1, r, g, b, a);
        vertex(vc, m, n, h, -h, 1, 1, r, g, b, a);
        vertex(vc, m, n, h, h, 1, 0, r, g, b, a);
        vertex(vc, m, n, -h, h, 0, 0, r, g, b, a);
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, float u, float v,
                               float r, float g, float b, float a) {
        vc.vertex(m, x, y, 0.0F).color(r, g, b, a).uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT).normal(n, 0.0F, 1.0F, 0.0F).endVertex();
    }

    // ------------------------------------------------------------------ arm

    /** 0..1: how far the hand is pressed to the chest / pushed forward. */
    private static float[] armWeights(float t) {
        float reach = ease(t / REACH);
        float pull = ease((t - REACH) / (PULL - REACH));
        float release = ease((t - PULL) / 6.0F);
        return new float[]{reach * (1.0F - pull), pull * (1.0F - release)};
    }

    /** First person: the main hand reaches for the chest, then pulls forward. */
    public static void renderFirstPersonHand(RenderHandEvent event) {
        if (!active() || event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        float t = time(event.getPartialTick());
        if (t > PULL + 6) {
            return;
        }
        event.setCanceled(true);
        Minecraft mc = Minecraft.getInstance();
        AbstractClientPlayer player = mc.player;
        float[] w = armWeights(t);
        HumanoidArm side = player.getMainArm();
        float f = side == HumanoidArm.RIGHT ? 1.0F : -1.0F;
        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.translate(-0.45F * f * w[0] - 0.12F * f * w[1], -0.12F * w[0] + 0.06F * w[1], 0.25F * w[0] - 0.3F * w[1]);
        poseStack.mulPose(Axis.YP.rotationDegrees(f * 35.0F * w[0]));
        // same base pose as vanilla's empty-hand arm (ItemInHandRenderer#renderPlayerArm)
        poseStack.translate(f * 0.64000005F, -0.6F, -0.71999997F);
        poseStack.mulPose(Axis.YP.rotationDegrees(f * 45.0F));
        poseStack.translate(f * -1.0F, 3.6F, 3.5F);
        poseStack.mulPose(Axis.ZP.rotationDegrees(f * 120.0F));
        poseStack.mulPose(Axis.XP.rotationDegrees(200.0F));
        poseStack.mulPose(Axis.YP.rotationDegrees(f * -135.0F));
        poseStack.translate(f * 5.6F, 0.0F, 0.0F);
        PlayerRenderer renderer = (PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(player);
        if (side == HumanoidArm.RIGHT) {
            renderer.renderRightHand(poseStack, event.getMultiBufferSource(), event.getPackedLight(), player);
        } else {
            renderer.renderLeftHand(poseStack, event.getMultiBufferSource(), event.getPackedLight(), player);
        }
        poseStack.popPose();
    }

    /** Third person: the local player's own model does the same gesture. */
    public static void poseArm(HumanoidModel<?> model, Entity entity) {
        Minecraft mc = Minecraft.getInstance();
        if (!active() || entity != mc.player) {
            return;
        }
        float t = time(mc.getFrameTime());
        if (t > PULL + 6) {
            return;
        }
        float[] w = armWeights(t);
        boolean right = mc.player.getMainArm() == HumanoidArm.RIGHT;
        ModelPart arm = right ? model.rightArm : model.leftArm;
        float side = right ? 1.0F : -1.0F;
        // hand on the chest, then reaching forward
        arm.xRot = Mth.lerp(w[0], arm.xRot, -0.9F);
        arm.yRot = Mth.lerp(w[0], arm.yRot, -0.75F * side);
        arm.xRot = Mth.lerp(w[1], arm.xRot, -1.55F);
        arm.yRot = Mth.lerp(w[1], arm.yRot, -0.1F * side);
    }
}
