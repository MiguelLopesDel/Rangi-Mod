package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * On the debug screen (F3), what great strikes have left going on: the strikes still in progress and where one
 * stands toward the nearest (how hard its blast is here, what part of it one is in), the dust overhead and over
 * the world, the rocks still in the air, and (in a world of one's own, where the server is here) the craters
 * still being dug.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ImpactDebug {
    private ImpactDebug() {
    }

    @SubscribeEvent
    public static void text(CustomizeGuiOverlayEvent.DebugText event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        List<String> lines = new ArrayList<>();
        lines.addAll(ClientBlasts.debug(mc));
        lines.addAll(ClientClimate.debug(mc));
        int rocks = ClientEjecta.flying();
        if (rocks > 0) lines.add("Rocks in the air: " + rocks);
        if (mc.hasSingleplayerServer()) {
            int digging = io.github.miguellopesdel.rangi.firmament.CraterCarver.running();
            if (digging > 0) lines.add("Craters being dug: " + digging);
        }
        if (lines.isEmpty()) return;
        event.getRight().add("");
        event.getRight().add("[Rangi]");
        event.getRight().addAll(lines);
    }
}
