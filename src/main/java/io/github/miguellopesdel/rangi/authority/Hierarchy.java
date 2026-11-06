package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.Targeting;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.entity.PartEntity;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Authority of Hierarchy: between two chosen entities, one is set below the other. The inferior
 * cannot harm the superior in any way; the superior strikes it normally. Only between those two:
 * neither one's standing with the rest of the world changes.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Hierarchy {
    private static final double RANGE = 64.0;

    public record Rank(UUID owner, UUID inferior, UUID superior) {
    }

    private static final List<Rank> RANKS = new CopyOnWriteArrayList<>();
    /** The first entity marked (the inferior), waiting for the second (by owner). */
    private static final Map<UUID, UUID> PENDING = new HashMap<>();

    private Hierarchy() {
    }

    public static void rank(UUID owner, Entity inferior, Entity superior) {
        RANKS.removeIf(r -> r.inferior().equals(inferior.getUUID()) && r.superior().equals(superior.getUUID()));
        RANKS.add(new Rank(owner, inferior.getUUID(), superior.getUUID()));
    }

    public static boolean below(Entity attacker, Entity victim) {
        for (Rank r : RANKS) {
            if (r.inferior().equals(attacker.getUUID()) && r.superior().equals(victim.getUUID())) {
                return true;
            }
        }
        return false;
    }

    /** V: mark the inferior, then the superior (aiming at nothing picks yourself). */
    public static void use(ServerPlayer player) {
        LivingEntity aimed = Targeting.creature(player, RANGE);
        Entity chosen = aimed != null ? aimed : player;
        UUID first = PENDING.remove(player.getUUID());
        if (first == null) {
            PENDING.put(player.getUUID(), chosen.getUUID());
            player.displayClientMessage(Component.translatable("rangi.message.hierarchy_inferior", chosen.getDisplayName())
                    .withStyle(ChatFormatting.YELLOW), true);
            return;
        }
        Entity inferior = player.serverLevel().getEntity(first);
        if (inferior == null || inferior.getUUID().equals(chosen.getUUID())) {
            player.displayClientMessage(Component.translatable("rangi.message.hierarchy_cancel").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        rank(player.getUUID(), inferior, chosen);
        player.serverLevel().playSound(null, chosen.getX(), chosen.getY(), chosen.getZ(), SoundEvents.BELL_BLOCK, SoundSource.PLAYERS, 1.0F, 0.7F);
        player.displayClientMessage(Component.translatable("rangi.message.hierarchy_set", inferior.getDisplayName(), chosen.getDisplayName())
                .withStyle(ChatFormatting.YELLOW), true);
    }

    /** R: every hierarchy you set is undone. */
    public static void clear(ServerPlayer player) {
        PENDING.remove(player.getUUID());
        int before = RANKS.size();
        RANKS.removeIf(r -> r.owner().equals(player.getUUID()));
        player.displayClientMessage(Component.translatable("rangi.message.hierarchy_cleared", before - RANKS.size())
                .withStyle(ChatFormatting.GRAY), true);
    }

    /** Every rank this owner set falls (its power is gone). */
    public static void forget(UUID owner) {
        PENDING.remove(owner);
        RANKS.removeIf(r -> r.owner().equals(owner));
    }

    static void clearAll() {
        RANKS.clear();
        PENDING.clear();
    }

    /** The inferior's blows (any of them: melee, arrows, spells) never reach the superior. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(LivingAttackEvent event) {
        Entity attacker = event.getSource().getEntity();
        if (attacker instanceof PartEntity<?> part) {
            attacker = part.getParent();
        }
        if (attacker != null && !event.getEntity().level().isClientSide() && below(attacker, event.getEntity())) {
            event.setCanceled(true);
        }
    }
}
