package io.github.miguellopesdel.rangi.arms;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HandKeysTest {
    @Test
    void ownerAndKindComeBackOut() {
        for (int owner : new int[]{0, 1, 999_999, 1_000_000, 5_000_001, 30_000_000})
            for (int kind = 0; kind <= HandKeys.GRASP_MORE + 15; kind++) {
                int key = HandKeys.of(owner, kind);
                assertTrue(key < 0);
                assertEquals(owner, HandKeys.owner(key));
                assertEquals(kind, HandKeys.kind(key));
            }
    }

    @Test
    void ownersAMillionApartNoLongerShare() {
        // (the old ranges: one owner's second grasping hand was another's parry, five million and one apart)
        int a = 10, b = a + 5_000_001;
        Set<Integer> keys = new HashSet<>();
        for (int owner : new int[]{a, b, a + 1_000_000, a + 2_000_000}) {
            for (int kind = 0; kind < HandKeys.GRASP_MORE; kind++) assertTrue(keys.add(HandKeys.of(owner, kind)));
            for (int slot = 1; slot < Grasp.MOST; slot++) assertTrue(keys.add(HandKeys.grasp(owner, slot)));
        }
    }

    @Test
    void legionsAndGraspingHands() {
        assertEquals(42, HandKeys.owner(42));
        assertEquals(-1, HandKeys.kind(42));
        assertTrue(HandKeys.grasping(HandKeys.grasp(7, 0)));
        assertTrue(HandKeys.grasping(HandKeys.grasp(7, Grasp.MOST - 1)));
        assertFalse(HandKeys.grasping(HandKeys.of(7, HandKeys.PARRY)));
        assertFalse(HandKeys.grasping(HandKeys.of(7, HandKeys.MOUNTAIN_PICK)));
    }
}
