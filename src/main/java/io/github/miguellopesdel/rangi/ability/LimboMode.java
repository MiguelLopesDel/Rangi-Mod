package io.github.miguellopesdel.rangi.ability;

/** What the Limbo ability does with V (picked on the variant wheel). */
public enum LimboMode {
    /** Enter your Limbo, or go back to where you came from. */
    CROSS,
    /** Cross taking your own along: pets, what you lead or ride, and players crouching beside you. */
    ENTOURAGE,
    /** Cross, and come out where your steps in the Limbo lead (16 blocks of world for each one there). */
    SHORTCUT,
    /** From the Limbo: open a way into any dimension. */
    PORTAL,
    /** Throw the creature or player you aim at into the Limbo, far from your home. */
    EXILE,
    /** Tear the world open for a while: whatever passes through falls into the Limbo. */
    RIFT,
    /** Take a whole region out of the world and keep it in the Limbo. */
    ARCHIVE,
    /** Bring the last region you kept back into the world, where you aim. */
    MANIFEST,
    /** A fail-safe: a death outside the Limbo pulls you into it instead (every five minutes). */
    REFUGE;

    public static LimboMode byId(int id) {
        return id >= 0 && id < values().length ? values()[id] : CROSS;
    }
}
