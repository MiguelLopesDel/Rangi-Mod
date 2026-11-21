package io.github.miguellopesdel.rangi.keep;

/**
 * Something the game keeps whatever other mods do: nothing but the game itself (or this mod) may take it out
 * of the world, write what it is, or pull it out of the world's collections, until it is let go.
 */
public interface Keepable {
    /** Whether it has been let go, the right way (it may leave the world now). */
    boolean mayLeave();
}
