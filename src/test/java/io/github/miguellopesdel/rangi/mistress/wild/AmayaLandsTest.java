package io.github.miguellopesdel.rangi.mistress.wild;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AmayaLandsTest {
    private static AmayaLands.Lands lands(long seed) {
        return new AmayaLands.Lands(seed, AmayaLands.Ground.ANY);
    }

    @Test
    void aCellHoldsTheAreaOfACircleOfTheMeanRadius() {
        assertEquals(Math.PI * AmayaLands.MEAN_RADIUS * AmayaLands.MEAN_RADIUS, (double) AmayaLands.CELL * AmayaLands.CELL,
                AmayaLands.CELL * 2.0);
    }

    @Test
    void theSameSeedGivesTheSameLandsAndAnotherSeedOthers() {
        assertEquals(lands(42).at(3, -7), lands(42).at(3, -7));
        assertNotEquals(lands(42).at(3, -7), lands(43).at(3, -7));
        assertNotEquals(lands(42).at(3, -7), lands(42).at(-7, 3));
    }

    @Test
    void everyLandStaysWithinItsCellWithRoomForItsEdge() {
        for (long cx = -40; cx <= 40; cx++) {
            for (long cz = -40; cz <= 40; cz += 7) {
                AmayaLands.Site s = lands(9).at(cx, cz);
                double inX = s.x() - cx * AmayaLands.CELL, inZ = s.z() - cz * AmayaLands.CELL;
                assertTrue(inX >= AmayaLands.MARGIN && inX <= AmayaLands.CELL - AmayaLands.MARGIN, "x in cell " + cx);
                assertTrue(inZ >= AmayaLands.MARGIN && inZ <= AmayaLands.CELL - AmayaLands.MARGIN, "z in cell " + cz);
                assertEquals(s, AmayaLands.siteNear(lands(9), s.x(), s.z()));
            }
        }
    }

    @Test
    void theCentreIsInsideAndTheEdgeIsRoughButBounded() {
        AmayaLands.Site s = lands(5).at(0, 0);
        assertTrue(AmayaLands.inside(5, lands(5), s.x(), s.z()));
        assertFalse(AmayaLands.inside(5, lands(5), s.x() + AmayaLands.RADIUS * (1 + AmayaLands.ROUGHNESS) + 1, s.z()));
        double min = Double.MAX_VALUE, max = 0;
        for (int i = 0; i < 360; i++) {
            double r = AmayaLands.edge(5, s, Math.toRadians(i));
            min = Math.min(min, r);
            max = Math.max(max, r);
        }
        assertTrue(min >= AmayaLands.RADIUS * (1 - AmayaLands.ROUGHNESS) && max <= AmayaLands.RADIUS * (1 + AmayaLands.ROUGHNESS));
        assertTrue(max - min > AmayaLands.RADIUS * 0.2, "the edge is not a plain circle");
    }

    @Test
    void negativeCoordinatesFindTheirOwnCell() {
        AmayaLands.Site s = lands(11).at(-1, -1);
        assertTrue(s.x() < 0 && s.z() < 0);
        assertTrue(AmayaLands.inside(11, lands(11), s.x(), s.z()));
    }

    @Test
    void theNearestLandIsAboutAsFarAsPlanned() {
        Random random = new Random(1);
        double total = 0;
        int samples = 4000;
        for (int i = 0; i < samples; i++) {
            long seed = random.nextLong();
            double x = (random.nextDouble() - 0.5) * 2e7, z = (random.nextDouble() - 0.5) * 2e7;
            total += AmayaLands.nearest(lands(seed), x, z).distance(x, z);
        }
        double mean = total / samples;
        System.out.printf("mean distance to the nearest land: %.0f blocks%n", mean);
        assertTrue(mean > 0.5 * AmayaLands.MEAN_RADIUS && mean < 1.0 * AmayaLands.MEAN_RADIUS, "mean " + mean);
    }

    @Test
    void aLandIsPutOnDryGroundWhenTheWorldHasSome() {
        // a world that is sea over the first half of every cell along x
        AmayaLands.Ground halfSea = (x, z) -> Math.floorMod(x, AmayaLands.CELL) > AmayaLands.CELL / 2;
        for (long seed = 0; seed < 200; seed++) {
            AmayaLands.Site s = new AmayaLands.Lands(seed, halfSea).at(0, 0);
            assertTrue(halfSea.dry(s.x(), s.z()), "seed " + seed + " put its land in the sea");
        }
    }

    @Test
    void anAllSeaCellStillHasALandRatherThanNone() {
        AmayaLands.Site s = new AmayaLands.Lands(7, (x, z) -> false).at(2, 2);
        assertEquals(lands(7).at(2, 2), s, "the first candidate, as with no ground to ask");
    }
}
