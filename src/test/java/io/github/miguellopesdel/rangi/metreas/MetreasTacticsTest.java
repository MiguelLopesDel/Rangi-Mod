package io.github.miguellopesdel.rangi.metreas;

import io.github.miguellopesdel.rangi.metreas.Metreas.Move;
import io.github.miguellopesdel.rangi.metreas.MetreasTactics.Choice;
import io.github.miguellopesdel.rangi.metreas.MetreasTactics.Read;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;
import java.util.Random;

import static io.github.miguellopesdel.rangi.metreas.MetreasNumbers.*;
import static org.junit.jupiter.api.Assertions.*;

class MetreasTacticsTest {
    /** A plain fight with a creature in the open, at this gap; each test changes what it reads. */
    private static Builder at(double gap) {
        return new Builder(gap);
    }

    private static final class Builder {
        double gap, posture;
        boolean sees = true, above, unreachable, grounded = true, pinned, duel, pack = true, secondPhase, blessed, resting,
                healing, marked, retreating, blocking, ranged, perilousSet, waveReady = true, evadeReady = true;
        int honors, crowd, repeats, sweepKills, wideKills, tanks;
        long sinceBlow = 40;
        Move last = Move.NONE;

        Builder(double gap) {
            this.gap = gap;
        }

        Read read() {
            return new Read(gap, sees, above, unreachable, grounded, pinned, duel, pack, honors, crowd, secondPhase, posture,
                    blessed, sinceBlow, resting, healing, marked, retreating, blocking, ranged, perilousSet, waveReady,
                    evadeReady, last, repeats, sweepKills, wideKills, tanks);
        }
    }

    /** How often each choice is made over many tries (chance drawn from a fixed seed). */
    private static Map<Choice, Integer> spread(Read read) {
        Random chance = new Random(7);
        Map<Choice, Integer> counts = new EnumMap<>(Choice.class);
        for (int i = 0; i < 2000; i++) counts.merge(MetreasTactics.choose(read, chance::nextDouble), 1, Integer::sum);
        return counts;
    }

    private static Choice mostly(Read read) {
        return spread(read).entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
    }

    @Test
    void aFoeOutOfSightIsGoneAfter() {
        Builder b = at(2);
        b.sees = false;
        assertEquals(Choice.PURSUE, MetreasTactics.choose(b.read(), () -> .5));
    }

    @Test
    void restingSheCirclesNearAndClosesFar() {
        Builder near = at(2), far = at(8);
        near.resting = far.resting = true;
        assertEquals(Choice.ORBIT, MetreasTactics.choose(near.read(), () -> .5));
        assertEquals(Choice.PURSUE, MetreasTactics.choose(far.read(), () -> .5));
    }

    @Test
    void oneEatingIsPunishedEvenWhileSheRests() {
        Builder b = at(6);
        b.resting = b.healing = true;
        assertEquals(Choice.THRUST, mostly(b.read()));
    }

    @Test
    void aWorthyChallengerIsGivenRoomAsTheSequenceEnds() {
        Builder b = at(2);
        b.duel = true;
        b.pack = false;
        b.honors = HONOR_RETREAT;
        b.sinceBlow = BLESSING_RESET - RETREAT_WINDOW / 2;
        assertEquals(Choice.RETREAT, MetreasTactics.choose(b.read(), () -> .5));
    }

    @Test
    void closeSheCutsMostly() {
        assertEquals(Choice.COMBO, mostly(at(2.5).read()));
    }

    @Test
    void aShieldUpTurnsHerToTheUnblockableBlow() {
        Builder b = at(2.5);
        b.blocking = b.perilousSet = true;
        assertEquals(Choice.PERILOUS, mostly(b.read()));
    }

    @Test
    void aShieldUpWithThePerilousBlowSpentTurnsHerOverIt() {
        Builder b = at(2.5);
        b.blocking = true;
        b.last = Move.COMBO;
        b.repeats = 1;
        assertEquals(Choice.VAULT, mostly(b.read()));
    }

    @Test
    void inTheThrustBandSheRushes() {
        assertEquals(Choice.THRUST, mostly(at(8).read()));
    }

    @Test
    void aFoeAboveIsReachedRising() {
        Builder b = at(5);
        b.above = true;
        assertEquals(Choice.RISING_THRUST, mostly(b.read()));
    }

    @Test
    void aFoeBeyondHerRushOrOutOfReachMeetsTheWave() {
        assertEquals(Choice.WAVE, mostly(at(20).read()));
        Builder b = at(6);
        b.unreachable = true;
        b.last = Move.THRUST;
        b.repeats = REPEAT_LIMIT;
        assertEquals(Choice.WAVE, mostly(b.read()));
    }

    @Test
    void farWithTheWaveSpentSheCirclesForAnotherAngle() {
        Builder b = at(20);
        b.waveReady = false;
        assertEquals(Choice.ORBIT, MetreasTactics.choose(b.read(), () -> .5));
    }

    @Test
    void neverTheSameMoveMoreThanTheLimitInARow() {
        Builder b = at(2.5);
        b.last = Move.COMBO;
        b.repeats = REPEAT_LIMIT;
        assertFalse(spread(b.read()).containsKey(Choice.COMBO));
    }

    @Test
    void aHabitIsWorthLessThanAFreshMove() {
        Builder fresh = at(2.5), habit = at(2.5);
        habit.last = Move.COMBO;
        habit.repeats = 1;
        assertTrue(spread(habit.read()).getOrDefault(Choice.COMBO, 0) < spread(fresh.read()).getOrDefault(Choice.COMBO, 0));
    }

    @Test
    void crowdedWithHerPostureNearBreakingSheStepsBack() {
        Builder b = at(1.2);
        b.posture = POSTURE_WARY + .1;
        assertEquals(Choice.BACKSTEP, mostly(b.read()));
    }

    @Test
    void noStepBackIntoAWall() {
        Builder b = at(1.2);
        b.posture = 1;
        b.pinned = true;
        assertFalse(spread(b.read()).containsKey(Choice.BACKSTEP));
    }

    @Test
    void anArcherIsClosedOnNotGivenRoom() {
        Builder plain = at(8), archer = at(8);
        archer.ranged = true;
        assertTrue(spread(archer.read()).getOrDefault(Choice.THRUST, 0) >= spread(plain.read()).getOrDefault(Choice.THRUST, 0));
    }

    @Test
    void aRingOfTheFrailMeetsTheWideBlow() {
        Builder b = at(2.5);
        b.crowd = 8;
        b.perilousSet = true;
        b.wideKills = 8;
        b.sweepKills = 3;
        assertEquals(Choice.PERILOUS, mostly(b.read()));
    }

    @Test
    void aRingOfTheHardyIsNotGivenTheLongTellForNothing() {
        Builder b = at(2.5);
        b.crowd = 8;
        b.perilousSet = true;
        b.tanks = 8;
        assertEquals(Choice.COMBO, mostly(b.read()));
    }

    @Test
    void frailAmongTheHardyAreCutDownFirst() {
        Builder mixed = at(2.5), hardy = at(2.5);
        mixed.crowd = hardy.crowd = 6;
        mixed.perilousSet = hardy.perilousSet = true;
        mixed.tanks = 3;
        mixed.wideKills = 3;
        hardy.tanks = 6;
        assertTrue(spread(mixed.read()).getOrDefault(Choice.PERILOUS, 0) > spread(hardy.read()).getOrDefault(Choice.PERILOUS, 0));
    }

    @Test
    void chanceSwaysButNeverPicksTheImpossible() {
        Builder b = at(2.5);
        for (Choice c : spread(b.read()).keySet())
            assertTrue(c == Choice.COMBO || c == Choice.VAULT || c == Choice.BACKSTEP, "close in: " + c);
    }
}
