package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * A hand closed round a creature's middle, the way a giant takes someone up: the palm against
 * its back, four fingers round one side of it and across its front, the thumb round the other,
 * the creature hanging upright in the fist with its head above and its legs below, kicking.
 *
 * <p>The fist closes on the creature's body as it is drawn, not on the box it collides with (a
 * body is mostly much slimmer than that, front to back above all): while the creature is drawn,
 * every edge of its model (armour and all) that crosses the height it is held at is measured, and
 * the body there is taken as the rectangle round what was measured. Until it has been measured,
 * its box stands in for it.
 *
 * <p>Across the hand, each finger bends at its three joints in turn, each joint as far as it goes
 * before the next part of the finger would touch that rectangle, so every finger lies along the
 * body without going into it.
 */
final class FistGripReference {
    /** Points per finger: its base, then four along each of its three parts. */
    static final int POINTS = 13;
    /** Share of a finger's length in each part; the most one joint bends. */
    private static final double[] PARTS = {.42, .33, .25};
    private static final double MOST = Math.toRadians(100);
    /** The fingers' lengths, as a share of the longest (the index finger is on top). */
    private static final double[] LENGTHS = {0.9, 1.0, 0.94, 0.74};
    /** Room between a finger and the body, and between the palm and the body. */
    static final double GAP = 0.012;
    /** Where it is held, as a share of its height from the feet. */
    static final double WAIST = 0.5;

    /** The body at the height it is held: its extent along the hand and into it, about the line through its feet. */
    record Section(double minU, double maxU, double minV, double maxV) {
        static Section box(double width) {
            double h = width * 0.5;
            return new Section(-h, h, -h, h);
        }
    }

    /** Along the hand (from the wrist toward the knuckles), into the body (out of the palm), up. */
    final Vec3 along, into, up;
    /** The middle of the body at the height it is held, where its feet are, and the wrist. */
    final Vec3 centre, feet, wrist;
    /** Half the body's extent along the hand and into it; the hand's measures; finger thickness. */
    final double halfU, halfV, finger, palmLength, palmHalf, spacing, thick;
    /** Each finger (four, then the thumb) as points across the hand about the body's middle: u along, v into; and its height. */
    final double[][] u = new double[5][POINTS], v = new double[5][POINTS];
    final double[] height = new double[5];

    FistGripReference(Vec3 wrist, Vec3 along, Vec3 into, Section body, double tall) {
        this.wrist = wrist;
        this.along = along;
        this.into = into;
        this.up = new Vec3(0, 1, 0);
        halfU = Math.max(0.06, (body.maxU() - body.minU()) * 0.5);
        halfV = Math.max(0.06, (body.maxV() - body.minV()) * 0.5);
        double broad = Math.max(halfU, halfV);
        thick = Math.max(0.035, Math.min(broad * 0.24, tall / 11));
        spacing = thick * 2.3;
        finger = (halfU + halfV) * 2.1 + thick * 6;
        palmLength = halfU * 2 + thick * 2;
        palmHalf = thick * 0.6;
        double palmV = -(halfV + GAP + palmHalf);
        // the wrist is at the back edge of the palm: the body's middle is along and into from it
        centre = wrist.add(along.scale(palmLength * 0.5)).add(into.scale(-palmV));
        double midU = (body.maxU() + body.minU()) * 0.5, midV = (body.maxV() + body.minV()) * 0.5;
        feet = centre.subtract(along.scale(midU)).subtract(into.scale(midV)).subtract(0, tall * WAIST, 0);
        double startV = -(halfV + thick + GAP * 2);
        // the knuckles at one edge of the palm, past the corner of the body; the thumb at the other,
        // round the other way, a little below the middle of the fist
        for (int i = 0; i < 4; i++) {
            height[i] = (1.5 - i) * spacing;
            wrap(u[i], v[i], palmLength * 0.5 + GAP, startV, finger * LENGTHS[i], 1);
        }
        height[4] = 1.1 * spacing;
        wrap(u[4], v[4], -(palmLength * 0.5 + GAP), startV, finger * 0.72, -1);
    }

    /** The grip on a creature at an arm's hand; `side` picks which way the palm faces. */
    static FistGripReference of(Vec3 root, Vec3 tip, Entity creature, int side) {
        Vec3 dir = GripShape.direction(root, tip);
        Vec3 flat = new Vec3(dir.x, 0, dir.z);
        flat = flat.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : flat.normalize();
        Vec3 into = new Vec3(0, 1, 0).cross(flat).scale(side);
        Section body = SECTIONS.get(creature);
        if (body == null) body = Section.box(creature.getBbWidth());
        return new FistGripReference(tip, flat, into, body, creature.getBbHeight());
    }

    /**
     * One finger: from its knuckle, first along the hand (`way` +1) or back along it (-1, the
     * thumb), each joint bending toward the body as far as it goes with the next part clear of it.
     * A finger that can go no further without touching ends there, against the body.
     */
    private void wrap(double[] us, double[] vs, double u0, double v0, double length, int way) {
        double pu = u0, pv = v0, heading = 0;
        us[0] = pu;
        vs[0] = pv;
        int k = 1;
        for (int joint = 0; joint < 3; joint++) {
            double part = length * PARTS[joint];
            double bend = -1;
            for (double b = 0; b <= MOST + 1.0E-9; b += 0.02) {
                if (!clear(pu, pv, heading + b, part, way)) {
                    if (b > 0) break;
                    continue; // straight on would touch: look for a way round further in
                }
                bend = b;
            }
            if (bend < 0) {
                for (; k < POINTS; k++) {
                    us[k] = pu;
                    vs[k] = pv;
                }
                return;
            }
            heading += bend;
            double du = Math.cos(heading) * way, dv = Math.sin(heading);
            for (int q = 0; q < 4; q++, k++) {
                pu += du * part / 4;
                pv += dv * part / 4;
                us[k] = pu;
                vs[k] = pv;
            }
        }
    }

    /** Whether a part of a finger, starting here and going this way, keeps its thickness off the body. */
    private boolean clear(double pu, double pv, double heading, double part, int way) {
        double du = Math.cos(heading) * way, dv = Math.sin(heading);
        int steps = Math.max(24, (int) Math.ceil(part / (thick * 0.2)));
        for (int s = 1; s <= steps; s++) {
            double t = part * s / steps;
            if (outside(pu + du * t, pv + dv * t) < thick + GAP) return false;
        }
        return true;
    }

    /** How far a point across the hand is from the body (0 inside it). */
    double outside(double pu, double pv) {
        double dx = Math.max(0, Math.abs(pu) - halfU), dy = Math.max(0, Math.abs(pv) - halfV);
        return Math.sqrt(dx * dx + dy * dy);
    }

    /** A finger's thickness at a point along it: even most of the way, then drawn to a point. */
    static double taper(double t) {
        return t < .75 ? 1 - .25 * t / .75 : .75 * (1 - (t - .75) / .25) + .04;
    }

    Vec3 point(int finger, int k) {
        return centre.add(along.scale(u[finger][k])).add(into.scale(v[finger][k])).add(up.scale(height[finger]));
    }

    /** The arm (thinned to the hand) up to the wrist, the palm, the fingers and the thumb. */
    void draw(ClientArms.Frame frame, Vec3 root, Vec3 rise, double clock, double phase, double grown, Vec3 cam,
              io.github.miguellopesdel.rangi.arms.Contact.Solid keepClear) {
        double wristRadius = (spacing * 4) * 0.3;
        double armScale = Math.max(2, 1 + (wristRadius / 0.022 - 1) / 0.9);
        double reach = Math.max(2, wrist.distanceTo(root));
        Vec3 c = wrist.subtract(along.scale(Math.min(reach * 0.3, 6)));
        // an arm that breaks nothing goes round the world, not through it
        if (keepClear != null) {
            Vec3[] clear = io.github.miguellopesdel.rangi.arms.Contact.clearArm(keepClear, root, rise, c, wrist, 0.45, 0.85);
            root = clear[0];
            rise = clear[1];
            c = clear[2];
        }
        ClientArms.arm(frame, root, rise, c, wrist, armScale, clock, phase, grown, cam);
        Vec3 palm = centre.add(into.scale(-(halfV + GAP + palmHalf)));
        frame.palms.add(new ClientArms.Palm(palm.subtract(cam), up.scale(spacing * 2.1), into.scale(palmHalf),
                along.scale(palmLength * 0.5), 1));
        for (int f = 0; f < 5; f++) {
            ClientArms.SurfacePath tube = frame.tube(POINTS, 8, true);
            double r = f == 4 ? thick * 1.1 : f == 3 ? thick * 0.85 : thick;
            for (int k = 0; k < POINTS; k++) {
                Vec3 p = point(f, k);
                tube.coordinates[k * 3] = p.x - cam.x;
                tube.coordinates[k * 3 + 1] = p.y - cam.y;
                tube.coordinates[k * 3 + 2] = p.z - cam.z;
                tube.radius[k] = r * taper(k / (double) (POINTS - 1));
                tube.alpha[k] = 1;
            }
        }
    }

    // ------------------------------------------------------------------ the creature in it

    private static final Map<Entity, Long> KICKED = new WeakHashMap<>();

    /**
     * Draws the creature hanging in the fist: its feet where they hang, turned to face out of the
     * palm, and (once a tick) its legs kicking; and measures its body at the height it is held as
     * it is drawn, for the fist to close on.
     */
    void pose(Entity entity, float partial, PoseStack pose) {
        double x = net.minecraft.util.Mth.lerp(partial, entity.xOld, entity.getX());
        double y = net.minecraft.util.Mth.lerp(partial, entity.yOld, entity.getY());
        double z = net.minecraft.util.Mth.lerp(partial, entity.zOld, entity.getZ());
        pose.translate(feet.x - x, feet.y - y, feet.z - z);
        // measured in this frame: at the feet, not yet turned (along and into lie in the world)
        MEASURING.put(entity, new Measure(new Matrix4f(pose.last().pose()).invert(), along, into,
                entity.getBbHeight() * WAIST, Math.max(0.04, entity.getBbHeight() * 0.06)));
        if (entity instanceof LivingEntity living) {
            // the renderer turns the body by its own yaw; turn it on to face out of the palm
            float own = net.minecraft.util.Mth.rotLerp(partial, living.yBodyRotO, living.yBodyRot);
            float facing = (float) Math.toDegrees(Math.atan2(-into.x, into.z));
            pose.mulPose(Axis.YP.rotationDegrees(own - facing));
            Long last = KICKED.get(entity);
            if (last == null || last != entity.tickCount) {
                KICKED.put(entity, (long) entity.tickCount);
                living.walkAnimation.update(1.0F, 0.4F);
            }
        }
    }

    // ------------------------------------------------------------------ measuring the body

    /** What was last measured of each held creature's body, eased from one drawing to the next. */
    private static final Map<Entity, Section> SECTIONS = new WeakHashMap<>();
    private static final Map<Entity, Measure> MEASURING = new IdentityHashMap<>();

    /** One drawing's measuring: back from the view into the frame at the feet, and the band measured. */
    private static final class Measure {
        final Matrix4f inverse;
        final Vec3 along, into;
        final double low, high;
        final long made = net.minecraft.Util.getMillis();
        double minU = Double.MAX_VALUE, maxU = -Double.MAX_VALUE, minV = Double.MAX_VALUE, maxV = -Double.MAX_VALUE;

        Measure(Matrix4f inverse, Vec3 along, Vec3 into, double waist, double band) {
            this.inverse = inverse;
            this.along = along;
            this.into = into;
            low = waist - band;
            high = waist + band;
        }

        void point(double x, double z) {
            double pu = x * along.x + z * along.z, pv = x * into.x + z * into.z;
            minU = Math.min(minU, pu);
            maxU = Math.max(maxU, pu);
            minV = Math.min(minV, pv);
            maxV = Math.max(maxV, pv);
        }

        /** Where an edge of the model lies in the band: its ends in it, and where it crosses its bounds. */
        void edge(Vector3f a, Vector3f b) {
            if (Math.max(a.y, b.y) < low || Math.min(a.y, b.y) > high) return;
            if (a.y >= low && a.y <= high) point(a.x, a.z);
            if (Math.abs(b.y - a.y) < 1.0E-8) return;
            for (double bound : new double[]{low, high}) {
                double t = (bound - a.y) / (b.y - a.y);
                if (t >= 0 && t <= 1) point(a.x + (b.x - a.x) * t, a.z + (b.z - a.z) * t);
            }
        }

        boolean found() {
            return minU <= maxU && minV <= maxV;
        }

        void restart() {
            minU = minV = Double.MAX_VALUE;
            maxU = maxV = -Double.MAX_VALUE;
        }
    }

    /** The drawing of a held creature, passed through the measuring (only its model's own quads). */
    static MultiBufferSource wrap(Entity entity, MultiBufferSource buffers) {
        Measure measure = MEASURING.get(entity);
        if (measure == null) return null;
        return type -> type.format() == DefaultVertexFormat.NEW_ENTITY
                ? new Measuring(buffers.getBuffer(type), measure) : buffers.getBuffer(type);
    }

    /**
     * The creature is drawn: what was measured (if it is sensible) is what the fist closes on next.
     * The frame stays for the next drawing (whichever of placing and measuring comes first then),
     * until the creature is no longer held.
     */
    static void end(Entity entity) {
        Measure m = MEASURING.get(entity);
        if (m == null) return;
        boolean found = m.found();
        double minU = m.minU, maxU = m.maxU, minV = m.minV, maxV = m.maxV;
        m.restart();
        if (net.minecraft.Util.getMillis() - m.made > 250) MEASURING.remove(entity);
        if (!found) return;
        double width = entity.getBbWidth();
        // a body measured far out of its box is something else drawn with it (a held item flung wide, say)
        double reach = Math.max(1.5, width * 1.5);
        Section seen = new Section(Math.max(-reach, minU), Math.min(reach, maxU), Math.max(-reach, minV), Math.min(reach, maxV));
        if (seen.maxU() - seen.minU() < 0.05 || seen.maxV() - seen.minV() < 0.05) return;
        Section was = SECTIONS.get(entity);
        SECTIONS.put(entity, was == null ? seen : new Section(ease(was.minU(), seen.minU()), ease(was.maxU(), seen.maxU()),
                ease(was.minV(), seen.minV()), ease(was.maxV(), seen.maxV())));
    }

    private static double ease(double from, double to) {
        return from + (to - from) * 0.35;
    }

    private static final class Measuring implements VertexConsumer {
        final VertexConsumer delegate;
        final Measure measure;
        final Vector3f[] quad = {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
        int used;

        Measuring(VertexConsumer delegate, Measure measure) {
            this.delegate = delegate;
            this.measure = measure;
        }

        void measure(double x, double y, double z) {
            measure.inverse.transformPosition(quad[used].set((float) x, (float) y, (float) z));
            if (++used == 4) {
                for (int i = 0; i < 4; i++) measure.edge(quad[i], quad[(i + 1) % 4]);
                used = 0;
            }
        }

        public VertexConsumer vertex(double x, double y, double z) { measure(x, y, z); delegate.vertex(x, y, z); return this; }
        public VertexConsumer color(int r, int g, int b, int a) { delegate.color(r, g, b, a); return this; }
        public VertexConsumer uv(float u, float v) { delegate.uv(u, v); return this; }
        public VertexConsumer overlayCoords(int u, int v) { delegate.overlayCoords(u, v); return this; }
        public VertexConsumer uv2(int u, int v) { delegate.uv2(u, v); return this; }
        public VertexConsumer normal(float x, float y, float z) { delegate.normal(x, y, z); return this; }
        public void endVertex() { delegate.endVertex(); }
        public void defaultColor(int r, int g, int b, int a) { delegate.defaultColor(r, g, b, a); }
        public void unsetDefaultColor() { delegate.unsetDefaultColor(); }
        public void vertex(float x, float y, float z, float r, float g, float b, float a, float u, float v, int overlay, int light,
                           float nx, float ny, float nz) {
            measure(x, y, z);
            delegate.vertex(x, y, z, r, g, b, a, u, v, overlay, light, nx, ny, nz);
        }
    }
}
