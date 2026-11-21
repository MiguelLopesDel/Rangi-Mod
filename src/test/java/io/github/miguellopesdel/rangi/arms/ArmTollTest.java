package io.github.miguellopesdel.rangi.arms;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArmTollTest {
    @Test
    void anOrdinaryCreatureIsStruckAsBefore() {
        assertEquals(6F, ArmToll.share(6F, 20F, 20F));
    }

    @Test
    void aCreatureWithAGreaterLifeOfItsOwnLosesTheSameShareOfIt() {
        // 2% of a game maximum of 1024, for a creature that truly has 8000: 2% of 8000
        assertEquals(160F, ArmToll.share(20.48F, 1024F, 8000F), 1e-3);
    }

    @Test
    void whatComesOffIsLearnt() {
        assertEquals(.16F, ArmToll.takes(9.83F, 61.44F), 1e-3);
        assertEquals(1F, ArmToll.takes(30F, 20F), "never more than the whole blow");
        assertEquals(ArmToll.LEAST, ArmToll.takes(1e-6F, 61.44F), "never dealt more than a thousandfold");
    }

    @Test
    void whatIsWholeAgainBlowAfterBlowIsTestedThenFinished() {
        var w = new ArmToll.Whole();
        for (int i = 1; i < ArmToll.RESTORES; i++) assertEquals(ArmToll.Finish.NONE, ArmToll.step(w, true));
        assertEquals(ArmToll.Finish.TEST, ArmToll.step(w, true));
        assertEquals(ArmToll.Finish.END, ArmToll.step(w, true));
        assertEquals(ArmToll.Finish.NONE, ArmToll.step(w, true), "and it starts over");
    }

    @Test
    void whatStaysHurtStartsOver() {
        var w = new ArmToll.Whole();
        for (int i = 1; i < ArmToll.RESTORES; i++) ArmToll.step(w, true);
        assertEquals(ArmToll.Finish.NONE, ArmToll.step(w, false));
        assertEquals(ArmToll.Finish.NONE, ArmToll.step(w, true), "counted from the start again");
        ArmToll.step(w, true);
        ArmToll.step(w, true);
        ArmToll.step(w, true);
        assertEquals(ArmToll.Finish.TEST, ArmToll.step(w, true));
        assertEquals(ArmToll.Finish.NONE, ArmToll.step(w, false), "the test stuck: no end");
    }

    @Test
    void howSoonItFallsComesFromWhatComesOffAndWhatItHeals() {
        // a common creature: 20 life, 6 off every tick, no healing
        assertEquals(20 / 6.0, ArmToll.fallsIn(20, 6, 1, 0), 1e-6);
        // the skull: 2,000,000 life, at most 100,000 off once in 20 ticks, healing 2,000 a tick
        assertEquals(2_000_000 / 3000.0, ArmToll.fallsIn(2_000_000, 100_000, 20, 2000), 1e-3);
        // what heals as fast as it is struck never falls
        assertEquals(Double.POSITIVE_INFINITY, ArmToll.fallsIn(1024, 4, 10, 1024));
    }

    @Test
    void dangerFollowsHowLongItTakesToFall() {
        assertEquals(0, ArmToll.dangerOf(20 / 6.0));
        assertEquals(1, ArmToll.dangerOf(ArmToll.TOUGH + 1));
        assertEquals(2, ArmToll.dangerOf(ArmToll.DIRE + 1));
        assertEquals(2, ArmToll.dangerOf(Double.POSITIVE_INFINITY));
    }

    @Test
    void theTestAndTheEndTakeTheirShares() {
        assertEquals(.98F, ArmToll.Finish.TEST.share);
        assertEquals(1.10F, ArmToll.Finish.END.share);
    }
}
