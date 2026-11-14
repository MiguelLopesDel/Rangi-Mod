package io.github.miguellopesdel.rangi.client;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.common.MinecraftForge;

/**
 * The view shaken by heavy blows near it: each adds to a "trauma" (more, the heavier and nearer the
 * blow), which wears off quickly; the view turns and rolls about by the square of it, so a light
 * blow is a twitch and a heavy one a jolt.
 */
public final class ClientShake {
    private static float trauma;
    private static long last;
    private static boolean listening;

    private ClientShake() {
    }

    /** A blow of this weight here: the nearer the eye, the more it shakes (nothing past fifty blocks). */
    /** A shaking felt wherever one is (the ground itself, far from what caused it): so much of it, at once. */
    public static void tremble(float power) {
        listen();
        trauma = Math.min(1, trauma + Math.max(0, power));
    }

    public static void kick(Vec3 at, float power) {
        listen();
        var mc = Minecraft.getInstance();
        if (mc.gameRenderer == null) return;
        double d = at.distanceTo(mc.gameRenderer.getMainCamera().getPosition());
        float near = (float) Mth.clamp(1 - (d - 8) / 42, 0, 1);
        trauma = Math.min(1, trauma + power * near * 0.7F);
    }

    private static void listen() {
        if (listening) return;
        listening = true;
        MinecraftForge.EVENT_BUS.addListener(ClientShake::angles);
    }

    private static void angles(ViewportEvent.ComputeCameraAngles event) {
        long now = Util.getMillis();
        float dt = last == 0 ? 0 : Math.min(100, now - last);
        last = now;
        trauma = Math.max(0, trauma - dt * 0.0016F);
        if (trauma <= 0) return;
        float s = trauma * trauma;
        double t = now * 0.001;
        event.setYaw(event.getYaw() + (float) (s * 3.0 * wave(t * 29)));
        event.setPitch(event.getPitch() + (float) (s * 3.0 * wave(t * 31 + 7)));
        event.setRoll(event.getRoll() + (float) (s * 4.0 * wave(t * 23 + 13)));
    }

    /** A smooth, unrepeating wobble between -1 and 1. */
    private static double wave(double x) {
        return Math.sin(x) * 0.6 + Math.sin(x * 2.3 + 1.3) * 0.4;
    }
}
