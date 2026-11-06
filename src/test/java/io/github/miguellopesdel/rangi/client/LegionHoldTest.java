package io.github.miguellopesdel.rangi.client;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegionHoldTest {
    /** Width and height of creatures from a chicken to a giant. */
    private static final double[][] SIZES = {{0.4, 0.7}, {0.6, 1.95}, {0.9, 1.4}, {1.4, 0.9}, {1.3, 2.9}, {4, 8}, {16, 12}};

    @Test
    void theFingersCloseOverWhatIsHeldAsFarAsTheyCanWithoutGoingIntoIt() {
        for (double[] size : SIZES) {
            for (double scale : new double[]{1, 8, 26}) {
                double len = Math.max(0.3 * scale, Math.max(size[1] * 2.2, size[0] * 3.6));
                double curl = LegionHold.closing(len, size[0], size[1]);
                // clear even at the most the fingers stir to (0.08 past it)
                assertTrue(LegionHold.clear(len, size[0], size[1], curl + 0.08), "fingers into " + size[0] + "x" + size[1]);
                // and closed as far as that allows: a little more and they would touch it, unless already a fist
                assertTrue(curl >= 1.59 || !LegionHold.clear(len, size[0], size[1], curl + 0.13),
                        "fingers left open over " + size[0] + "x" + size[1] + " at " + curl);
                assertTrue(curl > 0.45, "fingers hardly close over " + size[0] + "x" + size[1] + ": " + curl);
            }
        }
    }

    @Test
    void whatIsHeldStandsOnThePalmFacingUp() {
        Vec3 root = new Vec3(0, 10, 0), tip = new Vec3(18, 4, 3);
        for (double[] size : SIZES) {
            LegionHold hold = LegionHold.of(root, tip, 26, size[0], size[1]);
            assertTrue(hold.back().y < -0.9, "the palm does not face up");
            assertEquals(1, hold.forward().length(), 1.0E-9);
            assertTrue(Math.abs(hold.forward().dot(hold.back())) < 1.0E-9, "the hand's frame is not square");
            assertTrue(hold.len() >= Math.max(size[1] * 2.2, size[0] * 3.6) - 1.0E-9, "a hand too small for what it holds");
            // above the wrist and out along the hand
            assertTrue(hold.feet().y > tip.y && hold.feet().subtract(tip).dot(hold.forward()) > 0);
            assertFalse(hold.feet().equals(tip));
        }
    }
}
