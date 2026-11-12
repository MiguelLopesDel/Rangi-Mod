package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.phys.Vec3;

/**
 * The one shape of a hand of shadow, for everything that needs it: how it is drawn, what it
 * touches and breaks on the server, and what the tests measure. A hand is a palm and five
 * fingers (the thumb last), laid from a pose; each finger is a line of points with a thickness
 * at each, bent at three joints toward the palm.
 *
 * <p>Nothing here knows about drawing or the world: it is only where things are.
 */
final class HandShapeReference {
    /** Points along a finger: its base, then four along each of its three parts. */
    public static final int FINGER_POINTS = 13;
    /** The fingers' lengths (as a share of the longest) and thicknesses (as a share of the hand), index to little. */
    static final double[] LENGTHS = {0.9, 1.0, 0.94, 0.74}, THICKNESS = {0.039, 0.041, 0.039, 0.033};
    /** Share of a finger's length in each part, and how much of its bending each joint takes. */
    static final double[] PARTS = {.44, .31, .25}, BENDS = {.7, 1.15, .85};

    private HandShapeReference() {
    }

    /**
     * A hand: its wrist; the way it points (`forward`) and the way the back of it faces (`back`,
     * square to forward); which hand it is (`side`, which way round the thumb goes); how long it
     * is; how far each finger bends toward the palm (index to little, then the thumb); and how far
     * apart the fingers fan.
     */
    public record Pose(Vec3 wrist, Vec3 forward, Vec3 back, int side, double len, double[] curl, double spread) {
        /** Toward the thumb's side. */
        public Vec3 across() {
            return forward.cross(back).normalize().scale(-side);
        }

        /** The same hand moved by so much. */
        public Pose moved(Vec3 by) {
            return new Pose(wrist.add(by), forward, back, side, len, curl, spread);
        }
    }

    /** A pose with every finger bent alike (the thumb as a thumb bends with them), the way most hands are laid. */
    public static Pose pose(Vec3 wrist, Vec3 forward, Vec3 back, int side, double len, double curl, double spread) {
        return new Pose(wrist, forward, back, side, len, new double[]{curl, curl, curl, curl, thumbCurl(curl)}, spread);
    }

    /** How far the thumb bends for a hand whose fingers bend so far. */
    public static double thumbCurl(double curl) {
        return curl * 0.6 + 0.15;
    }

    /** The palm: its middle, and its half extents across (toward the thumb), through (toward the back) and along. */
    public record Palm(Vec3 centre, Vec3 across, Vec3 thick, Vec3 along) {
    }

    public static Palm palm(Pose p) {
        return new Palm(p.wrist().add(p.forward().scale(p.len() * 0.22)), p.across().scale(p.len() * 0.17),
                p.back().scale(p.len() * 0.042), p.forward().scale(p.len() * 0.23));
    }

    /** Where a finger (0 to 3, index to little; 4, the thumb) starts, which way, how long and how thick. */
    private static Vec3[] start(Pose p, int finger, double[] lengthAndThickness) {
        Vec3 f = p.forward(), across = p.across(), back = p.back();
        double len = p.len();
        if (finger == 4) {
            lengthAndThickness[0] = len * 0.5;
            lengthAndThickness[1] = len * 0.038;
            double flat = HandShape.thumbFlat(p.curl()[4]);
            Vec3 base = p.wrist().add(f.scale(len * 0.07)).add(across.scale(len * 0.1)).subtract(back.scale(len * (0.02 - 0.035 * flat)));
            Vec3 dir = f.scale(0.8).add(across.scale(0.55)).subtract(back.scale(0.12 * (1 - flat))).normalize();
            return new Vec3[]{base, dir};
        }
        double offset = (1.5 - finger) * len * 0.08; // the index finger next to the thumb
        double arch = 0.03 * (1 - Math.abs(finger - 1.3) / 1.7);
        Vec3 base = p.wrist().add(f.scale(len * (0.38 + arch))).add(across.scale(offset));
        double fanned = (1.5 - finger) * p.spread();
        Vec3 dir = f.scale(Math.cos(fanned)).add(across.scale(Math.sin(fanned))).normalize();
        lengthAndThickness[0] = len * 0.54 * LENGTHS[finger];
        lengthAndThickness[1] = len * THICKNESS[finger];
        return new Vec3[]{base, dir};
    }

    /**
     * A finger's points (x, y, z each, FINGER_POINTS of them) and its thickness at each: even most
     * of the way, then drawn to a point like a claw.
     */
    public static void finger(Pose p, int finger, double[] points, double[] radius) {
        double[] lt = new double[2];
        Vec3[] s = start(p, finger, lt);
        Vec3 dir = s[1], back = p.back();
        double length = lt[0], thick = lt[1], curl = p.curl()[finger];
        // the resting cascade: the index bent least, the little finger most (none of it in a fist)
        if (finger < 4) curl += new double[]{-.06, 0, .07, .15}[finger] * Math.max(0, 1 - curl / 1.25);
        double px = s[0].x, py = s[0].y, pz = s[0].z;
        // the thumb bends across the palm, toward the fingers
        Vec3 toward = finger == 4 ? back.scale(.55).add(p.across().scale(.85)) : back;
        double ax = dir.y * toward.z - dir.z * toward.y, ay = dir.z * toward.x - dir.x * toward.z, az = dir.x * toward.y - dir.y * toward.x;
        double al = Math.sqrt(ax * ax + ay * ay + az * az);
        if (al > .0001) {
            ax /= al;
            ay /= al;
            az /= al;
        } else {
            ax = ay = az = 0;
        }
        // the knuckle rides up toward the back of the hand
        double knuckle = finger == 4 ? 0 : thick * .42;
        points[0] = px + back.x * knuckle;
        points[1] = py + back.y * knuckle;
        points[2] = pz + back.z * knuckle;
        radius[0] = thick * (finger == 4 ? 1.5 : 1.12);
        double angle = 0;
        int k = 1;
        for (int joint = 0; joint < 3; joint++) {
            angle += curl * BENDS[joint];
            double cos = Math.cos(-angle), sin = Math.sin(-angle), dot = ax * dir.x + ay * dir.y + az * dir.z;
            double dx = dir.x * cos + (ay * dir.z - az * dir.y) * sin + ax * dot * (1 - cos);
            double dy = dir.y * cos + (az * dir.x - ax * dir.z) * sin + ay * dot * (1 - cos);
            double dz = dir.z * cos + (ax * dir.y - ay * dir.x) * sin + az * dot * (1 - cos);
            double part = length * PARTS[joint];
            for (int q = 0; q < 4; q++, k++) {
                double step = part * (joint == 2 ? new double[]{.38, .3, .2, .12}[q] : .25);
                px += dx * step;
                py += dy * step;
                pz += dz * step;
                points[k * 3] = px;
                points[k * 3 + 1] = py;
                points[k * 3 + 2] = pz;
                radius[k] = thick * (finger == 4 ? new double[]{1.5, 1.42, 1.3, 1.16, 1.04, .98, .95, .93, .93, .89, .83, .71, .32}
                        : new double[]{1, 1.12 * .96, 1.05 * .93, .91, .92, .87, .84, .82, .83, .8, .76, .66, .3})[k];
            }
        }
    }

    // ------------------------------------------------------------------ the palm's surface

    private static final double[] FLAT = palmShape(false), ROUND = palmShape(true);

    /**
     * The palm's surface as a grid (rings from one end of it to the other, points round each),
     * on a unit ball: x across, y through, z along; and the outward direction at each point. Six
     * numbers a point. Squared off a little, and narrower at the wrist (72% there).
     */
    public static double[] palmShape(boolean rounded) {
        int sides = sides(rounded), rings = rings(rounded);
        double[] data = new double[rings * sides * 6];
        for (int ring = 0; ring < rings; ring++) {
            double latitude = -Math.PI / 2 + Math.PI * ring / (rings - 1);
            double c = Math.cos(latitude), s = Math.sin(latitude), sc = rounded ? c : soft(c), ss = rounded ? s : soft(s);
            for (int k = 0; k < sides; k++) {
                double angle = k * Math.PI * 2 / sides, ca = Math.cos(angle), sa = Math.sin(angle);
                int i = (ring * sides + k) * 6;
                data[i] = sc * (rounded ? ca : soft(ca)) * (.72 + .28 * (ss + 1) / 2);
                data[i + 1] = sc * (rounded ? sa : soft(sa));
                data[i + 2] = ss;
                data[i + 3] = c * ca;
                data[i + 4] = c * sa;
                data[i + 5] = s;
            }
        }
        return data;
    }

    public static int sides(boolean rounded) {
        return rounded ? 20 : 14;
    }

    public static int rings(boolean rounded) {
        return rounded ? 11 : 9;
    }

    private static double soft(double c) {
        return Math.signum(c) * Math.pow(Math.abs(c), 0.55);
    }

    /** The points of a palm's surface where it is (x, y, z each), ring by ring. */
    public static double[] palmPoints(Palm palm, boolean rounded) {
        double[] shape = rounded ? ROUND : FLAT;
        int n = sides(rounded) * rings(rounded);
        Vec3 c = palm.centre(), x = palm.across(), y = palm.thick(), z = palm.along();
        double[] out = new double[n * 3];
        for (int i = 0; i < n; i++) {
            double px = shape[i * 6], py = shape[i * 6 + 1], pz = shape[i * 6 + 2];
            out[i * 3] = c.x + x.x * px + y.x * py + z.x * pz;
            out[i * 3 + 1] = c.y + x.y * px + y.y * py + z.y * pz;
            out[i * 3 + 2] = c.z + x.z * px + y.z * py + z.z * pz;
        }
        return out;
    }
}
