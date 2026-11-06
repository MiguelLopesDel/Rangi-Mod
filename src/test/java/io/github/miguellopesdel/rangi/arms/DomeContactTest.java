package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DomeContactTest {
    private static final double PIXEL = 1.0 / 16;
    /** Flat ground: every block below y = 0 solid. */
    private static final Contact.Solid GROUND = (x, y, z) -> y < 0 ? List.of(new AABB(x, y, z, x + 1, y + 1, z + 1)) : List.of();

    @Test
    void aDomeHandOnTheGroundLiesOnItAndNotInIt() {
        Vec3 centre = new Vec3(0.3, 0.9, -0.2);
        int fitted = 0;
        for (int i = 0; i < Legion.COUNT; i++) {
            Vec3 way = Legion.dome(i, Legion.COUNT);
            if (way.y > -0.15) continue; // these do not reach the ground
            // where the way out from the middle meets the ground, as the server finds it
            double t = centre.y / -way.y;
            if (t > 5.2) continue;
            Vec3 at = centre.add(way.scale(t));
            for (double clock : new double[]{0, 31, 77}) {
                HandShape.Pose hand = DomeHands.pose(at, centre, i, 26, clock);
                double move = Contact.touch(Contact.Shape.of(hand), GROUND, way.scale(-1), 3.0);
                assertFalse(Double.isNaN(move), "hand " + i + " touches nothing");
                HandShape.Pose fitted0 = hand.moved(way.scale(-move));
                double clear = Contact.Shape.of(fitted0).clearance(GROUND, Vec3.ZERO);
                assertTrue(clear >= -1.0E-6, "hand " + i + " goes " + -clear + " into the ground");
                assertTrue(clear <= PIXEL, "hand " + i + " stands " + clear + " off the ground");
                fitted++;
            }
        }
        assertTrue(fitted >= 12, "only " + fitted + " hands reached the ground");
    }

    @Test
    void anArmGoesThroughNothingOnItsWayToAHandOnTheGround() {
        Vec3 root = new Vec3(-5, 6, 0), tip = new Vec3(3, 0.3, 1);
        // a way that would dip under the ground
        Vec3 b = new Vec3(-2, -2, 0), c = new Vec3(1, -3, 1);
        assertFalse(Contact.clearCurveAt(GROUND, root, b, c, tip, 0.45, 0.85), "the test's own path is clear to begin with");
        Vec3[] clear = Contact.clearCurve(GROUND, root, b, c, tip, 0.45, 0.85);
        assertTrue(Contact.clearCurveAt(GROUND, root, clear[0], clear[1], tip, 0.45, 0.85), "the arm still goes through the ground");
    }

    @Test
    void aBallKnowsHowFarItIsFromTheGround() {
        // near the ground, exactly how near; in it, how deep; far from it, only that it is clear
        org.junit.jupiter.api.Assertions.assertEquals(0.15, Contact.clearance(GROUND, 0.5, 0.35, 0.5, 0.2), 1.0E-9);
        org.junit.jupiter.api.Assertions.assertEquals(-0.3, Contact.clearance(GROUND, 0.5, -0.1, 0.5, 0.2), 1.0E-9);
        assertTrue(Contact.clearance(GROUND, 0.5, 5, 0.5, 0.2) > 0.25, "a ball far off the ground is not clear");
    }
}
