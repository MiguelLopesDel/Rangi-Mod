package io.github.miguellopesdel.rangi.mistress;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GrudgeTest {
    private static Grudge grudge(int blows, float dealt, boolean whileLow, boolean provoked) {
        Grudge g = new Grudge();
        g.blows = blows;
        g.dealt = dealt;
        g.whileLow = whileLow;
        g.provoked = provoked;
        return g;
    }

    @Test
    void aCreatureThatWrongedTheOwnerIsAlwaysAnEnemy() {
        assertTrue(grudge(1, 1, false, false).enemy(false));
    }

    @Test
    void oneLightBlowFromAPlayerIsOnlyALesson() {
        assertFalse(grudge(1, 2, false, false).enemy(true));
    }

    @Test
    void aPlayerWhoMeantItIsAnEnemy() {
        assertTrue(grudge(3, 3, false, false).enemy(true));
        assertTrue(grudge(1, 8, false, false).enemy(true));
        assertTrue(grudge(1, 1, true, false).enemy(true));
    }

    @Test
    void aPlayerWhoOnlyStruckBackIsNeverAnEnemy() {
        assertFalse(grudge(10, 40, true, true).enemy(true));
    }
}
