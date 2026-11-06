package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * A hand closed round a creature's middle, the way a giant takes someone up: the palm against
 * one side of it, four fingers round it one way and the thumb round it the other, the creature
 * hanging upright in the fist with its head above and its legs below, kicking.
 *
 * <p>The hand is sized to the creature (its fingers long enough to go round it). Across the
 * hand, the creature's middle is a square as wide as it is; each finger bends at its three
 * joints in turn, each joint as far as it goes before the next part of the finger would touch
 * that square, so every finger lies along the body without going into it.
 */
final class WaistGrip {
    /** Points per finger: its base, then four along each of its three parts. */
    static final int POINTS = 13;
    /** Share of a finger's length in each part; the most one joint bends. */
    private static final double[] PARTS = {.42, .33, .25};
    private static final double MOST = Math.toRadians(100);
    /** The fingers' lengths, as a share of the longest (the index finger is on top). */
    private static final double[] LENGTHS = {0.9, 1.0, 0.94, 0.74};
    /** Room between a finger and the body, and between the palm and the body. */
    static final double GAP = 0.015;

    /** Along the hand (from the wrist toward the knuckles), into the body (out of the palm), up. */
    final Vec3 along, into, up;
    /** The middle of the creature at the height it is held, where its feet are, and the wrist. */
    final Vec3 centre, feet, wrist;
    /** Half the creature's width; the hand's length, palm half-thickness and knuckle spacing; finger thickness. */
    final double half, finger, palmLength, palmHalf, spacing, thick;
    /** Each finger (four, then the thumb) as points across the hand: u along, v into; and its height. */
    final double[][] u = new double[5][POINTS], v = new double[5][POINTS];
    final double[] height = new double[5];

    private WaistGrip(Vec3 wrist, Vec3 along, Vec3 into, double width, double tall) {
        this.wrist = wrist;
        this.along = along;
        this.into = into;
        this.up = new Vec3(0, 1, 0);
        half = Math.max(0.12, width * 0.5);
        thick = Math.max(0.035, Math.min(half * 0.28, tall / 11));
        spacing = thick * 2.3;
        finger = half * 4.2 + thick * 6;
        palmLength = half * 2 + thick * 2;
        palmHalf = thick * 0.6;
        double palmV = -(half + GAP + palmHalf);
        // the wrist is at the back edge of the palm: the creature's middle is along and into from it
        centre = wrist.add(along.scale(palmLength * 0.5)).add(into.scale(-palmV));
        feet = centre.subtract(0, tall * 0.5, 0);
        double startV = -(half + thick + GAP * 2);
        for (int i = 0; i < 4; i++) {
            height[i] = (1.5 - i) * spacing;
            wrap(u[i], v[i], palmLength * 0.5 + GAP, startV, finger * LENGTHS[i], 1);
        }
        // the knuckles at one edge of the palm, past the corner of the body; the thumb at the other,
        // round the other way, a little below the middle of the fist
        height[4] = -0.4 * spacing;
        wrap(u[4], v[4], -(palmLength * 0.5 + GAP), startV, finger * 0.72, -1);
    }

    /** The grip for a creature this wide and tall, at an arm's hand; `side` picks which way the palm faces. */
    static WaistGrip of(Vec3 root, Vec3 tip, double width, double tall, int side) {
        Vec3 dir = GripShape.direction(root, tip);
        Vec3 flat = new Vec3(dir.x, 0, dir.z);
        flat = flat.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : flat.normalize();
        Vec3 into = new Vec3(0, 1, 0).cross(flat).scale(side);
        return new WaistGrip(tip, flat, into, width, tall);
    }

    /**
     * One finger: from its knuckle, first along the hand (`way` +1) or back along it (-1, the
     * thumb), each joint bending toward the body as far as it goes with the next part clear of it.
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
                // no way on for this part without touching: the finger ends here, against the body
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

    /** How far a point across the hand is from the body's square (0 inside it). */
    double outside(double pu, double pv) {
        double dx = Math.max(0, Math.abs(pu) - half), dy = Math.max(0, Math.abs(pv) - half);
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
    void draw(ClientArms.Frame frame, Vec3 root, Vec3 rise, double clock, double phase, double grown, Vec3 cam) {
        double wristRadius = (spacing * 4) * 0.3;
        double armScale = Math.max(2, 1 + (wristRadius / 0.022 - 1) / 0.9);
        double reach = Math.max(2, wrist.distanceTo(root));
        ClientArms.arm(frame, root, rise, wrist.subtract(along.scale(Math.min(reach * 0.3, 6))), wrist, armScale, clock, phase, grown, cam);
        Vec3 palm = centre.add(into.scale(-(half + GAP + palmHalf)));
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

    private static final Map<Entity, Long> KICKED = new WeakHashMap<>();

    /**
     * Draws the creature hanging in the fist: its feet where they hang, turned to face out of the
     * palm, and (once a tick) its legs kicking.
     */
    void pose(Entity entity, float partial, PoseStack pose) {
        double x = net.minecraft.util.Mth.lerp(partial, entity.xOld, entity.getX());
        double y = net.minecraft.util.Mth.lerp(partial, entity.yOld, entity.getY());
        double z = net.minecraft.util.Mth.lerp(partial, entity.zOld, entity.getZ());
        pose.translate(feet.x - x, feet.y - y, feet.z - z);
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
}
