package io.github.miguellopesdel.rangi.mistress;

/** How she behaves beside her owner. */
public enum MistressMode {
    /** Follows and never strikes. */
    PASSIVE,
    /** Strikes only what threatens her owner or her. */
    DEFENSIVE,
    /** Kills every living thing about her, players too, all but her owner (and what is theirs). */
    AGGRESSIVE;

    public static MistressMode byId(int id) {
        MistressMode[] all = values();
        return all[Math.floorMod(id, all.length)];
    }

    public MistressMode next() {
        return byId(ordinal() + 1);
    }

    public String key() {
        return "rangi.mistress.mode." + name().toLowerCase(java.util.Locale.ROOT);
    }
}
