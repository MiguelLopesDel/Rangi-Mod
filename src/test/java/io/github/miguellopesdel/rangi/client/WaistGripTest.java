package io.github.miguellopesdel.rangi.client;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaistGripTest {
    /** Width and height of creatures from a chicken to a giant. */
    private static final double[][] SIZES = {{0.4, 0.7}, {0.6, 1.95}, {0.9, 1.4}, {1.4, 0.9}, {1.4, 2.7}, {4, 8}, {16, 12}};

    /** The nearest a finger's centre line comes to the body, minus its thickness there, sampled finely. */
    private static double nearest(WaistGrip g, int f) {
        double best = Double.MAX_VALUE;
        double r = g.thick;
        for (int k = 0; k < WaistGrip.POINTS - 1; k++)
            for (int s = 0; s <= 20; s++) {
                double t = s / 20.0;
                double u = g.u[f][k] + (g.u[f][k + 1] - g.u[f][k]) * t, v = g.v[f][k] + (g.v[f][k + 1] - g.v[f][k]) * t;
                best = Math.min(best, g.outside(u, v) - r);
            }
        return best;
    }

    @Test
    void everyFingerLiesOnTheBodyAndNoneGoesIntoIt() {
        for (double[] size : SIZES) {
            for (int side : new int[]{1, -1}) {
                WaistGrip g = WaistGrip.of(new Vec3(0, 10, 0), new Vec3(15, 3, 4), size[0], size[1], side);
                for (int f = 0; f < 5; f++) {
                    double gap = nearest(g, f);
                    String what = (f == 4 ? "thumb" : "finger " + f) + " round " + size[0] + "x" + size[1];
                    assertTrue(gap > 0, what + " goes " + -gap + " into the body");
                    assertTrue(gap < WaistGrip.GAP + g.thick * 0.35 + 0.02, what + " stands " + gap + " off the body");
                    // round past the middle of the body's side, toward its front
                    double furthest = -Double.MAX_VALUE;
                    for (int k = 0; k < WaistGrip.POINTS; k++) furthest = Math.max(furthest, g.v[f][k]);
                    assertTrue(furthest > 0, what + " does not go round: reaches " + furthest);
                }
            }
        }
    }

    @Test
    void theCreatureHangsInTheFistBesideThePalm() {
        Vec3 tip = new Vec3(15, 3, 4);
        for (double[] size : SIZES) {
            WaistGrip g = WaistGrip.of(new Vec3(0, 10, 0), tip, size[0], size[1], 1);
            assertEquals(0, g.into.y, 1.0E-9);
            assertEquals(0, g.along.dot(g.into), 1.0E-9);
            assertEquals(size[1] * 0.5, g.centre.y - g.feet.y, 1.0E-9);
            // the fist is no taller than the creature
            assertTrue(g.spacing * 4 <= size[1] + 1.0E-9, "a fist taller than " + size[0] + "x" + size[1]);
            assertEquals(tip, g.wrist);
        }
    }
}
