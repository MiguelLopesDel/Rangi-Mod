package io.github.miguellopesdel.rangi.keep;

/**
 * When a client's world takes a copy out as the game itself does it: applying the server's order to remove it, or
 * making room for a newer copy with the same number. Only then does a kept copy leave a client's world; the
 * removal names the copy, so nothing else taken out on the way is let through with it. Render thread only.
 */
public final class ServerOrders {
    private static final int NONE = Integer.MIN_VALUE;
    private static int scope, removing = NONE;

    private ServerOrders() {
    }

    /** The game's own way of removing a client's copies begins (see mixin.KeepServerOrdersMixin). */
    public static void enter() {
        scope++;
    }

    public static void leave() {
        if (scope > 0) scope--;
    }

    /** The client's world removes the copy with this number now. */
    public static void removing(int id) {
        removing = scope > 0 ? id : NONE;
    }

    public static void removed() {
        removing = NONE;
    }

    /** Whether the copy with this number is being taken out as the game itself does it. */
    public static boolean given(int id) {
        return removing != NONE && removing == id;
    }
}
