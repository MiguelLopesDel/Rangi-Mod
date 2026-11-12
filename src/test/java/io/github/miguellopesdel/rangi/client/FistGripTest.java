package io.github.miguellopesdel.rangi.client;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FistGripTest {
    /** Width and height of creatures from a chicken to a giant. */
    private static final double[][] SIZES = {{0.4, 0.7, 1}, {0.6, 1.95, 1}, {0.5, 1.95, 0.5}, {0.9, 1.4, 0.7}, {1.4, 0.9, 1}, {1.4, 2.7, 0.4}, {4, 8, 0.6}, {16, 12, 1}};

    /** The nearest a finger's centre line comes to the body, minus its thickness there, sampled finely. */
    private static double nearest(FistGrip g, int f) {
        double best = Double.MAX_VALUE;
        double r = g.thick;
        for (int k = 0; k < FistGrip.POINTS - 1; k++)
            for (int s = 0; s <= 20; s++) {
                double t = s / 20.0;
                double u = g.u[f][k] + (g.u[f][k + 1] - g.u[f][k]) * t, v = g.v[f][k] + (g.v[f][k + 1] - g.v[f][k]) * t;
                best = Math.min(best, g.outside(u, v) - r);
            }
        return best;
    }

    /** A grip on a body this wide, this tall, this deep (as a share of its width), off the line through its feet a little. */
    private static FistGrip grip(Vec3 tip, double width, double tall, int side, double depth) {
        Vec3 dir = GripShape.direction(new Vec3(0, 10, 0), tip);
        Vec3 along = new Vec3(dir.x, 0, dir.z).normalize();
        Vec3 into = new Vec3(0, 1, 0).cross(along).scale(side);
        double h = width * 0.5, d = h * depth;
        return new FistGrip(tip, along, into, new FistGrip.Section(-h + 0.03, h + 0.03, -d - 0.02, d - 0.02), tall);
    }

    @Test
    void everyFingerLiesOnTheBodyAndNoneGoesIntoIt() {
        for (double[] size : SIZES) {
            for (int side : new int[]{1, -1}) {
                FistGrip g = grip(new Vec3(15, 3, 4), size[0], size[1], side, size[2]);
                for (int f = 0; f < 5; f++) {
                    double gap = nearest(g, f);
                    String what = (f == 4 ? "thumb" : "finger " + f) + " round " + size[0] + "x" + size[1] + "x" + size[2];
                    assertTrue(gap > 0, what + " goes " + -gap + " into the body");
                    assertTrue(gap < FistGrip.GAP + g.thick * 0.35 + 0.02, what + " stands " + gap + " off the body");
                    // round past the middle of the body's side, toward its front
                    double furthest = -Double.MAX_VALUE;
                    for (int k = 0; k < FistGrip.POINTS; k++) furthest = Math.max(furthest, g.v[f][k]);
                    assertTrue(furthest > 0, what + " does not go round: reaches " + furthest);
                }
            }
        }
    }

    @Test
    void theCreatureHangsInTheFistBesideThePalm() {
        Vec3 tip = new Vec3(15, 3, 4);
        for (double[] size : SIZES) {
            FistGrip g = grip(tip, size[0], size[1], 1, size[2]);
            assertEquals(0, g.into.y, 1.0E-9);
            assertEquals(0, g.along.dot(g.into), 1.0E-9);
            assertEquals(size[1] * FistGrip.WAIST, g.centre.y - g.feet.y, 1.0E-9);
            // the body's middle is where it was measured to be, off the feet's line
            assertEquals(0.03, g.centre.subtract(g.feet).dot(g.along), 1.0E-9);
            assertEquals(-0.02, g.centre.subtract(g.feet).dot(g.into), 1.0E-9);
            // the fist is no taller than the creature
            assertTrue(g.spacing * 4 <= size[1] + 1.0E-9, "a fist taller than " + size[0] + "x" + size[1]);
            assertEquals(tip, g.wrist);
        }
    }

    @Test
    void aCreatureOnAllFoursIsTakenFromAboveRoundItsMiddle() {
        // a pig, a cow, a sheep and a spider lie; a zombie, a creeper and a chicken stand
        for (double[] size : new double[][]{{0.9, 0.9}, {0.9, 1.4}, {0.9, 1.3}, {1.4, 0.9}}) assertTrue(FistGrip.lies(size[0], size[1]));
        for (double[] size : new double[][]{{0.6, 1.95}, {0.6, 1.7}, {0.4, 0.7}}) assertTrue(!FistGrip.lies(size[0], size[1]));
        Vec3 along = new Vec3(1, 0, 0), down = new Vec3(0, -1, 0), length = new Vec3(0, 0, 1);
        FistGrip g = new FistGrip(new Vec3(4, 70, -2), along, down, length, new FistGrip.Section(-0.31, 0.31, -0.25, 0.25), 0.9, true);
        // the palm on its back: the wrist above the body's middle
        assertTrue(g.wrist.y > g.centre.y + 0.25, "the hand is not on its back");
        for (int f = 0; f < 5; f++) {
            assertTrue(nearest(g, f) >= -1.0E-9, "finger " + f + " goes into the body");
            // and every finger reaches down past the middle of its side, round it
            double deepest = -Double.MAX_VALUE;
            for (int k = 0; k < FistGrip.POINTS; k++) deepest = Math.max(deepest, g.v[f][k]);
            assertTrue(deepest > 0, "finger " + f + " stays on its back");
        }
        // the fingers lie one after another along its length, their knuckles level on its back
        for (int f = 1; f < 4; f++) {
            assertEquals(g.point(0, 0).y, g.point(f, 0).y, 1.0E-9);
            assertTrue(Math.abs(g.point(f, 0).z - g.point(f - 1, 0).z) > 0.05, "fingers " + (f - 1) + " and " + f + " in one place");
        }
    }
}
