package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.network.LegionPacket;
import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.Map;

/** What this client knows of its own player's hands: which are out, what each holds, and the fate chosen for them. */
public final class ClientGrasp {
    /** Each of one's own hands out (by the number it is known by), and what it holds (-1 nothing). */
    private static final Map<Integer, Integer> HELD = new HashMap<>();
    private static int fate;
    private static Object world;

    private ClientGrasp() {
    }

    private static void sync() {
        Object current = Minecraft.getInstance().level;
        if (world != current) {
            world = current;
            HELD.clear();
        }
    }

    /** Every legion packet passes here; only the own player's hands are kept. */
    public static void accept(LegionPacket packet) {
        sync();
        var mc = Minecraft.getInstance();
        int key = packet.owner();
        if (mc.player == null || !ClientArms.graspKey(key) || ClientArms.ownerOf(key) != mc.player.getId()) return;
        if (!packet.present()) {
            HELD.remove(key);
            return;
        }
        fate = packet.behavior();
        HELD.put(key, packet.captives().length > 0 ? packet.captives()[0] : -1);
    }

    /** Whether one's own hands are out at all (reaching for something, or holding it). */
    public static boolean ownBusy() {
        sync();
        return !HELD.isEmpty();
    }

    public static boolean ownHolding() {
        sync();
        for (int id : HELD.values()) if (id >= 0) return true;
        return false;
    }

    /** How many things one's own hands hold. */
    public static int ownCount() {
        sync();
        int n = 0;
        for (int id : HELD.values()) if (id >= 0) n++;
        return n;
    }

    public static int fate() {
        return fate;
    }
}
