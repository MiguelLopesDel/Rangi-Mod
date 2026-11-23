package io.github.miguellopesdel.rangi.metreas;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MetreasWardTest {
    @Test
    void upToTenThousandAlmostEverythingIsTakenAway() {
        assertEquals(.99, MetreasWard.reduction(1), 1e-12);
        assertEquals(.99, MetreasWard.reduction(10_000), 1e-12);
        assertEquals(100, MetreasWard.after(10_000), 1e-3);
    }

    @Test
    void thenTheShareFallsAPointAndAHundredthEveryThousand() {
        assertEquals(.99 - .0101, MetreasWard.reduction(11_000), 1e-12);
        assertEquals(.99 - .0101 * 45, MetreasWard.reduction(55_000), 1e-12);
    }

    @Test
    void pastAHundredThousandItStaysWhereItFell() {
        assertEquals(.081, MetreasWard.reduction(100_000), 1e-9);
        assertEquals(.081, MetreasWard.reduction(1_000_000), 1e-9);
    }

    @Test
    void aLargerBlowNeverLeavesLess() {
        float before = 0;
        for (float d = 1; d < 200_000; d += 37) {
            float left = MetreasWard.after(d);
            assertTrue(left >= before, "blow " + d);
            before = left;
        }
    }
}
