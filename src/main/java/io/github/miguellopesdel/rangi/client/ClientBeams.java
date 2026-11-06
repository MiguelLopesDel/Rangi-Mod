package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.entity.CosmicEyeEntity;
import io.github.miguellopesdel.rangi.network.BeamPacket;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Energy beams fired by the Cosmic Eye: a bolt that leaves the pupil, races to the target
 * leaving a glowing trail (white core, purple band, green halo, crackling arcs), flashes on
 * impact and fades. The head homes onto the target while it is in flight.
 */
public final class ClientBeams {
    private static final int FADE_TICKS = 8;
    /** Must match CosmicEyeRenderer's sky projection distance. */
    private static final double SKY_DISTANCE = 48.0;
    private static final float TRAIL = 0.55F;
    private static final List<Beam> BEAMS = new ArrayList<>();
    /** Camera position for this frame: vertices are emitted relative to it for float precision. */
    private static Vec3 origin = Vec3.ZERO;

    private ClientBeams() {
    }

    private static final class Beam {
        final BeamPacket packet;
        final long seed;
        int age;

        Beam(BeamPacket packet) {
            this.packet = packet;
            this.seed = RandomSource.create().nextLong();
        }
    }

    public static void add(BeamPacket packet) {
        BEAMS.add(new Beam(packet));
    }

    public static void tick() {
        if (Minecraft.getInstance().level == null) {
            BEAMS.clear();
            return;
        }
        BEAMS.removeIf(b -> ++b.age > b.packet.travelTicks() + FADE_TICKS);
    }

    public static void render(PoseStack poseStack, Camera camera, float partialTick) {
        Level level = Minecraft.getInstance().level;
        if (BEAMS.isEmpty() || level == null) {
            return;
        }
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(RenderType.lightning());
        Vec3 cam = camera.getPosition();
        origin = cam;
        Matrix4f m = poseStack.last().pose();
        Vector3f left = camera.getLeftVector();
        Vector3f up = camera.getUpVector();

        for (Beam beam : BEAMS) {
            BeamPacket p = beam.packet;
            Vec3 eyePos = level.getEntity(p.eyeId()) instanceof CosmicEyeEntity eye ? eye.renderAnchor(partialTick) : p.from();
            // The eye is drawn as a sky object a fixed distance from the camera: start the beam there
            Vec3 toEye = eyePos.subtract(cam);
            Vec3 from = toEye.lengthSqr() > SKY_DISTANCE * SKY_DISTANCE ? cam.add(toEye.normalize().scale(SKY_DISTANCE)) : eyePos;
            Entity target = level.getEntity(p.targetId());
            Vec3 to = target != null
                    ? target.getPosition(partialTick).add(0.0, target.getBbHeight() / 2.0, 0.0)
                    : p.to();

            float t = (beam.age + partialTick) / p.travelTicks();
            float head = Math.min(t, 1.0F);
            float fade = t <= 1.0F ? 0.0F : Mth.clamp((beam.age + partialTick - p.travelTicks()) / FADE_TICKS, 0.0F, 1.0F);
            float tail = t <= 1.0F ? Math.max(0.0F, head - TRAIL) : Mth.lerp(fade, 1.0F - TRAIL, 1.0F);
            float alpha = 1.0F - fade;
            Vec3 a = from.lerp(to, tail);
            Vec3 b = from.lerp(to, head);

            // trail layers: wide green halo, purple band, white core
            ribbon(vc, m, cam, a, b, 3.2F, 0.25F, 1.0F, 0.15F, 0.0F, 0.30F * alpha);
            ribbon(vc, m, cam, a, b, 1.5F, 0.70F, 0.35F, 1.0F, 0.0F, 0.55F * alpha);
            ribbon(vc, m, cam, a, b, 0.5F, 0.85F, 1.0F, 0.95F, 0.0F, 1.0F * alpha);
            // crackling arcs around the trail
            RandomSource random = RandomSource.create(beam.seed + beam.age * 31L);
            for (int arc = 0; arc < 3; arc++) {
                boolean purple = arc == 1;
                arc(vc, m, cam, a, b, random, purple ? 0.75F : 0.3F, purple ? 0.4F : 1.0F, purple ? 1.0F : 0.4F, 0.8F * alpha);
            }
            // flare at the head; bigger flash on impact
            float flare = t <= 1.0F ? 3.0F : 9.0F * (1.0F - fade);
            star(vc, m, b, left, up, flare, 0.8F, 1.0F, 0.9F, alpha);
            star(vc, m, b, left, up, flare * 1.8F, 0.6F, 0.3F, 1.0F, 0.35F * alpha);
        }
        buffers.endBatch(RenderType.lightning());
    }

    /** Camera-facing strip from a to b, transparent at the tail and solid at the head. */
    private static void ribbon(VertexConsumer vc, Matrix4f m, Vec3 cam, Vec3 a, Vec3 b, float width,
                               float r, float g, float bl, float alphaTail, float alphaHead) {
        Vec3 dir = b.subtract(a);
        if (dir.lengthSqr() < 1.0E-6) {
            return;
        }
        Vec3 side = dir.cross(cam.subtract(a.add(b).scale(0.5))).normalize().scale(width / 2.0);
        if (!Double.isFinite(side.x)) {
            return;
        }
        vertex(vc, m, a.subtract(side), r, g, bl, alphaTail);
        vertex(vc, m, a.add(side), r, g, bl, alphaTail);
        vertex(vc, m, b.add(side), r, g, bl, alphaHead);
        vertex(vc, m, b.subtract(side), r, g, bl, alphaHead);
    }

    /** Jagged lightning around the segment a-b. */
    private static void arc(VertexConsumer vc, Matrix4f m, Vec3 cam, Vec3 a, Vec3 b, RandomSource random,
                            float r, float g, float bl, float alpha) {
        int segments = 10;
        Vec3 prev = a;
        double jitter = Math.min(2.5, a.distanceTo(b) * 0.03);
        for (int i = 1; i <= segments; i++) {
            float s = (float) i / segments;
            Vec3 next = a.lerp(b, s);
            if (i < segments) {
                next = next.add((random.nextDouble() - 0.5) * jitter * 2, (random.nextDouble() - 0.5) * jitter * 2,
                        (random.nextDouble() - 0.5) * jitter * 2);
            }
            ribbon(vc, m, cam, prev, next, 0.22F, r, g, bl, alpha * (s - 1.0F / segments), alpha * s);
            prev = next;
        }
    }

    /** Four-point star facing the camera. */
    private static void star(VertexConsumer vc, Matrix4f m, Vec3 c, Vector3f left, Vector3f up, float size,
                             float r, float g, float b, float alpha) {
        if (size <= 0.0F || alpha <= 0.0F) {
            return;
        }
        Vec3 l = new Vec3(left.x(), left.y(), left.z());
        Vec3 u = new Vec3(up.x(), up.y(), up.z());
        float thin = size * 0.12F;
        // horizontal spike
        vertex(vc, m, c.add(l.scale(size)), r, g, b, 0.0F);
        vertex(vc, m, c.add(u.scale(thin)), r, g, b, alpha);
        vertex(vc, m, c.subtract(l.scale(size)), r, g, b, 0.0F);
        vertex(vc, m, c.subtract(u.scale(thin)), r, g, b, alpha);
        // vertical spike
        vertex(vc, m, c.add(u.scale(size)), r, g, b, 0.0F);
        vertex(vc, m, c.subtract(l.scale(thin)), r, g, b, alpha);
        vertex(vc, m, c.subtract(u.scale(size)), r, g, b, 0.0F);
        vertex(vc, m, c.add(l.scale(thin)), r, g, b, alpha);
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Vec3 p, float r, float g, float b, float a) {
        vc.vertex(m, (float) (p.x - origin.x), (float) (p.y - origin.y), (float) (p.z - origin.z)).color(r, g, b, a).endVertex();
    }
}
