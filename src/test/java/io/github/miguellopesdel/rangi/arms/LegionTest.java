package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class LegionTest {
    @Test
    void mostArmsDestroyAndTheRestPlayEachTheSameAlways() {
        int destroyers = 0, players = 0;
        for (int i = 0; i < Legion.COUNT; i++) {
            if (Legion.temperOf(i) == Legion.Temper.DESTROYER) destroyers++;
            else players++;
            org.junit.jupiter.api.Assertions.assertEquals(Legion.temperOf(i), Legion.temperOf(i));
        }
        assertTrue(destroyers > players, destroyers + " destroy, " + players + " play");
        assertTrue(players >= Legion.COUNT / 3, "too few play: " + players);
    }

    @Test
    void everyKindOfFighterIsAmongTheArmsInNumbers() {
        java.util.Map<Legion.Trait, Integer> counts = new java.util.EnumMap<>(Legion.Trait.class);
        for (int i = 0; i < Legion.COUNT; i++) counts.merge(Legion.traitOf(i), 1, Integer::sum);
        for (Legion.Trait t : Legion.Trait.values()) {
            assertTrue(counts.getOrDefault(t, 0) >= 10, t + ": only " + counts.get(t));
        }
        // a crew is seizers and strikers mixed: neighbours in the fan differ
        for (int i = 0; i + 1 < Legion.COUNT; i++) assertTrue(Legion.traitOf(i) != Legion.traitOf(i + 1));
    }

    @Test
    void anArmIsSolidJustAsItIsDrawn() {
        double[] cap = new double[Legion.CAPSULES * Legion.CAPSULE];
        Vec3 root = new Vec3(0, 10, 0), tip = new Vec3(20, 2, 0);
        for (Legion.Grip grip : Legion.Grip.values()) {
            int n = Legion.shape(root, tip, 26, 1, 3, grip, cap);
            org.junit.jupiter.api.Assertions.assertEquals(Legion.CAPSULES, n);
            // the body: one unbroken length from near the tear to the wrist
            for (int k = 0; k + 1 < Legion.BODY; k++) {
                for (int e = 0; e < 3; e++) {
                    org.junit.jupiter.api.Assertions.assertEquals(cap[k * Legion.CAPSULE + 3 + e], cap[(k + 1) * Legion.CAPSULE + e], 1.0E-9);
                }
            }
            int wrist = (Legion.BODY - 1) * Legion.CAPSULE;
            assertTrue(Math.abs(cap[wrist + 3] - tip.x) < 1.0E-6 && Math.abs(cap[wrist + 4] - tip.y) < 1.0E-6, "the body ends at the wrist");
            // as thick as drawn: slender along the reach, never the old ball of three blocks
            for (int k = 0; k < Legion.CAPSULES; k++) {
                double r = cap[k * Legion.CAPSULE + 6];
                assertTrue(r > 0.05 && r < 0.8, "capsule " + k + " is " + r + " thick");
            }
            assertTrue(cap[wrist + 6] > cap[6], "the arm is not thicker at the wrist than at the tear");
            // the fingers reach on past the palm (an open hand), or curl back (a closed one)
            double furthest = 0;
            for (int k = Legion.BODY; k < Legion.CAPSULES; k++) {
                int o = k * Legion.CAPSULE;
                furthest = Math.max(furthest, new Vec3(cap[o + 3], cap[o + 4], cap[o + 5]).distanceTo(tip));
            }
            if (grip == Legion.Grip.REACH) assertTrue(furthest > 0.3 * 26 * 0.8, "an open hand reaches only " + furthest);
            if (grip == Legion.Grip.FIST) assertTrue(furthest < 0.3 * 26 * 0.75, "a fist reaches " + furthest);
        }
    }

    @Test
    void aBlockIsTouchedOnlyWhereTheCapsuleReaches() {
        double[] cap = {0, 0, 0, 10, 0, 0, 0.3};
        org.junit.jupiter.api.Assertions.assertEquals(0, Legion.gap(cap, 0, 5, 0.5, 0, 0.5, 0.5, 0.5), 1.0E-9);
        // a block whose face is 0.29 from the line is touched by a capsule 0.3 thick; one 0.31 away is not
        assertTrue(Legion.gap(cap, 0, 5, 0.5 + 0.29, 0, 0.5, 0.5, 0.5) <= 0.3, "a block just touched is missed");
        assertTrue(Legion.gap(cap, 0, 5, 0.5 + 0.31, 0, 0.5, 0.5, 0.5) > 0.3, "a block not touched is broken");
        assertTrue(Legion.gap(cap, 0, 12, 0, 0, 0.5, 0.5, 0.5) > 1.4, "the capsule reaches past its end");
    }

    @Test
    void theArmsComeOutOfTheAirBehindTheirOwnerNoTwoTogether() {
        for (int i = 0; i < Legion.COUNT; i++) {
            Vec3 a = Legion.behind(i);
            double r = Math.hypot(a.x, a.z);
            assertTrue(r >= 4.4 && r <= 10, "arm " + i + " comes out " + r + " away");
            // behind, or at most beside the shoulders (never out in front)
            assertTrue(a.z <= r * 0.45, "arm " + i + " comes out in front: " + a);
            assertTrue(a.y >= 1.5 && a.y <= 8.5, "arm " + i + " comes out at height " + a.y);
            for (int j = 0; j < i; j++) {
                assertTrue(a.distanceTo(Legion.behind(j)) > 1.0, "arms " + i + " and " + j + " come out of the same place");
            }
        }
    }

    @Test
    void theDomeIsSpreadOverItsOwnerWithNoGap() {
        int n = Legion.COUNT;
        double highest = -1, lowest = 1;
        for (int i = 0; i < n; i++) {
            Vec3 d = Legion.dome(i, n);
            assertTrue(Math.abs(d.length() - 1) < 1.0E-6, "a direction of length " + d.length());
            highest = Math.max(highest, d.y);
            lowest = Math.min(lowest, d.y);
            double nearest = Double.MAX_VALUE;
            for (int j = 0; j < n; j++) if (j != i) nearest = Math.min(nearest, d.distanceTo(Legion.dome(j, n)));
            // evenly spread: no hand far from its neighbours (no gap to get through)
            assertTrue(nearest < 0.75, "hand " + i + " is " + nearest + " from the nearest other");
        }
        assertTrue(highest > 0.95, "nothing closes the top");
        assertTrue(lowest < -0.95, "the dome does not close beneath: " + lowest);
    }
}
