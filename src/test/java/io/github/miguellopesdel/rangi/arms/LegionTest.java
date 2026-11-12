package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class LegionTest {
    @Test
    void liveExpansionKeepsExistingArmsAndTheirWork() {
        Legion.Arm[] old=new Legion.Arm[32];
        for(int i=0;i<old.length;i++)old[i]=new Legion.Arm(i,Vec3.ZERO,20,Legion.temperOf(i));
        old[0].timer=17;
        Legion.Arm[] expanded=Legion.expandArms(old,new Vec3(10,64,-20));
        org.junit.jupiter.api.Assertions.assertEquals(120,expanded.length);
        for(int i=0;i<old.length;i++)org.junit.jupiter.api.Assertions.assertSame(old[i],expanded[i]);
        org.junit.jupiter.api.Assertions.assertEquals(17,expanded[0].timer);
        for(int i=32;i<120;i++)org.junit.jupiter.api.Assertions.assertEquals(i,expanded[i].index);
        org.junit.jupiter.api.Assertions.assertSame(expanded,Legion.expandArms(expanded,Vec3.ZERO));
    }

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
    void theArmsAreSharedAmongTheFightsNotAllToOne() {
        // two strong foes, plenty of arms: each what it deserves, and the rest shared out, not all to the first
        int[] two = Legion.share(new int[]{24, 24}, 120);
        org.junit.jupiter.api.Assertions.assertEquals(120, two[0] + two[1]);
        assertTrue(Math.abs(two[0] - two[1]) <= 1, "unevenly shared: " + two[0] + " and " + two[1]);
        // a huge one and three strong ones, not enough for all: everyone a part by its measure
        int[] many = Legion.share(new int[]{120, 24, 24, 24}, 120);
        int sum = 0;
        for (int k : many) sum += k;
        org.junit.jupiter.api.Assertions.assertEquals(120, sum);
        for (int k = 1; k < 4; k++) assertTrue(many[k] >= 10, "a strong foe got only " + many[k] + " arms beside a huge one");
        assertTrue(many[0] > many[1], "the huge one got no more than the others");
        // more fights than arms: one each while there are, none taken twice
        int[] crowd = Legion.share(new int[]{3, 3, 3, 3, 3}, 3);
        int total = 0;
        for (int k : crowd) {
            assertTrue(k >= 0 && k <= 1, "a fight got " + k + " of three arms among five");
            total += k;
        }
        org.junit.jupiter.api.Assertions.assertEquals(3, total);
        // a small thing gets what it deserves and no fight goes short while arms are left
        int[] mixed = Legion.share(new int[]{24, 1, 3}, 120);
        assertTrue(mixed[0] >= 24 && mixed[1] >= 1 && mixed[2] >= 3);
        org.junit.jupiter.api.Assertions.assertEquals(120, mixed[0] + mixed[1] + mixed[2]);
    }

    @Test
    void aFoeDeservesArmsByItsStrengthAndMoreTheLongerItLasts() {
        // (the counting is pure: a creature only for its health, made without a world)
        int[] small = new int[5], middling = new int[5], strong = new int[5];
        for (int level = 0; level < 5; level++) {
            small[level] = Legion.deserves(20, level);
            middling[level] = Legion.deserves(60, level);
            strong[level] = Legion.deserves(500, level);
        }
        for (int level = 0; level < 5; level++) {
            assertTrue(small[level] >= 1 && small[level] < middling[level] && middling[level] < strong[level],
                    "not by strength at level " + level + ": " + small[level] + " " + middling[level] + " " + strong[level]);
            if (level > 0) assertTrue(strong[level] > strong[level - 1], "a long fight does not draw more arms");
        }
        assertTrue(strong[0] >= 10, "a strong foe begins with only " + strong[0] + " arms");
        assertTrue(Legion.deserves(1_000_000, 4) <= Legion.COUNT, "more arms than there are");
    }

    @Test
    void theArmsComeOutOfTheAirBehindTheirOwnerNoTwoTogether() {
        for (int i = 0; i < Legion.COUNT; i++) {
            Vec3 a = Legion.behind(i);
            double r = Math.hypot(a.x, a.z);
            // behind, or at most beside the shoulders (never out in front)
            assertTrue(a.z <= -.38, "arm " + i + " comes out in front: " + a);
            if (ArmGeometry.overhead(i)) {
                // out of the air over and behind the head
                assertTrue(r <= 1.7, "arm " + i + " comes out " + r + " away");
                assertTrue(a.y >= 2.2 && a.y <= 3.6, "arm " + i + " comes out at height " + a.y);
            } else {
                assertTrue(r >= .38 && r <= .6, "arm " + i + " comes out " + r + " away");
                assertTrue(a.y >= .5 && a.y <= 1.6, "arm " + i + " comes out at height " + a.y);
            }
            for (int j = 0; j < i; j++) {
                assertTrue(a.distanceTo(Legion.behind(j)) > .001, "arms " + i + " and " + j + " come out of the same place");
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
