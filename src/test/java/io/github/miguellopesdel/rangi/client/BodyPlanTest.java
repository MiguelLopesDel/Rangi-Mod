package io.github.miguellopesdel.rangi.client;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Telling a body that stands from one on all fours by the names of its parts. */
class BodyPlanTest {
    @Test
    void aBroadGiantWithArmsAndTwoLegsStands() {
        // (the parts of a broad armoured giant's model: no part called a leg, but thighs, calves and feet)
        assertEquals(Boolean.TRUE, BodyPlan.byNames(Set.of("waist", "chest", "head", "upperarmright", "upperarmleft", "handright", "handleft",
                "thighright", "thighleft", "calfright", "calfleft", "footright", "footleft")));
    }

    @Test
    void hindAndFrontLegsGoOnAllFours() {
        assertEquals(Boolean.FALSE, BodyPlan.byNames(Set.of("head", "body", "righthindleg", "lefthindleg", "rightfrontleg", "leftfrontleg")));
        assertEquals(Boolean.FALSE, BodyPlan.byNames(Set.of("head", "body", "leg1", "leg2", "leg3", "leg4")));
    }

    @Test
    void nothingToGoByTellsNothing() {
        assertNull(BodyPlan.byNames(Set.of("body", "tail", "fin")));
    }
}
