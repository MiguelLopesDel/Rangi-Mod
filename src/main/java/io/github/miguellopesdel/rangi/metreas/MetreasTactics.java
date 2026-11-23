package io.github.miguellopesdel.rangi.metreas;

import io.github.miguellopesdel.rangi.metreas.Metreas.Move;

import java.util.function.DoubleSupplier;

import static io.github.miguellopesdel.rangi.metreas.MetreasNumbers.*;

/**
 * What Metreas does next, from what she reads of the fight. Kept free of the game's classes (the fight is read into a
 * {@link Read} first) so the choice can be tried in plain tests.
 * <p>
 * Some things are rules, not choices: she goes after a foe she cannot see, steps back to let her blessing return when
 * a worthy challenger has earned it, and keeps her rest unless one heals or bears the full Oath. Every other time, each
 * move she may make right now is weighed by what the foe is doing (raising a shield, drawing a bow, backing away,
 * eating), by what she is (posture near breaking, ringed by a crowd) and by what she just did (the same move again
 * reads as a habit and is worth less), and the heaviest is chosen, with a little chance so she cannot be learned by
 * rote.
 */
public final class MetreasTactics {
    private MetreasTactics() {
    }

    /** What she does: one of her moves, or where she goes. */
    public enum Choice {
        COMBO(Move.COMBO), THRUST(Move.THRUST), RISING_THRUST(Move.THRUST), WAVE(Move.THRUST), VAULT(Move.VAULT),
        BACKSTEP(Move.BACKSTEP), PERILOUS(Move.PERILOUS),
        /** Circle the foe (stepping back too when crowded). */
        ORBIT(Move.NONE),
        /** Circle back out of reach, so her blessing returns. */
        RETREAT(Move.NONE),
        /** Close in (or find a way round to see it). */
        PURSUE(Move.NONE);

        public final Move move;

        Choice(Move move) {
            this.move = move;
        }
    }

    /**
     * What she reads of the fight.
     *
     * @param gap          how far the foe's body is (blocks)
     * @param sees         whether she can see it
     * @param above        whether it stands above her reach
     * @param unreachable  whether no path gets her to it
     * @param grounded     whether she stands on the ground
     * @param pinned       whether she is against something (a step back would hit it)
     * @param duel         a worthy challenger (a real player), not a creature
     * @param pack         a fight with creatures (no challenger about)
     * @param honors       how many feats the challenger has shown
     * @param crowd        how many foes are within reach of her
     * @param secondPhase  whether she fights harder (below half her life)
     * @param posture      how full her posture is (0 to 1)
     * @param blessed      whether her blessing would turn this foe's next blow
     * @param sinceBlow    ticks since this foe's last blow landed on her
     * @param resting      whether she is between moves
     * @param healing      whether the foe is eating or drinking
     * @param marked       whether the foe bears the full Oath
     * @param retreating   whether the foe is moving away from her
     * @param blocking     whether the foe holds up a shield
     * @param ranged       whether the foe fights from afar (a bow, a crossbow, a spell)
     * @param perilousSet  whether the perilous blow is ready (its time come and its call made)
     * @param waveReady    whether the wave of her blade is ready
     * @param evadeReady   whether she may step away again
     * @param last         her last opening
     * @param repeats      how many times in a row she opened with it
     * @param sweepKills   how many creatures in reach her combo would end
     * @param wideKills    how many creatures in reach her perilous blow would end
     * @param tanks        how many creatures in reach her combo would only wound
     */
    public record Read(double gap, boolean sees, boolean above, boolean unreachable, boolean grounded, boolean pinned,
                       boolean duel, boolean pack, int honors, int crowd, boolean secondPhase, double posture,
                       boolean blessed, long sinceBlow, boolean resting, boolean healing, boolean marked,
                       boolean retreating, boolean blocking, boolean ranged, boolean perilousSet, boolean waveReady,
                       boolean evadeReady, Move last, int repeats, int sweepKills, int wideKills, int tanks) {
    }

    /** The choice, from the read and a source of chance (0 to 1). */
    public static Choice choose(Read r, DoubleSupplier chance) {
        if (!r.sees()) return Choice.PURSUE;
        // (a challenger who has earned it is given room once the sequence is about to end: her blessing returns)
        if (r.duel() && r.honors() >= HONOR_RETREAT && !r.marked() && r.sinceBlow() >= BLESSING_RESET - RETREAT_WINDOW
                && r.sinceBlow() < BLESSING_RESET && r.gap() <= CLOSE) return Choice.RETREAT;
        if (r.resting() && !r.healing() && !r.marked()) return r.gap() > CLOSE || r.retreating() ? Choice.PURSUE : Choice.ORBIT;

        Choice best = null;
        double bestScore = 0;
        for (Choice c : Choice.values()) {
            double score = weigh(c, r);
            if (score <= 0) continue;
            if (c != Choice.WAVE && c.move != Move.NONE && c.move == r.last()) score -= HABIT * r.repeats();
            score *= 1 + VARIETY * (chance.getAsDouble() * 2 - 1);
            if (score > bestScore) {
                bestScore = score;
                best = c;
            }
        }
        if (best != null) return best;
        return r.gap() > THRUST_TO && r.gap() <= WAVE_RANGE && !r.waveReady() ? Choice.ORBIT : Choice.PURSUE;
    }

    /** How much a choice is worth now; nothing when it cannot be made. */
    static double weigh(Choice c, Read r) {
        // (the wave is no habit of the rush: it is cast from the leap when the rush is spent)
        if (c != Choice.WAVE && c.move != Move.NONE && c.move == r.last() && r.repeats() >= REPEAT_LIMIT) return 0;
        boolean close = r.gap() <= CLOSE || r.crowd() >= HORDE_SIZE && r.gap() <= PERILOUS_REACH;
        boolean crowded = r.crowd() >= HORDE_SIZE;
        return switch (c) {
            // (a wide move is worth what it ends: hordes of the frail fall in a few, a ring of the hardy is only scratched)
            case COMBO -> !close ? 0 : W_COMBO
                    + (crowded ? W_SWEEP_CROWD : 0)
                    + W_KILL * r.sweepKills()
                    + (r.marked() ? W_FAST_PAYMENT : 0)
                    + (r.blessed() ? W_TRADE_BLESSED : 0)
                    - (r.blocking() ? W_INTO_SHIELD : 0);
            case PERILOUS -> !close || !r.perilousSet() ? 0 : W_PERILOUS
                    + (r.blocking() ? W_BREAK_SHIELD : 0)
                    + (crowded ? W_SWEEP_CROWD : 0)
                    + W_KILL * r.wideKills()
                    - (crowded && r.wideKills() == 0 && r.tanks() > 0 ? W_SLOW_ON_TANKS : 0);
            // (no rush nor leap toward one no path reaches: across a gap or water it would only throw her in)
            case VAULT -> r.above() || r.unreachable() || !r.grounded() || r.gap() >= VAULT_DISTANCE ? 0 : W_VAULT
                    + (r.retreating() ? W_CHASE : 0)
                    + (r.last() == Move.COMBO ? W_MIXUP : 0)
                    + (r.blocking() ? W_OVER_SHIELD : 0)
                    - (close && !r.retreating() && r.last() != Move.COMBO ? W_VAULT_POINT_BLANK : 0);
            case THRUST -> r.above() || r.unreachable() || r.gap() > THRUST_TO
                    || r.gap() < THRUST_FROM && !r.healing() && !r.marked() ? 0 : W_THRUST
                    + (r.healing() ? W_PUNISH_HEALING : 0)
                    + (r.retreating() ? W_CHASE : 0)
                    + (r.ranged() ? W_CLOSE_ON_RANGED : 0)
                    + (r.marked() ? W_FAST_PAYMENT : 0);
            case RISING_THRUST -> !r.above() || r.gap() > THRUST_TO || !r.grounded() ? 0 : W_RISING;
            case WAVE -> !r.waveReady() || r.gap() > WAVE_RANGE
                    || !(r.gap() > THRUST_TO || r.above() || r.unreachable()) ? 0 : W_WAVE
                    + (r.unreachable() ? W_WAVE_UNREACHABLE : 0)
                    + (r.above() && crowded ? W_WAVE_UNREACHABLE : 0)
                    + (r.ranged() ? W_CLOSE_ON_RANGED : 0);
            case BACKSTEP -> r.gap() > CROWDED || r.marked() || crowded || r.blessed() || !r.evadeReady() || r.pinned() ? 0
                    : W_BACKSTEP + (r.posture() >= POSTURE_WARY ? W_SPARE_POSTURE : 0);
            case ORBIT, RETREAT, PURSUE -> 0;
        };
    }
}
