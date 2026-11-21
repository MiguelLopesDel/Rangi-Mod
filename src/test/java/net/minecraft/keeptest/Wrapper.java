package net.minecraft.keeptest;

/** Stands for one of the game's own methods that a mod may go through. */
public final class Wrapper {
    public static boolean ask() {
        return io.github.miguellopesdel.rangi.keep.Keep.foreignCallerForTest("guarded.Thing");
    }

    private Wrapper() {
    }
}
