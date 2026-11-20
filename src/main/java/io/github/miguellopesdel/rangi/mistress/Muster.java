package io.github.miguellopesdel.rangi.mistress;

/**
 * How many of her arms a fight calls for: as few as do it quickly. Each foe asks for a share of an arm by how much
 * life it has: a small thing a fifth of one (an arm kills it at a blow and goes on to the next), a strong one an arm
 * for every hundred, and past a thousand more slowly, until a foe of a million or more asks for all of them.
 */
final class Muster {
    /** The fewest arms she brings out at all. */
    static final int FEWEST = 6;

    private Muster() {
    }

    /** The share of arms one foe with so much life asks for. */
    static double need(double health) {
        if (health <= 1000) return Math.max(0.2, health / 100);
        return 10 * Math.pow(health / 1000, 0.6);
    }

    /** How many arms, of {@code all}, foes asking for so much together call for. */
    static int arms(double asked, int all) {
        return (int) Math.max(Math.min(FEWEST, all), Math.min(all, Math.ceil(asked)));
    }
}
