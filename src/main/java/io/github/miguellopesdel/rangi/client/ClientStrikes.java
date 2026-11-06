package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.network.LaunchStrikePacket;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * The out-of-time strike (Launch attack mode), as everyone near sees it:
 * <ol>
 *   <li>frozen: motes of matter hang perfectly still around the fist, taken out of time (a grey,
 *       stopped halo around them);</li>
 *   <li>loosed: they shoot in dead-straight lines into the target, trailing afterimages;</li>
 *   <li>through: nothing can alter them, so they pass right through and out the far side, and
 *       the target shudders in a ripple of distorted time.</li>
 * </ol>
 */
public final class ClientStrikes {
    private static final int FREEZE = 5, FLY = 4, LIFE = 14, MOTES = 24;

    private static final class Strike {
        final Vec3 fist;
        final int target;
        final Vec3[] offsets = new Vec3[MOTES];
        Vec3 last;
        float age;
        /** 0..1: how much energy the cloud carried (log scale), sizes the ripple. */
        final float power;

        Strike(Vec3 fist, int target, Vec3 aim, long seed, float energy) {
            this.fist = fist;
            this.target = target;
            this.last = aim;
            this.power = Mth.clamp((float) Math.log10(1 + Math.max(0, energy)) / 5F, 0, 1);
            RandomSource r = RandomSource.create(seed);
            for (int i = 0; i < MOTES; i++) {
                Vec3 o = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian());
                offsets[i] = o.normalize().scale(0.15 + r.nextDouble() * 0.35);
            }
        }
    }

    private static final List<Strike> STRIKES = new ArrayList<>();

    /** A blade of air frozen out of time, flying down its line (as the server flies it). */
    private static final class Air {
        final Vec3 origin, dir, right, normal;
        final float width, thickness, power;
        float age;

        Air(io.github.miguellopesdel.rangi.network.LaunchAirPacket p) {
            this.origin = p.origin();
            this.dir = p.dir();
            this.right = p.right();
            this.normal = p.dir().cross(p.right()).normalize();
            this.width = p.width();
            this.thickness = p.thickness();
            this.power = Mth.clamp((float) Math.log10(1 + Math.max(0, p.energy())) / 6F, 0, 1);
        }

        Vec3 head(double travelled) {
            return origin.add(dir.scale(travelled));
        }
    }

    /** Blades are drawn only this close; their afterimages closer still. */
    private static final double AIR_SEEN = 256, AIR_TRAIL_SEEN = 96, AIR_FORGET = 512;

    private static final List<Air> AIRS = new ArrayList<>();
    /** Ticks the blade fades when its ten minutes are up. */
    private static final int AIR_FADE = 4;
    /** Frozen-air mode: ticks the local player's air has been building up, and ticks V is held. */
    private static int airCharge, gather;
    /** Ticks the local player's particles have been frozen and charging (mirrors the server's count). */
    private static int charge;

    private ClientStrikes() {
    }

    public static void accept(LaunchStrikePacket p) {
        var level = Minecraft.getInstance().level;
        if (level == null || !(level.getEntity(p.attackerId()) instanceof Player attacker)) {
            return;
        }
        Entity target = level.getEntity(p.targetId());
        Vec3 aim = target != null ? target.getBoundingBox().getCenter() : attacker.getEyePosition().add(attacker.getLookAngle().scale(3));
        // the fist: right hand, a little in front of the body
        float yaw = (float) Math.toRadians(attacker.yBodyRot);
        Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        Vec3 fist = attacker.getEyePosition().add(attacker.getLookAngle().scale(0.7)).add(right.scale(0.35)).add(0, -0.35, 0);
        STRIKES.add(new Strike(fist, p.targetId(), aim, attacker.getId() * 31L + level.getGameTime(), p.energy()));
        if (Minecraft.getInstance().player == attacker) {
            charge = 0; // the cloud was spent
        }
    }

    public static void acceptAir(io.github.miguellopesdel.rangi.network.LaunchAirPacket p) {
        AIRS.add(new Air(p));
        var player = Minecraft.getInstance().player;
        if (player != null && p.origin().distanceToSqr(player.getEyePosition()) < 4.0) {
            airCharge = 0; // it was ours: all of it was released
            gather = 0;
        }
    }

    /** Ticks the local player's frozen air has been building up, for the HUD. */
    public static int airCharge() {
        return airCharge;
    }

    /** Ticks the local player has been holding V to pull in more, for the HUD. */
    public static int gather() {
        return gather;
    }

    public static void tick() {
        STRIKES.removeIf(s -> ++s.age > LIFE);
        var viewer = Minecraft.getInstance().player;
        double speed = io.github.miguellopesdel.rangi.launch.AirCuts.SPEED;
        AIRS.removeIf(a -> {
            if (++a.age > io.github.miguellopesdel.rangi.launch.AirCuts.LIFETIME + AIR_FADE) {
                return true;
            }
            if (viewer == null) {
                return false;
            }
            // gone far off and still flying away: it will never be seen again
            Vec3 away = a.head(Math.min(a.age, io.github.miguellopesdel.rangi.launch.AirCuts.LIFETIME) * speed).subtract(viewer.position());
            return away.lengthSqr() > AIR_FORGET * AIR_FORGET && away.dot(a.dir) > 0;
        });
        var mode = ClientAbilityState.launchMode();
        boolean launch = ClientAbilityState.hasPower() && ClientAbilityState.selected() == io.github.miguellopesdel.rangi.ability.RangiAbility.LAUNCH;
        boolean attack = launch && mode == io.github.miguellopesdel.rangi.ability.LaunchMode.ATTACK;
        boolean air = launch && mode == io.github.miguellopesdel.rangi.ability.LaunchMode.FROZEN_AIR;
        airCharge = air ? airCharge + 1 : 0;
        gather = air && Minecraft.getInstance().screen == null && RangiKeys.USE_ABILITY.isDown() ? gather + 1 : 0;
        charge = attack ? charge + 1 : 0;
    }

    /** Ticks the frozen cloud has been charging, for the HUD. */
    public static int charge() {
        return charge;
    }

    public static void render(PoseStack pose, Camera camera, float partial) {
        if (STRIKES.isEmpty() && AIRS.isEmpty()) {
            return;
        }
        var mc = Minecraft.getInstance();
        var buffers = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(RenderType.lightning());
        Matrix4f m = pose.last().pose();
        Vec3 cam = camera.getPosition();
        Vector3f l = camera.getLeftVector(), u = camera.getUpVector();
        Vec3 left = new Vec3(l.x(), l.y(), l.z()), up = new Vec3(u.x(), u.y(), u.z());
        for (Strike s : STRIKES) {
            Entity target = mc.level == null ? null : mc.level.getEntity(s.target);
            if (target != null) {
                s.last = target.getBoundingBox().getCenter();
            }
            float t = s.age + partial;
            Vec3 path = s.last.subtract(s.fist);
            Vec3 dir = path.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : path.normalize();
            Vec3 exit = s.last.add(dir.scale(2.5)); // they come out the far side

            if (t < FREEZE + 1) {
                // the stopped halo: a grey ring, perfectly still
                float k = Mth.clamp(t / 2F, 0, 1) * (1 - Mth.clamp((t - FREEZE) / 1F, 0, 1));
                ring(vc, m, s.fist.subtract(cam), left, up, 0.55F * (1 + s.power), 0.02F, 190, 200, 215, (int) (140 * k));
            }
            for (int i = 0; i < MOTES; i++) {
                Vec3 start = s.fist.add(s.offsets[i]);
                Vec3 end = exit.add(s.offsets[i].scale(0.6));
                Vec3 head;
                float alpha, size;
                if (t < FREEZE) {
                    head = start;
                    alpha = Mth.clamp(t / 2F, 0, 1);
                    size = 0.035F + 0.02F * Mth.clamp(t / FREEZE, 0, 1);
                } else {
                    float f = Mth.clamp((t - FREEZE) / FLY, 0, 1);
                    head = start.lerp(end, f);
                    alpha = 1 - Mth.clamp((t - FREEZE - FLY) / (LIFE - FREEZE - FLY), 0, 1);
                    size = 0.045F;
                    // afterimage: a straight trail back along the line it came by
                    Vec3 tail = start.lerp(end, Math.max(0, f - 0.35F));
                    streak(vc, m, cam, tail, head, 0.018F, (int) (alpha * 170));
                }
                mote(vc, m, head.subtract(cam), left, up, size, (int) (alpha * 255));
            }
            // the ripple of distorted time where they pass through
            float hit = t - FREEZE - FLY * 0.6F;
            if (hit > 0) {
                float k = Mth.clamp(hit / 6F, 0, 1);
                float big = 1 + 3 * s.power; // the more energy released, the wider the ripple
                ring(vc, m, s.last.subtract(cam), left, up, (0.3F + 1.9F * k) * big, (0.06F * (1 - k) + 0.01F) * big, 170, 230, 255, (int) (200 * (1 - k)));
                ring(vc, m, s.last.subtract(cam), left, up, (0.2F + 1.1F * k) * big, (0.04F * (1 - k) + 0.01F) * big, 255, 255, 255, (int) (160 * (1 - k)));
                if (s.power > 0.4F) {
                    ring(vc, m, s.last.subtract(cam), left, up, (0.5F + 3.5F * k) * big, 0.03F * (1 - k) * big + 0.01F, 120, 190, 255, (int) (120 * (1 - k)));
                }
            }
        }
        for (Air a : AIRS) {
            renderAir(vc, m, cam, left, up, a, a.age + partial);
        }
        buffers.endBatch(RenderType.lightning());
    }

    /**
     * Frozen air: a crescent blade, perfectly flat and still in shape (nothing alters it), flying
     * dead straight with afterimages behind; after ten minutes it falls back into time.
     */
    private static void renderAir(VertexConsumer vc, Matrix4f m, Vec3 cam, Vec3 left, Vec3 up, Air a, float t) {
        double speed = io.github.miguellopesdel.rangi.launch.AirCuts.SPEED;
        int life = io.github.miguellopesdel.rangi.launch.AirCuts.LIFETIME;
        double travelled = Math.min(life, t) * speed;
        double far = a.head(travelled).distanceTo(cam);
        if (far > AIR_SEEN + a.width) {
            return; // out of sight
        }
        float fade = 1 - Mth.clamp((t - life) / AIR_FADE, 0, 1);
        float appear = Mth.clamp(t / 1.5F, 0, 1);
        // air is nearly invisible: a faint edge and a shimmer, fainter still the bigger the mass
        // (drawn additively, a big bright surface would read as a beam of light, not air)
        float spread = 1.0F / (1.0F + a.width / 12.0F);
        int alpha = (int) (110 * fade * appear * spread + 25 * fade * appear);
        volume(vc, m, cam, a, travelled, alpha);
        if (far < AIR_TRAIL_SEEN + a.width) {
            for (int k = 1; k <= 3; k++) {
                double back = travelled - k * speed * 0.5;
                if (back > 0.5) {
                    band(vc, m, cam, a, back, 0.0, (int) (alpha * 0.4 * Math.pow(0.45, k)), 0.3 + a.thickness * 0.1);
                }
            }
        }
    }

    /** Segments across the edge: enough for a smooth crescent, more for a wide one. */
    private static int segments(Air a) {
        return Mth.clamp((int) (a.width * 2), 16, 48);
    }

    /** A point on the blade: u across the edge (-1..1), v across its flat (-1..1 of the half thickness there). */
    private static Vec3 bladePoint(Air a, double travelled, double u, double v) {
        double half = io.github.miguellopesdel.rangi.launch.AirCuts.halfThickness(u, a.thickness);
        double curve = io.github.miguellopesdel.rangi.launch.AirCuts.CURVE;
        return a.origin.add(a.dir.scale(travelled - curve * a.width * u * u)).add(a.right.scale(u * a.width / 2)).add(a.normal.scale(v * half));
    }

    /**
     * The blade as the volume of air it is, with the very measures the server cuts with: its
     * front face as tall as its thickness (thinning to the tips), its flat sides trailing back,
     * and the bright edge along its middle. A thin slash looks thin, a huge mass of air looks huge.
     */
    private static void volume(VertexConsumer vc, Matrix4f m, Vec3 cam, Air a, double travelled, int alpha) {
        if (alpha <= 0) {
            return;
        }
        int n = segments(a);
        int face = (int) (alpha * 0.35), side = (int) (alpha * 0.15);
        for (int i = 0; i < n; i++) {
            double u0 = -1 + 2.0 * i / n, u1 = -1 + 2.0 * (i + 1) / n;
            // the front face: the mass of air itself, a faint haze fading out toward its rims
            for (int sv = -1; sv <= 1; sv += 2) {
                quad(vc, m, cam, bladePoint(a, travelled, u0, 0), bladePoint(a, travelled, u1, 0),
                        bladePoint(a, travelled, u1, sv), bladePoint(a, travelled, u0, sv), face, 0);
            }
        }
        // its rims (where the slit's walls will be), and the flat sides trailing back from them
        double trail = 0.4 + a.thickness * 0.6;
        band(vc, m, cam, a, travelled, 1.0, side, trail);
        band(vc, m, cam, a, travelled, -1.0, side, trail);
        // and the edge itself, along the middle: the one line that catches the eye
        band(vc, m, cam, a, travelled, 0.0, alpha, 0.15 + a.thickness * 0.05);
    }

    /** A crescent band at height v across the flat, from the edge back {@code trail} blocks, fading. */
    private static void band(VertexConsumer vc, Matrix4f m, Vec3 cam, Air a, double travelled, double v, int alpha, double trail) {
        if (alpha <= 0) {
            return;
        }
        int n = segments(a);
        for (int i = 0; i < n; i++) {
            double u0 = -1 + 2.0 * i / n, u1 = -1 + 2.0 * (i + 1) / n;
            Vec3 f0 = bladePoint(a, travelled, u0, v), f1 = bladePoint(a, travelled, u1, v);
            Vec3 b0 = f0.subtract(a.dir.scale(trail * (1 - 0.6 * u0 * u0) + 0.02));
            Vec3 b1 = f1.subtract(a.dir.scale(trail * (1 - 0.6 * u1 * u1) + 0.02));
            quad(vc, m, cam, f0, f1, b1, b0, alpha, 0);
        }
    }

    /** A quad seen from both sides: the first two corners at {@code alphaA}, the other two at {@code alphaB}. */
    private static void quad(VertexConsumer vc, Matrix4f m, Vec3 cam, Vec3 a0, Vec3 a1, Vec3 b1, Vec3 b0, int alphaA, int alphaB) {
        Vec3 p0 = a0.subtract(cam), p1 = a1.subtract(cam), q1 = b1.subtract(cam), q0 = b0.subtract(cam);
        // pale, cold air: not white light
        put(vc, m, p0, 196, 214, 226, alphaA);
        put(vc, m, p1, 196, 214, 226, alphaA);
        put(vc, m, q1, 150, 175, 195, alphaB);
        put(vc, m, q0, 150, 175, 195, alphaB);
        put(vc, m, q0, 150, 175, 195, alphaB);
        put(vc, m, q1, 150, 175, 195, alphaB);
        put(vc, m, p1, 196, 214, 226, alphaA);
        put(vc, m, p0, 196, 214, 226, alphaA);
    }

    /** A tiny diamond of light facing the camera. */
    private static void mote(VertexConsumer vc, Matrix4f m, Vec3 c, Vec3 left, Vec3 up, float size, int alpha) {
        if (alpha <= 0) {
            return;
        }
        Vec3 a = c.add(up.scale(size)), b = c.add(left.scale(size)), d = c.subtract(up.scale(size)), e = c.subtract(left.scale(size));
        put(vc, m, a, 235, 250, 255, alpha);
        put(vc, m, b, 160, 220, 255, alpha);
        put(vc, m, d, 235, 250, 255, alpha);
        put(vc, m, e, 160, 220, 255, alpha);
    }

    /** A thin camera-facing trail from tail (faded) to head (bright). */
    private static void streak(VertexConsumer vc, Matrix4f m, Vec3 cam, Vec3 tail, Vec3 head, float width, int alpha) {
        Vec3 axis = head.subtract(tail);
        if (axis.lengthSqr() < 1e-6 || alpha <= 0) {
            return;
        }
        Vec3 mid = tail.add(head).scale(0.5).subtract(cam);
        Vec3 side = axis.cross(mid);
        if (side.lengthSqr() < 1e-9) {
            return;
        }
        side = side.normalize().scale(width);
        Vec3 t = tail.subtract(cam), h = head.subtract(cam);
        put(vc, m, t.add(side), 120, 200, 255, 0);
        put(vc, m, t.subtract(side), 120, 200, 255, 0);
        put(vc, m, h.subtract(side), 220, 245, 255, alpha);
        put(vc, m, h.add(side), 220, 245, 255, alpha);
    }

    /** A camera-facing ring (a band between radius - width and radius + width). */
    private static void ring(VertexConsumer vc, Matrix4f m, Vec3 c, Vec3 left, Vec3 up, float radius, float width,
                             int r, int g, int b, int alpha) {
        if (alpha <= 0) {
            return;
        }
        int n = 32;
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            Vec3 d0 = left.scale(Math.cos(a0)).add(up.scale(Math.sin(a0))), d1 = left.scale(Math.cos(a1)).add(up.scale(Math.sin(a1)));
            put(vc, m, c.add(d0.scale(radius - width)), r, g, b, alpha);
            put(vc, m, c.add(d1.scale(radius - width)), r, g, b, alpha);
            put(vc, m, c.add(d1.scale(radius + width)), r, g, b, 0);
            put(vc, m, c.add(d0.scale(radius + width)), r, g, b, 0);
        }
    }

    private static void put(VertexConsumer vc, Matrix4f m, Vec3 p, int r, int g, int b, int a) {
        vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, a).endVertex();
    }
}
