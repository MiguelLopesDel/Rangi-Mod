package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Inside one's own shut dome nothing moves one, and some things pull or push a player from the player's own
 * client (a creature's ticking that sets the player going toward it, between one tick of the player's and the
 * next), where the server never sees it. So: how the player was moving when their own tick ended is how they
 * are moving when the next one begins; whatever else set them going in between is undone. One's own powers
 * that move one between ticks say so ({@link #mine}).
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientDomeStill {
    private static Vec3 kept;
    private static Player keptFor;

    private ClientDomeStill() {
    }

    /** One's own doing: the player is moving so now, as they themselves made them. */
    public static void mine(Player player) {
        if (player == keptFor) kept = player.getDeltaMovement();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void tick(TickEvent.PlayerTickEvent event) {
        Player player = event.player;
        if (!player.level().isClientSide || player != Minecraft.getInstance().player) return;
        if (event.phase == TickEvent.Phase.START) {
            if (player == keptFor && kept != null && ClientLegion.ownShut() && !player.getDeltaMovement().equals(kept))
                player.setDeltaMovement(kept);
            return;
        }
        keptFor = player;
        kept = player.getDeltaMovement();
    }
}
