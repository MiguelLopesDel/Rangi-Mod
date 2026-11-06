package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.network.LimboRiftPacket;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Tears into the Limbo, as everyone near sees them: an almond-shaped opening in the air with the
 * starry void showing through (the end-portal sky), its rim flickering purple. It tears open,
 * stays, and seals itself again.
 */
public final class ClientLimboRifts {
    private static final int OPEN_TICKS = 6, SEGMENTS = 20;

    private static final class Rift {
        final Vec3 centre, side;
        final float width, height;
        final int life;
        float age;

        Rift(LimboRiftPacket p) {
            this.centre = p.centre();
            double yaw = Math.toRadians(p.yaw());
            Vec3 normal = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
            this.side = normal.cross(new Vec3(0, 1, 0)).normalize();
            this.width = p.width();
            this.height = p.height();
            this.life = p.ticks();
        }
    }

    private static final List<Rift> RIFTS = new ArrayList<>();
    private static ClientLevel world;

    private ClientLimboRifts() {
    }

    public static void accept(LimboRiftPacket p) {
        sync();
        RIFTS.add(new Rift(p));
    }

    private static void sync() {
        ClientLevel level = Minecraft.getInstance().level;
        if (world != level) {
            world = level;
            RIFTS.clear();
        }
    }

    public static void tick() {
        sync();
        RIFTS.removeIf(r -> ++r.age > r.life);
    }

    /** 0..1: how far open (tearing open at first, sealing at the end). */
    private static float openness(Rift r, float partial) {
        float t = r.age + partial;
        float k = Math.min(Mth.clamp(t / OPEN_TICKS, 0, 1), Mth.clamp((r.life - t) / OPEN_TICKS, 0, 1));
        return k * k * (3 - 2 * k);
    }

    /** A point on the opening's edge: v from -1 (bottom) to 1 (top), on the given side. */
    private static Vec3 edge(Rift r, double v, int sideSign, float open) {
        double half = r.width / 2 * Math.sqrt(Math.max(0, 1 - v * v)) * open;
        return r.centre.add(r.side.scale(sideSign * half)).add(0, v * r.height / 2, 0);
    }

    public static void render(PoseStack pose, Camera camera, float partial) {
        if (RIFTS.isEmpty()) {
            return;
        }
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        Matrix4f m = pose.last().pose();
        Vec3 cam = camera.getPosition();
        VertexConsumer voidVc = buffers.getBuffer(RenderType.endPortal());
        for (Rift r : RIFTS) {
            float open = openness(r, partial);
            if (open <= 0.01F) {
                continue;
            }
            // the void, seen through the opening (both faces)
            for (int i = 0; i < SEGMENTS; i++) {
                double v0 = -1 + 2.0 * i / SEGMENTS, v1 = -1 + 2.0 * (i + 1) / SEGMENTS;
                Vec3 a = edge(r, v0, -1, open), b = edge(r, v0, 1, open), c = edge(r, v1, 1, open), d = edge(r, v1, -1, open);
                quad(voidVc, m, cam, a, b, c, d);
                quad(voidVc, m, cam, d, c, b, a);
            }
        }
        buffers.endBatch(RenderType.endPortal());
        VertexConsumer rim = buffers.getBuffer(RenderType.lightning());
        for (Rift r : RIFTS) {
            float open = openness(r, partial);
            if (open <= 0.01F) {
                continue;
            }
            float flicker = 0.75F + 0.25F * Mth.sin((r.age + partial) * 0.9F);
            int alpha = (int) (170 * open * flicker);
            for (int sideSign = -1; sideSign <= 1; sideSign += 2) {
                for (int i = 0; i < SEGMENTS; i++) {
                    double v0 = -1 + 2.0 * i / SEGMENTS, v1 = -1 + 2.0 * (i + 1) / SEGMENTS;
                    Vec3 a = edge(r, v0, sideSign, open), b = edge(r, v1, sideSign, open);
                    Vec3 out = r.side.scale(sideSign * 0.12);
                    glow(rim, m, cam, a, b, b.add(out), a.add(out), alpha);
                }
            }
        }
        buffers.endBatch(RenderType.lightning());
    }

    private static void quad(VertexConsumer vc, Matrix4f m, Vec3 cam, Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
        for (Vec3 p : new Vec3[]{a, b, c, d}) {
            Vec3 q = p.subtract(cam);
            vc.vertex(m, (float) q.x, (float) q.y, (float) q.z).endVertex();
        }
    }

    /** A purple band, bright on the opening's edge and fading outward; seen from both sides. */
    private static void glow(VertexConsumer vc, Matrix4f m, Vec3 cam, Vec3 a, Vec3 b, Vec3 bOut, Vec3 aOut, int alpha) {
        Vec3[][] faces = {{a, b, bOut, aOut}, {aOut, bOut, b, a}};
        for (Vec3[] f : faces) {
            for (int i = 0; i < 4; i++) {
                Vec3 q = f[i].subtract(cam);
                boolean inner = f[i] == a || f[i] == b;
                vc.vertex(m, (float) q.x, (float) q.y, (float) q.z).color(170, 70, 255, inner ? alpha : 0).endVertex();
            }
        }
    }
}
