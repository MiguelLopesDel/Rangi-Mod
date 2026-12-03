package io.github.miguellopesdel.rangi.mistress.wild;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DrawTest {
    private static final UUID A = new UUID(0, 1), B = new UUID(0, 2);

    private static Regard regard(int feeling, int meetings) {
        Regard r = new Regard();
        r.feeling = feeling;
        r.meetings = meetings;
        return r;
    }

    /** How often each of two candidates draws her, over many draws that all succeed. */
    private static double shareOfA(Regard a, Regard b) {
        SplittableRandom random = new SplittableRandom(3);
        int forA = 0, picks = 0;
        for (int i = 0; i < 40_000; i++) {
            Draw.Pick pick = Draw.draw(List.of(new Draw.Candidate(A, a), new Draw.Candidate(B, b)), 0, true, true, random);
            if (pick == null) continue;
            picks++;
            if (pick.player().equals(A)) forA++;
        }
        return (double) forA / picks;
    }

    @Test
    void sheComesOnlyNowAndThenAndMoreOftenOnRainyNights() {
        assertEquals(Draw.CHANCE, Draw.chance(false, false), 1e-9);
        assertTrue(Draw.chance(true, true) > Draw.chance(true, false) && Draw.chance(true, false) > Draw.chance(false, false));
        assertTrue(Draw.chance(true, true) <= Draw.MOST);
        SplittableRandom random = new SplittableRandom(1);
        int came = 0;
        for (int i = 0; i < 20_000; i++) {
            if (Draw.draw(List.of(new Draw.Candidate(A, null)), 0, false, false, random) != null) came++;
        }
        assertEquals(Draw.CHANCE, came / 20_000.0, 0.01);
    }

    @Test
    void theFirstMeetingIsEven() {
        assertEquals(0.5, shareOfA(null, null), 0.02);
    }

    @Test
    void sheLeansToThoseSheLikesAndAwayFromThoseSheDislikes() {
        assertEquals(Draw.FONDEST / (Draw.FONDEST + 1), shareOfA(regard(100, 3), null), 0.02);
        assertEquals(Draw.COLDEST / (Draw.COLDEST + 1), shareOfA(regard(Regard.HATRED + 1, 3), null), 0.03);
        assertTrue(shareOfA(regard(40, 2), regard(10, 2)) > 0.5);
    }

    @Test
    void someoneSheHatesMayDrawHerOnlyToBeDrivenOut() {
        SplittableRandom random = new SplittableRandom(2);
        Draw.Pick pick = null;
        while (pick == null) pick = Draw.draw(List.of(new Draw.Candidate(A, regard(-90, 5))), 0, true, true, random);
        assertEquals(Draw.Kind.HOSTILE, pick.kind());
        assertEquals(1, Draw.weight(regard(-90, 5)), 1e-9);
    }

    @Test
    void oneSheHatesWhoWasDrivenOutBeforeIsFacedNotJustDrivenOut() {
        Regard hated = regard(-90, 5);
        hated.expulsions = 1;
        SplittableRandom random = new SplittableRandom(5);
        Draw.Pick pick = null;
        while (pick == null) pick = Draw.draw(List.of(new Draw.Candidate(A, hated)), 0, true, true, random);
        assertEquals(Draw.Kind.CONFRONT, pick.kind());
    }

    @Test
    void whoeverSheJustLeftWaitsTheirTurn() {
        Regard waiting = regard(50, 2);
        waiting.notBefore = 1000;
        SplittableRandom random = new SplittableRandom(4);
        for (int i = 0; i < 2000; i++) {
            assertNull(Draw.draw(List.of(new Draw.Candidate(A, waiting)), 999, true, true, random));
        }
        Draw.Pick pick = null;
        for (int i = 0; i < 2000 && pick == null; i++) {
            pick = Draw.draw(List.of(new Draw.Candidate(A, waiting)), 1000, true, true, random);
        }
        assertEquals(A, pick.player());
    }
}
