package io.github.miguellopesdel.rangi.entity;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.registry.ModDamageTypes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Loot of creatures erased by the Cosmic Eye goes into the eye instead of the world: it is
 * merged into full stacks and handed to the caster when the eye closes. Mass kills would
 * otherwise pile up hundreds of item and XP entities and tank TPS/FPS.
 * Players killed by the eye keep dropping their inventory normally.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CosmicEyeDrops {
    private CosmicEyeDrops() {
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDrops(LivingDropsEvent event) {
        CosmicEyeEntity eye = collectingEye(event.getEntity(), event.getSource());
        if (eye == null) {
            return;
        }
        for (ItemEntity drop : event.getDrops()) {
            eye.collect(drop.getItem());
        }
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onExperience(LivingExperienceDropEvent event) {
        CosmicEyeEntity eye = collectingEye(event.getEntity(), event.getEntity().getLastDamageSource());
        if (eye == null) {
            return;
        }
        eye.collectExperience(event.getDroppedExperience());
        event.setCanceled(true);
    }

    private static CosmicEyeEntity collectingEye(LivingEntity victim, DamageSource source) {
        if (victim instanceof Player || source == null || !source.is(ModDamageTypes.COSMIC_EYE)) {
            return null;
        }
        return source.getDirectEntity() instanceof CosmicEyeEntity eye && !eye.hasDelivered() ? eye : null;
    }

    /** The game closing: open eyes hand over what they collected before the world is saved. */
    @SubscribeEvent
    public static void stopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        CosmicEyeEntity.handOverAll();
    }
}
