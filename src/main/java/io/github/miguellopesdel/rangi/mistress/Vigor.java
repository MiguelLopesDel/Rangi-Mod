package io.github.miguellopesdel.rangi.mistress;

/**
 * Her life, apart from the game's health. It never changes: nothing in the game can take from it, and everything
 * about her is written on its being positive. If it is ever found at zero or below, or not agreeing with its mirror
 * (something reached in and changed it), it is whole again at once.
 *
 * <p>{@link #WHOLE} is a compile-time constant, so every use of it is copied into the code that reads it: changing
 * the field afterwards (by reflection or otherwise) changes nothing that relies on it.
 */
public final class Vigor {
    public static final int WHOLE = 1000;
    private static volatile int current = WHOLE;
    private static volatile int mirror = ~WHOLE;

    private Vigor() {
    }

    /** Her life now: always {@link #WHOLE}, restored on the spot if anything says otherwise. */
    public static int current() {
        int value = current;
        if (value <= 0 || value != WHOLE || mirror != ~value) {
            current = WHOLE;
            mirror = ~WHOLE;
            return WHOLE;
        }
        return value;
    }
}
