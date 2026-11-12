package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.Prospect;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import net.minecraft.client.Minecraft;

/** What this client knows of its own player's prospecting hand: whether it is at work, and what was chosen for it (on the wheel). */
public final class ClientProspect {
    private static boolean active;
    private static int chosen;
    private static Object world;

    private ClientProspect() {
    }

    private static void sync() {
        Object current = Minecraft.getInstance().level;
        if (world != current) {
            world = current;
            active = false;
        }
    }

    /** Every legion packet passes here; only the own player's prospecting hand is kept. */
    public static void accept(LegionPacket packet) {
        sync();
        var mc = Minecraft.getInstance();
        if (mc.player == null || packet.owner() != Prospect.key(mc.player.getId())) return;
        active = packet.present();
        if (active) chosen = packet.behavior();
    }

    public static boolean ownActive() {
        sync();
        return active;
    }

    public static int chosen() {
        return chosen;
    }
}
