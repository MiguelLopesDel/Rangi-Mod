package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * A new world on this client (another dimension, or the same one after death elsewhere): what was going on in the
 * sky and the land of the one left stays there. Done as the world is made, before anything the server tells
 * about the new one arrives (a check once a tick would come after, and throw that away too).
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientWorldChange {
    private ClientWorldChange() {
    }

    /**
     * Leaving a server: it forgets the shapes chosen for digging and building (they start at the first again), so
     * this side does too, or it would outline one shape while the hands dig or build another.
     */
    @SubscribeEvent
    public static void loggingOut(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        ClientExcavate.reset();
        ClientBuild.reset();
    }

    @SubscribeEvent
    public static void loaded(LevelEvent.Load event) {
        if (!event.getLevel().isClientSide()) return;
        ClientFirmament.forget();
        ClientBlasts.forget();
        ClientImpacts.forget();
        FistGrip.forget();
        io.github.miguellopesdel.rangi.entity.ScanState.forget();
    }
}
