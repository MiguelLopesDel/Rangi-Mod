package io.github.miguellopesdel.rangi.mistress.wild;

import java.util.List;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Whether Amaya comes now, and to whom, among the players standing in her lands. She is one: she never appears just
 * because someone walked in; now and then she may, like a creature that spawns. The first time anyone meets her the
 * draw is even; after that it leans towards those she likes and away from those she dislikes, while someone she hates
 * may draw her only to be driven out. No game objects here, so it is tested alone.
 */
public final class Draw {
    /** How often the draw is made (ticks), and the chance each time that she comes at all. */
    public static final int EVERY = 600;
    static final double CHANCE = 0.06, AT_NIGHT = 2, IN_RAIN = 1.5, MOST = 0.35;
    /** A stranger weighs 1; the fondest weighs this much, the most disliked (short of hatred) this little. */
    static final double FONDEST = 4, COLDEST = 0.25;

    /** One who could draw her: their regard is null if she never met them. */
    public record Candidate(UUID player, Regard regard) {
    }

    /** A meeting; driving out one she hates; facing one she hates and drove out before (who may die for it). */
    public enum Kind { MEETING, HOSTILE, CONFRONT }

    public record Pick(UUID player, Kind kind) {
    }

    private Draw() {
    }

    /** The chance she comes on this draw. */
    static double chance(boolean night, boolean rain) {
        return Math.min(MOST, CHANCE * (night ? AT_NIGHT : 1) * (rain ? IN_RAIN : 1));
    }

    /** How strongly this candidate draws her. */
    static double weight(Regard regard) {
        if (regard == null || regard.meetings == 0 || regard.hated()) return 1;
        double f = regard.feeling / 100.0;
        return f >= 0 ? 1 + (FONDEST - 1) * f
                : 1 - (1 - COLDEST) * Math.min(1, -f / (-Regard.HATRED / 100.0));
    }

    /** Whether she comes now and to whom; null when she does not (or nobody may draw her yet). */
    public static Pick draw(List<Candidate> candidates, long now, boolean night, boolean rain, RandomGenerator random) {
        List<Candidate> open = candidates.stream()
                .filter(c -> c.regard() == null || c.regard().notBefore == Long.MIN_VALUE || now >= c.regard().notBefore)
                .toList();
        if (open.isEmpty() || random.nextDouble() >= chance(night, rain)) return null;
        double total = 0;
        for (Candidate c : open) total += weight(c.regard());
        double at = random.nextDouble() * total;
        for (Candidate c : open) {
            at -= weight(c.regard());
            if (at < 0) return pick(c);
        }
        return pick(open.get(open.size() - 1));
    }

    private static Pick pick(Candidate c) {
        Regard r = c.regard();
        if (r == null || !r.hated()) return new Pick(c.player(), Kind.MEETING);
        return new Pick(c.player(), r.expulsions > 0 ? Kind.CONFRONT : Kind.HOSTILE);
    }
}
