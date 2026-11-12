package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.HandShape;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PinchGripTest {
    @Test
    void theCreatureIsHeldBetweenTheTipsOfThumbAndFingerWhereItIs() {
        double len = 0.3 * 26;
        Vec3 root = new Vec3(-14, 86, -4), tip = new Vec3(0, 76, 0);
        int n = HandShape.FINGER_POINTS;
        double[] pi = new double[n * 3], ri = new double[n], pt = new double[n * 3], rt = new double[n];
        for (double width : new double[]{0.9, 1.4, 2.0}) {
            for (int side : new int[]{1, -1}) {
                Vec3 middle = new Vec3(3, 71, 2);
                PinchGrip g = PinchGrip.of(root, tip, width, width, side, len, 3, middle);
                assertTrue(g.onIt);
                assertEquals(0, g.centre.distanceTo(middle), 1.0E-9);
                HandShape.finger(g.pose, 0, pi, ri);
                HandShape.finger(g.pose, 4, pt, rt);
                Vec3 a = new Vec3(pi[(n - 1) * 3], pi[(n - 1) * 3 + 1], pi[(n - 1) * 3 + 2]);
                Vec3 b = new Vec3(pt[(n - 1) * 3], pt[(n - 1) * 3 + 1], pt[(n - 1) * 3 + 2]);
                // the creature's middle is between the two tips
                assertEquals(0, a.add(b).scale(0.5).distanceTo(middle), 1.0E-6, "the pinch is not on it, width " + width);
                // and they are as far apart as it is thick (squeezed), near enough to be seen holding it
                double apart = a.distanceTo(b) - (ri[n - 2] + rt[n - 2]) * 0.8;
                assertEquals(width * 0.7, apart, 0.12 * width + 0.05, "the tips are " + apart + " apart on a creature " + width + " wide");
            }
        }
    }

    @Test
    void onlyWhatIsSmallBesideTheHandIsPinched() {
        double len = 0.3 * 26;
        assertTrue(0.9 <= len * PinchGrip.MOST, "a pig");
        assertTrue(2.7 > len * PinchGrip.MOST, "an iron golem is taken in the fist");
    }
}
