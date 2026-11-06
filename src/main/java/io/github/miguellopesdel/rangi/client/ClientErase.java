package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.entity.EraseState;
import io.github.miguellopesdel.rangi.registry.ModParticles;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client side of the erase death: timing, the black body / cracks parameters used by the
 * renderer mixin, the green flames and the purple cross floating above the body.
 *
 * <p>Timeline (ticks): 0-10 the body turns black, 5-17 green cracks spread, 22-60 it
 * evaporates in green flames while shrinking away; the cross appears at 4 and fades by 80.
 */
public final class ClientErase {
    /** Crack textures, cumulative: main fissures, then branches, then fine cracks. */
    public static final ResourceLocation[] CRACK_STAGES = {
            Rangi.id("textures/entity/erase_cracks_1.png"),
            Rangi.id("textures/entity/erase_cracks_2.png"),
            Rangi.id("textures/entity/erase_cracks_3.png"),
    };
    private static final int BLACKEN = 10;
    private static final int EVAPORATE_START = 22;
    private static final int CROSS_END = 80;

    private static final Map<Integer, Erase> ACTIVE = new ConcurrentHashMap<>();

    private static final class Erase {
        long start;
        Vec3 pos;
        float height;
        float width;
    }

    private ClientErase() {
    }

    public static void start(int entityId) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        Erase e = new Erase();
        e.start = level.getGameTime();
        Entity entity = level.getEntity(entityId);
        e.pos = entity != null ? entity.position() : Vec3.ZERO;
        e.height = entity != null ? entity.getBbHeight() : 1.8F;
        e.width = entity != null ? entity.getBbWidth() : 0.6F;
        ACTIVE.put(entityId, e);
        EraseState.CLIENT_IDS.add(entityId);
    }

    /** Ticks since the erase started (with partial tick), or -1. */
    public static float progress(LivingEntity entity, float partialTick) {
        Erase e = ACTIVE.get(entity.getId());
        if (e == null) {
            return -1.0F;
        }
        return entity.level().getGameTime() - e.start + partialTick;
    }

    /** Body colour multiplier: 1 = normal, ~0 = black. */
    public static float bodyBrightness(float t) {
        return Mth.lerp(Mth.clamp(t / BLACKEN, 0.0F, 1.0F), 1.0F, 0.03F);
    }

    /** Which crack texture to show: the network spreads over time. */
    public static ResourceLocation cracks(float t) {
        return CRACK_STAGES[t < 9.0F ? 0 : t < 14.0F ? 1 : 2];
    }

    public static float crackAlpha(float t) {
        float in = Mth.clamp((t - 5.0F) / 12.0F, 0.0F, 1.0F);
        return in * (0.8F + 0.2F * Mth.sin(t * 0.7F));
    }

    /** Remaining size of the body while it evaporates (1 = whole). */
    public static float bodyScale(float t) {
        float s = 1.0F - Mth.clamp((t - EVAPORATE_START) / (EraseState.DURATION - EVAPORATE_START), 0.0F, 1.0F);
        return (float) Math.pow(s, 0.8);
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            ACTIVE.clear();
            EraseState.CLIENT_IDS.clear();
            return;
        }
        RandomSource random = level.getRandom();
        Iterator<Map.Entry<Integer, Erase>> it = ACTIVE.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Erase> entry = it.next();
            Erase e = entry.getValue();
            float t = level.getGameTime() - e.start;
            Entity entity = level.getEntity(entry.getKey());
            if (entity != null && !entity.isRemoved()) {
                e.pos = entity.position();
            }
            if (t > CROSS_END) {
                it.remove();
                EraseState.CLIENT_IDS.remove(entry.getKey());
                continue;
            }
            // evaporating: green flames rising out of the body
            if (t >= EVAPORATE_START - 4 && t <= EraseState.DURATION + 4) {
                float s = bodyScale(t);
                int count = 2 + (int) (e.width * e.height * 3.0F);
                AABB box = entity != null ? entity.getBoundingBox()
                        : AABB.ofSize(e.pos.add(0, e.height / 2, 0), e.width, e.height, e.width);
                // flames come out of the body surface, more of them as it burns down
                float burn = Mth.clamp((t - EVAPORATE_START + 4) / 12.0F, 0.2F, 1.0F);
                int flames = Math.max(1, (int) (count * burn));
                double top = box.minY + Math.max(0.2, box.getYsize() * Math.max(s, 0.15));
                for (int i = 0; i < flames; i++) {
                    double x = Mth.lerp(random.nextDouble(), box.minX, box.maxX);
                    double y = Mth.lerp(Math.sqrt(random.nextDouble()), box.minY, top);
                    double z = Mth.lerp(random.nextDouble(), box.minZ, box.maxZ);
                    level.addParticle(ModParticles.GREEN_FLAME.get(), x, y, z,
                            (random.nextDouble() - 0.5) * 0.03, 0.02 + random.nextDouble() * 0.04, (random.nextDouble() - 0.5) * 0.03);
                }
                for (int i = 0; i < 1 + flames / 3; i++) {
                    level.addParticle(ModParticles.GREEN_EMBER.get(), Mth.lerp(random.nextDouble(), box.minX, box.maxX),
                            Mth.lerp(random.nextDouble(), box.minY, top), Mth.lerp(random.nextDouble(), box.minZ, box.maxZ),
                            (random.nextDouble() - 0.5) * 0.06, 0.08 + random.nextDouble() * 0.1, (random.nextDouble() - 0.5) * 0.06);
                }
                if (random.nextFloat() < 0.35F) {
                    level.addParticle(ParticleTypes.LARGE_SMOKE, Mth.lerp(random.nextDouble(), box.minX, box.maxX), top,
                            Mth.lerp(random.nextDouble(), box.minZ, box.maxZ), 0.0, 0.04, 0.0);
                }
            }
            // purple sparks around the cross
            if (t >= 6 && t <= CROSS_END - 10 && random.nextFloat() < 0.5F) {
                Vec3 c = crossCenter(e, t);
                level.addParticle(ParticleTypes.REVERSE_PORTAL, c.x + (random.nextDouble() - 0.5) * 0.6, c.y,
                        c.z + (random.nextDouble() - 0.5) * 0.6, 0, 0.02, 0);
            }
        }
    }

    private static Vec3 crossCenter(Erase e, float t) {
        float size = crossSize(e);
        return e.pos.add(0.0, e.height + 0.4 + size * 0.5 + t * 0.006, 0.0);
    }

    private static float crossSize(Erase e) {
        return Mth.clamp(e.height * 0.55F, 0.7F, 3.5F);
    }

    /** Purple cross floating above each erased body, always upright and facing the camera. */
    public static void renderCrosses(PoseStack poseStack, Camera camera, float partialTick) {
        ClientLevel level = Minecraft.getInstance().level;
        if (ACTIVE.isEmpty() || level == null) {
            return;
        }
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(RenderType.lightning());
        Vec3 cam = camera.getPosition();
        Matrix4f m = poseStack.last().pose();
        for (Erase e : ACTIVE.values()) {
            float t = level.getGameTime() - e.start + partialTick;
            float in = Mth.clamp((t - 4.0F) / 8.0F, 0.0F, 1.0F);
            float out = Mth.clamp((CROSS_END - t) / 15.0F, 0.0F, 1.0F);
            float alpha = in * out * (0.85F + 0.15F * Mth.sin(t * 0.5F));
            if (alpha <= 0.0F) {
                continue;
            }
            float size = crossSize(e) * (0.85F + 0.15F * in);
            Vec3 c = crossCenter(e, t).subtract(cam);
            // horizontal "right" vector facing the camera, cross stays upright
            Vec3 toCam = new Vec3(-c.x, 0.0, -c.z);
            Vec3 right = toCam.lengthSqr() < 1.0E-6 ? new Vec3(1, 0, 0) : new Vec3(-toCam.z, 0.0, toCam.x).normalize();
            // glow, purple body, bright core
            cross(vc, m, c, right, size * 1.35F, 0.35F, 0.6F, 0.2F, 1.0F, 0.25F * alpha);
            cross(vc, m, c, right, size, 0.18F, 0.7F, 0.25F, 1.0F, 0.9F * alpha);
            cross(vc, m, c, right, size, 0.07F, 0.95F, 0.8F, 1.0F, alpha);
        }
        buffers.endBatch(RenderType.lightning());
    }

    /** Latin cross: vertical bar `size` tall, crossbar at 30% from the top. */
    private static void cross(VertexConsumer vc, Matrix4f m, Vec3 c, Vec3 right, float size, float thickness,
                              float r, float g, float b, float a) {
        float half = thickness * size / 2.0F;
        float top = size * 0.5F;
        float bottom = -size * 0.5F;
        float barY = top - size * 0.3F;
        float barHalf = size * 0.33F;
        rect(vc, m, c, right, -half, half, bottom, top, r, g, b, a);
        rect(vc, m, c, right, -barHalf, -half, barY - half, barY + half, r, g, b, a);
        rect(vc, m, c, right, half, barHalf, barY - half, barY + half, r, g, b, a);
    }

    private static void rect(VertexConsumer vc, Matrix4f m, Vec3 c, Vec3 right, float x0, float x1, float y0, float y1,
                             float r, float g, float b, float a) {
        vertex(vc, m, c.add(right.scale(x0)).add(0, y0, 0), r, g, b, a);
        vertex(vc, m, c.add(right.scale(x1)).add(0, y0, 0), r, g, b, a);
        vertex(vc, m, c.add(right.scale(x1)).add(0, y1, 0), r, g, b, a);
        vertex(vc, m, c.add(right.scale(x0)).add(0, y1, 0), r, g, b, a);
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Vec3 p, float r, float g, float b, float a) {
        vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, a).endVertex();
    }
}
