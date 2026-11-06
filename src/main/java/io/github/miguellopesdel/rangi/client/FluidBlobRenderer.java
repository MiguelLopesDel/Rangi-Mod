package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.launch.LaunchedObjectEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * A carried liquid drawn as one cohesive blob that never falls apart but moves like liquid.
 * Its surface is deformed every frame on the CPU:
 * <ul>
 *   <li>standing waves keep it rippling all the time;</li>
 *   <li>a damped spring fed by the blob's real acceleration makes it slosh: it stretches back
 *       when you swing it, overshoots when you stop, then settles.</li>
 * </ul>
 * Textured with the liquid's own animated still texture and biome tint.
 */
public final class FluidBlobRenderer {
    private static final int LAT = 16;
    private static final int LON = 28;
    private static final float STIFFNESS = 55.0F;
    private static final float DAMPING = 5.5F;
    private static final float SLOSH_GAIN = 0.010F;

    /** Per-blob slosh state (the wobble is purely visual, so it lives on the client). */
    private static final Map<LaunchedObjectEntity, Slosh> SLOSH = new WeakHashMap<>();

    private static final class Slosh {
        Vec3 lastPos;
        Vec3 lastVel = Vec3.ZERO;
        Vector3f offset = new Vector3f();
        Vector3f velocity = new Vector3f();
        long lastNanos;
    }

    private FluidBlobRenderer() {
    }

    public static void render(LaunchedObjectEntity body, float partialTick, PoseStack poseStack, MultiBufferSource buffers,
                              int light) {
        Minecraft mc = Minecraft.getInstance();
        FluidState fluid = body.pieces().get(0).state().getFluidState();
        boolean lava = fluid.is(FluidTags.LAVA);
        IClientFluidTypeExtensions ext = IClientFluidTypeExtensions.of(fluid);
        BlockPos at = body.blockPosition();
        TextureAtlasSprite sprite = mc.getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                .apply(ext.getStillTexture(fluid, body.level(), at));
        int tint = ext.getTintColor(fluid, body.level(), at);
        float r = (tint >> 16 & 0xFF) / 255.0F;
        float g = (tint >> 8 & 0xFF) / 255.0F;
        float b = (tint & 0xFF) / 255.0F;
        float a = lava ? 1.0F : 0.82F;

        int n = body.pieces().size();
        float radius = 0.62F * (float) Math.cbrt(n);
        Vec3 centre = Vec3.ZERO;
        for (LaunchedObjectEntity.Piece piece : body.pieces()) {
            centre = centre.add(piece.offset().getX(), piece.offset().getY() + 0.5, piece.offset().getZ());
        }
        centre = centre.scale(1.0 / n);

        Vector3f slosh = updateSlosh(body, partialTick, radius);
        float time = (body.tickCount + partialTick) / 20.0F;

        poseStack.pushPose();
        poseStack.translate(centre.x, centre.y, centre.z);
        Matrix4f m = poseStack.last().pose();
        Matrix3f nm = poseStack.last().normal();
        RenderType type = lava ? RenderType.entityTranslucentEmissive(InventoryMenu.BLOCK_ATLAS)
                : RenderType.entityTranslucentCull(InventoryMenu.BLOCK_ATLAS);
        VertexConsumer vc = buffers.getBuffer(type);
        int packed = lava ? LightTexture.FULL_BRIGHT : light;
        for (int i = 0; i < LAT; i++) {
            for (int j = 0; j < LON; j++) {
                float[] p00 = surface(i, j, radius, time, slosh);
                float[] p10 = surface(i + 1, j, radius, time, slosh);
                float[] p11 = surface(i + 1, j + 1, radius, time, slosh);
                float[] p01 = surface(i, j + 1, radius, time, slosh);
                // each facet shows a full tile of the (animated) liquid texture
                vertex(vc, m, nm, p00, sprite.getU0(), sprite.getV0(), r, g, b, a, packed);
                vertex(vc, m, nm, p10, sprite.getU0(), sprite.getV1(), r, g, b, a, packed);
                vertex(vc, m, nm, p11, sprite.getU1(), sprite.getV1(), r, g, b, a, packed);
                vertex(vc, m, nm, p01, sprite.getU1(), sprite.getV0(), r, g, b, a, packed);
            }
        }
        poseStack.popPose();

        // the odd drop falling off (water) or spark (lava)
        if (body.level().random.nextFloat() < 0.08F * Math.min(n, 8)) {
            Vec3 w = body.getPosition(partialTick).add(centre);
            double ox = (body.level().random.nextDouble() - 0.5) * radius;
            double oz = (body.level().random.nextDouble() - 0.5) * radius;
            body.level().addParticle(lava ? ParticleTypes.LAVA : ParticleTypes.DRIPPING_WATER,
                    w.x + ox, w.y - radius * 0.8, w.z + oz, 0, 0, 0);
        }
    }

    /**
     * A point of the blob surface: sphere + standing waves, stretched along the slosh
     * offset (the liquid lags behind when the blob accelerates).
     */
    private static float[] surface(int i, int j, float radius, float time, Vector3f slosh) {
        float theta = Mth.PI * i / LAT;
        float phi = Mth.TWO_PI * (j % LON) / LON;
        float st = Mth.sin(theta);
        float x = st * Mth.cos(phi);
        float y = Mth.cos(theta);
        float z = st * Mth.sin(phi);
        float wave = 0.055F * Mth.sin(3.0F * phi + 2.1F * time) * Mth.sin(2.0F * theta)
                + 0.045F * Mth.sin(4.0F * theta - 1.7F * time + phi)
                + 0.03F * Mth.sin(5.0F * phi - 2.9F * time) * st;
        float rr = radius * (1.0F + wave);
        float px = x * rr;
        float py = y * rr;
        float pz = z * rr;
        float len = slosh.length();
        if (len > 1.0E-4F) {
            // stretch along the slosh direction, proportionally to how far the point lies that way
            float along = (px * slosh.x + py * slosh.y + pz * slosh.z) / (len * radius);
            float k = Math.max(along, -0.4F) * 0.9F;
            px += slosh.x * k;
            py += slosh.y * k;
            pz += slosh.z * k;
        }
        return new float[]{px, py, pz, x, y, z};
    }

    /** Damped spring driven by the blob's acceleration (frame time based). */
    private static Vector3f updateSlosh(LaunchedObjectEntity body, float partialTick, float radius) {
        Slosh s = SLOSH.computeIfAbsent(body, b -> new Slosh());
        Vec3 pos = body.getPosition(partialTick);
        long now = System.nanoTime();
        if (s.lastPos == null) {
            s.lastPos = pos;
            s.lastNanos = now;
            return s.offset;
        }
        float dt = Mth.clamp((now - s.lastNanos) / 1.0E9F, 0.0F, 0.05F);
        s.lastNanos = now;
        if (dt <= 0.0F) {
            return s.offset;
        }
        Vec3 vel = pos.subtract(s.lastPos).scale(1.0 / dt);
        Vec3 acc = vel.subtract(s.lastVel).scale(1.0 / dt);
        s.lastPos = pos;
        s.lastVel = vel;
        if (body.isFlying()) {
            acc = Vec3.ZERO; // constant velocity in flight: the liquid settles into its shape
        }
        // the liquid lags behind the acceleration (offset opposite to it), springs back, overshoots
        float gain = SLOSH_GAIN * radius;
        s.velocity.add((float) (-STIFFNESS * s.offset.x - DAMPING * s.velocity.x - acc.x * gain) * dt,
                (float) (-STIFFNESS * s.offset.y - DAMPING * s.velocity.y - acc.y * gain) * dt,
                (float) (-STIFFNESS * s.offset.z - DAMPING * s.velocity.z - acc.z * gain) * dt);
        s.offset.add(s.velocity.x * dt, s.velocity.y * dt, s.velocity.z * dt);
        float max = radius * 0.6F;
        if (s.offset.length() > max) {
            s.offset.normalize().mul(max);
        }
        return s.offset;
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n, float[] p, float u, float v,
                               float r, float g, float b, float a, int light) {
        vc.vertex(m, p[0], p[1], p[2]).color(r, g, b, a).uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(light).normal(n, p[3], p[4], p[5]).endVertex();
    }
}
