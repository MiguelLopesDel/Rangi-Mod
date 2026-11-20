package io.github.miguellopesdel.rangi.mistress;

/** Her animations that can be shown on demand on a client, to see them without waiting for their moment. */
public enum Showing {
    BOW, SCORN, FLICK, YAWN, DRUM, TUCK, UMBRELLA, CARRIED, SIT, SLEEP, SQUINT, SNOWBALL, SCOOP, HURL, COVER, LEAN, FISH, FLOWER, PEBBLES;

    /** How long a held state (sat, asleep, sheltering...) is shown (ticks). */
    public static final int HOLD = 160;

    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
