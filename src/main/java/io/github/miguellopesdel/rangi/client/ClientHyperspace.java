package io.github.miguellopesdel.rangi.client;

import net.minecraft.Util;

/**
 * The client's side of crossing a rift: the server says a change of world is coming through one,
 * and for that change no loading screen is shown, so the crossing is a single step.
 */
public final class ClientHyperspace {
    /** The notice holds this long, should the change of world come late. */
    private static final long WINDOW_MS = 5000;
    private static long until;

    private ClientHyperspace() {
    }

    public static void expectSeamless() {
        until = Util.getMillis() + WINDOW_MS;
        ClientFirmament.crossing();
    }

    public static boolean seamless() {
        return Util.getMillis() < until;
    }

    public static void done() {
        until = 0;
    }
}
