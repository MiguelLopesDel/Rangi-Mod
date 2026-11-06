package io.github.miguellopesdel.rangi.client;

import net.minecraft.world.phys.Vec3;

/**
 * A hand holding a creature: palm up under it (tipped up a little, cupped), as big as the arm's
 * other hands or, for a creature too big for that, big enough; the creature standing on the
 * middle of the palm; and the fingers closed over it as far as they go without going into it.
 */
record LegionHold(Vec3 forward, Vec3 back, double len, double curl, Vec3 feet) {
    /** The hand's palm, as {@code ClientArms.hand} lays it: half as thick as this share of the hand's length. */
    static final double PALM = 0.03;
    /** Where along the hand, from the wrist, a held creature stands. */
    static final double STAND = 0.2;

    static LegionHold of(Vec3 root, Vec3 tip, double scale, double width, double height) {
        Vec3 dir = GripShape.direction(root, tip);
        Vec3 flat = new Vec3(dir.x, 0, dir.z);
        flat = flat.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : flat.normalize();
        Vec3 forward = flat.scale(Math.cos(0.2)).add(0, Math.sin(0.2), 0).normalize();
        Vec3 up = new Vec3(0, 1, 0).subtract(forward.scale(forward.y)).normalize();
        // long enough that what it holds stands wholly behind the knuckles, and the fingers reach over it
        double len = Math.max(0.3 * scale, Math.max(height * 2.2, width * 3.6));
        double floor = len * PALM + 0.02;
        Vec3 feet = tip.add(forward.scale(len * STAND)).add(up.scale(floor));
        return new LegionHold(forward, up.scale(-1), len, closing(len, width, height), feet);
    }

    /** The fingers as {@code ClientArms.hand} lays them: their lengths, and how far along the hand each starts. */
    private static final double[] FINGERS = {0.9, 1.0, 0.94, 0.74};

    /** How far fingers may close over a creature of this size standing on the palm (and a little less, for their stirring). */
    static double closing(double len, double width, double height) {
        double best = 0.1;
        for (double c = 0.1; c <= 1.6 + 1.0E-9; c += 0.02) {
            if (!clear(len, width, height, c + 0.09)) break;
            best = c;
        }
        return best;
    }

    /**
     * Whether every finger, bent so far, stays out of the creature: in the plane along the hand
     * and out of the palm, the creature is a box from where it stands up to its height, and the
     * finger (bent at three joints as {@code ClientArms} bends it) must keep its thickness off it.
     */
    static boolean clear(double len, double width, double height, double curl) {
        double floor = len * PALM + 0.02, middle = len * STAND;
        for (int i = 0; i < 4; i++) {
            double thick = len * 0.028;
            double lo = middle - width * 0.5 - thick, hi = middle + width * 0.5 + thick;
            double bottom = floor - thick, top = floor + height + thick;
            double arch = 0.03 * (1 - Math.abs(i - 1.3) / 1.7);
            double f = len * (0.38 + arch), n = 0, length = len * 0.56 * FINGERS[i], angle = 0;
            for (int joint = 0; joint < 3; joint++) {
                double part = joint == 0 ? .42 : joint == 1 ? .33 : .25;
                angle += curl * (joint == 0 ? .7 : joint == 1 ? 1.15 : .85);
                double step = length * part / 8;
                for (int q = 0; q < 8; q++) {
                    f += Math.cos(angle) * step;
                    n += Math.sin(angle) * step;
                    if (f > lo && f < hi && n > bottom && n < top) return false;
                }
            }
        }
        return true;
    }
}
