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

    @Test
    void anEnemyPlayerIsWatchedForDaysAfterSheStopsActing() {
        Grudge g = grudge(3, 10, false, false);
        g.player = true;
        g.last = 1000;
        assertTrue(g.active(1000 + Grudge.ACTIVE - 1));
        assertFalse(g.active(1000 + Grudge.ACTIVE));
        assertTrue(g.kept(1000 + Grudge.WATCHED - 1));
        assertFalse(g.kept(1000 + Grudge.WATCHED));
    }

    @Test
    void aLessonOrACreatureIsForgottenOnceSheStopsActing() {
        Grudge lesson = grudge(1, 1, false, false);
        lesson.player = true;
        Grudge creature = grudge(5, 50, false, false);
        assertFalse(lesson.kept(Grudge.ACTIVE));
        assertFalse(creature.kept(Grudge.ACTIVE));
    }

    @Test
    void itIsRememberedAcrossASave() {
        Grudge g = grudge(4, 12.5F, true, false);
        g.player = true;
        g.first = 7;
        g.last = 99;
        Grudge back = Grudge.load(g.save());
        org.junit.jupiter.api.Assertions.assertEquals(g.save(), back.save());
    }
}
