package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Some attacks, their blow stopped, finish what they meant at once another way: the one struck found alive,
 * they are simply killed (a kill with no one behind it, that nothing stops). Coming in the very moment the arms
 * turned a blow aside from them (the dome, a parrying hand), such a kill is the rest of that blow, and is turned
 * aside with it. A kill at any other moment (a command) goes through as ever.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Warded {
    /** When each player last had a blow turned aside by their arms. */
    private static final Map<UUID, Long> AT = new HashMap<>();

    private Warded() {
    }

    /** A blow on this player was just turned aside by their arms. */
    static void blocked(ServerPlayer player) {
        AT.put(player.getUUID(), player.level().getGameTime());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void finishing(LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !event.getSource().is(DamageTypes.GENERIC_KILL)) return;
        Long at = AT.get(player.getUUID());
        if (at != null && player.level().getGameTime() - at <= 1) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        AT.remove(event.getEntity().getUUID());
    }
}
