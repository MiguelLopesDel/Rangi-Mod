package io.github.miguellopesdel.rangi.keep;

/** Stands for a kept entity's own class: an override that only passes the call on to the game. */
public final class KeptBody {
    public static boolean remove() {
        return Keep.foreignCallerForTest("guarded.Thing", KeptBody.class.getName());
    }

    private KeptBody() {
    }
}
