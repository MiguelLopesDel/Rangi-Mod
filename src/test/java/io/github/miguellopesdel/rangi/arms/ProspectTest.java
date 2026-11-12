package io.github.miguellopesdel.rangi.arms;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProspectTest {
    @org.junit.jupiter.api.BeforeAll
    static void registries() { io.github.miguellopesdel.rangi.limbo.VanillaTestBootstrap.initialize(); }

    private static int sum(int[] a) {
        int s = 0;
        for (int x : a) s += x;
        return s;
    }

    @Test
    void theArmsAreSplitAmongTheKindsAlikeOrByPriority() {
        // alike: every arm has a kind, the kinds as even as they can be
        int[] alike = Prospect.split(3, false, 120);
        assertEquals(120, sum(alike));
        for (int k : alike) assertEquals(40, k);
        // by priority: the first picked gets the most, and so on down, none left without
        int[] ranked = Prospect.split(3, true, 120);
        assertEquals(120, sum(ranked));
        assertTrue(ranked[0] > ranked[1] && ranked[1] > ranked[2] && ranked[2] > 0, "not by priority: " + java.util.Arrays.toString(ranked));
        // one kind: all of them
        assertEquals(120, Prospect.split(1, true, 120)[0]);
        // more kinds than arms: one each while there are
        assertEquals(3, sum(Prospect.split(5, false, 3)));
    }
}
