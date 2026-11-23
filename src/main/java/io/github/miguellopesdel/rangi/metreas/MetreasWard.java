package io.github.miguellopesdel.rangi.metreas;

import static io.github.miguellopesdel.rangi.metreas.MetreasNumbers.*;

/**
 * Her own ward, in place of armour: blows up to a size lose almost everything, larger ones lose a share that falls in
 * a straight line with their size, and past a point the share stays where it fell. Kept free of the game's classes so
 * the curve can be tried in plain tests (and matches the damage calculator in tools/).
 */
public final class MetreasWard {
    private MetreasWard() {
    }

    /** The share of a blow of this damage that her ward takes away (0 to 1). */
    public static double reduction(double damage) {
        if (damage <= WARD_FULL_UNTIL) return WARD_FULL;
        double fallen = WARD_FALL_PER_THOUSAND * (Math.min(damage, WARD_FALL_UNTIL) - WARD_FULL_UNTIL) / 1000;
        return Math.max(0, WARD_FULL - fallen);
    }

    /** What is left of a blow of this damage after her ward. */
    public static float after(float damage) {
        return (float) (damage * (1 - reduction(damage)));
    }
}
