package io.github.miguellopesdel.rangi.mistress;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MusterTest {
    private static int arms(int foes, double health) {
        return Muster.arms(foes * Muster.need(health), 180);
    }

    @Test
    void aFewZombiesNeedOnlyAFewArms() {
        assertEquals(Muster.FEWEST, arms(20, 20));
    }

    @Test
    void thousandsOfThemNeedThemAll() {
        assertEquals(180, arms(2000, 20));
    }

    @Test
    void oneFoeOfAHundredMillionNeedsThemAll() {
        assertEquals(180, arms(1, 1e8));
    }

    @Test
    void strongerFoesNeedMore() {
        assertTrue(arms(1, 300) < arms(1, 10_000));
        assertTrue(arms(1, 10_000) < arms(1, 100_000));
    }
}
