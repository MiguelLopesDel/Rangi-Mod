package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.Grasp;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import net.minecraft.client.Minecraft;

/** What this client knows of its own player's hand: whether it holds something, and the fate chosen for it. */
public final class ClientGrasp {
    private static int held = -1, fate;
    private static boolean present;
    private static Object world;

    private ClientGrasp() {
    }

    private static void sync() {
        Object current = Minecraft.getInstance().level;
        if (world != current) {
            world = current;
            held = -1;
            present = false;
        }
    }

    /** Every legion packet passes here; only the own player's hand is kept. */
    public static void accept(LegionPacket packet) {
        sync();
        var mc = Minecraft.getInstance();
        if (mc.player == null || packet.owner() != Grasp.key(mc.player.getId())) return;
        if (!packet.present()) {
            held = -1;
            present = false;
            return;
        }
        present = true;
        fate = packet.behavior();
        held = packet.captives().length > 0 ? packet.captives()[0] : -1;
    }

    /** Whether one's own hand is out at all (reaching for something, or holding it). */
    public static boolean ownBusy() {
        sync();
        return present;
    }

    public static boolean ownHolding() {
        sync();
        return held >= 0;
    }

    public static int fate() {
        return fate;
    }
}
