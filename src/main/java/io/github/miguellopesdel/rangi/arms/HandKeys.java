package io.github.miguellopesdel.rangi.arms;

/**
 * The numbers the hands go by between server and clients. A legion goes by its owner's entity number (0 or more);
 * every other hand by a negative number holding both whose it is and what hand it is: the kind in the low bits,
 * the owner above them. (Each kind once had a range of a million of its own, so two owners whose numbers were a
 * million apart, as they come to be on a server long up, shared their hands' numbers.)
 */
public final class HandKeys {
    public static final int HAND = 0, WARD = 1, PARRY = 2, PROSPECT = 3, UPROOT = 4, DIG = 5, LANDING = 6, ROOTS = 7,
            BUILD = 8, PLATFORM = 9, GESTURES = 10, HARVEST = 11, FETCH = 12, MOUNTAIN_PICK = 13,
            /** The hands that take creatures after the first: this one's slot 1, then on. */
            GRASP_MORE = 14;
    private static final int BITS = 6, KINDS = 1 << BITS, OWNERS = (1 << (31 - BITS)) - 1;

    private HandKeys() {
    }

    /** One owner's hand of a kind. */
    public static int of(int owner, int kind) {
        return -1 - ((owner & OWNERS) << BITS | kind);
    }

    /** One of the hands that take creatures: the first, or one after it. */
    public static int grasp(int owner, int slot) {
        return of(owner, slot == 0 ? HAND : Math.min(KINDS - 1, GRASP_MORE + slot - 1));
    }

    /** Whose a hand is (a legion's number is its owner's). */
    public static int owner(int key) {
        return key >= 0 ? key : (-1 - key) >>> BITS;
    }

    /** What hand it is (-1: a legion). */
    public static int kind(int key) {
        return key >= 0 ? -1 : (-1 - key) & (KINDS - 1);
    }

    /** Whether a hand is one of those that take creatures. */
    public static boolean grasping(int key) {
        int k = kind(key);
        return k == HAND || k >= GRASP_MORE;
    }
}
