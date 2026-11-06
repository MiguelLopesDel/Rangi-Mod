package io.github.miguellopesdel.rangi.heart;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.registry.ModDamageTypes;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import io.github.miguellopesdel.rangi.ability.HeartMode;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.mixin.LivingEntityInvoker;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * Heart ability. When Rangi takes damage while carrying bonds:
 * <ul>
 *   <li>at least one bearer belongs to Rangi (pet, summon...): the damage is ignored,
 *       normal or superior;</li>
 *   <li>otherwise the damage is transferred to the bearers (wild creatures, players):
 *       {@link HeartMode#DIVIDE} splits it equally, {@link HeartMode#SINGLE} sends all of it
 *       to the healthiest bearer (excess damage is absorbed). Superior damage arrives as
 *       superior (ignores the bearer's armour).</li>
 * </ul>
 * The hit is stopped before it lands (no knockback, no flash); transfers follow vanilla's
 * hurt invulnerability, so lava or fire do not transfer 20 hits a second.
 * The transferred damage hurts the bearer's body, never the heart itself. Bearers that are
 * unloaded or offline receive it when they come back. The Cosmic Eye's damage is never
 * redirected (it stays absolute).
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HeartEvents {
    private static final java.util.Map<LivingAttackEvent, Boolean> ABSORBED =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /** A transferred blow stays cancelled even if the transfer kills the last bearer. */
    public static boolean absorbed(LivingAttackEvent event) {
        return ABSORBED.remove(event) != null;
    }

    private HeartEvents() {
    }

    /**
     * Everything happens on the attack event, before the hit lands, so Rangi never takes it:
     * no knockback, no red flash, no hurt sound. A bearer of his own shields him; otherwise
     * the damage goes to the bearers, applying vanilla's own hurt invulnerability (the same
     * invulnerableTime / lastHurt fields) so they take exactly what he would have taken.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !isRedirectable(event.getSource())) {
            return;
        }
        DamageSource source = event.getSource();
        if (!guarded(player)) {
            return;
        }
        List<HeartBond> bonds = HeartRegistry.get(player.server).bondsOf(player.getUUID());
        if (bonds.isEmpty() || event.getAmount() <= 0.0F) {
            return;
        }
        // Cases where vanilla would not hurt him anyway: leave them to vanilla (shield included)
        if (player.isInvulnerableTo(source) || player.isDeadOrDying()
                || (source.is(DamageTypeTags.IS_FIRE) && player.hasEffect(MobEffects.FIRE_RESISTANCE))
                || player.isDamageSourceBlocked(source)) {
            return;
        }
        event.setCanceled(true);
        if (source.is(ModDamageTypes.OUT_OF_TIME)) ABSORBED.put(event, true);
        if (bonds.stream().anyMatch(b -> b.owned)) {
            shieldEffect(player);
            return;
        }
        float amount = event.getAmount();
        LivingEntityInvoker internals = (LivingEntityInvoker) player;
        if (player.invulnerableTime > 10 && !source.is(DamageTypeTags.BYPASSES_COOLDOWN)) {
            float previous = internals.rangi$getLastHurt();
            if (amount <= previous) {
                return;
            }
            internals.rangi$setLastHurt(amount);
            amount -= previous;
        } else {
            internals.rangi$setLastHurt(amount);
            player.invulnerableTime = 20;
        }
        transfer(player, source, amount, bonds);
    }

    /**
     * Damage that reached a player without the attack event (a direct health write). Same
     * rules as {@link #onAttack}: a bearer of his own shields him, otherwise the bearers take it.
     * Returns true when the heart took it.
     */
    public static boolean absorbDirect(ServerPlayer player, float amount) {
        if (!guarded(player)) {
            return false;
        }
        List<HeartBond> bonds = HeartRegistry.get(player.server).bondsOf(player.getUUID());
        if (bonds.isEmpty()) {
            return false;
        }
        if (bonds.stream().anyMatch(b -> b.owned)) {
            shieldEffect(player);
            return true;
        }
        transfer(player, player.damageSources().generic(), amount, bonds);
        return true;
    }

    /**
     * A death that did not come through damage the heart let pass (a mod calling die() itself):
     * with bearers, it does not happen. The eye's absolute damage still kills.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onGuardedDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !isRedirectable(event.getSource()) || HeartGuard.inAbsolute()
                || !guarded(player)) {
            return;
        }
        List<HeartBond> bonds = HeartRegistry.get(player.server).bondsOf(player.getUUID());
        if (bonds.isEmpty()) {
            return;
        }
        event.setCanceled(true);
        if (player.getHealth() <= 0.0F) {
            // The killing blow already landed somehow: the bearers take a full life's worth instead.
            absorbDirect(player, player.getMaxHealth());
            HeartGuard.absolute(() -> player.setHealth(1.0F));
        } else {
            shieldEffect(player);
        }
    }

    /** Captures whether the Heart can take a blow before a transfer consumes its last bearer. */
    public static boolean protects(ServerPlayer player) {
        return guarded(player) && !HeartRegistry.get(player.server).bondsOf(player.getUUID()).isEmpty();
    }

    /**
     * Only one who holds the Heart is guarded by the hearts it planted: with the power gone they
     * lie dormant in their bearers (and wake again if it comes back).
     */
    private static boolean guarded(ServerPlayer player) {
        return io.github.miguellopesdel.rangi.ability.RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.HEART);
    }

    /** The eye stays absolute, and transferred damage is never transferred again. */
    private static boolean isRedirectable(DamageSource source) {
        return !source.is(ModDamageTypes.ABSOLUTE)
                && !source.is(Hearts.TRANSFER) && !source.is(Hearts.TRANSFER_SUPERIOR);
    }

    private static void transfer(ServerPlayer owner, DamageSource source, float amount, List<HeartBond> bonds) {
        boolean superior = source.is(Hearts.SUPERIOR) || source.is(ModDamageTypes.OUT_OF_TIME);
        HeartRegistry registry = HeartRegistry.get(owner.server);
        if (RangiPowers.heartMode(owner) == HeartMode.SINGLE) {
            // Everything to the healthiest loaded bearer; if none is loaded, it waits on one
            LivingEntity best = null;
            for (HeartBond bond : bonds) {
                LivingEntity bearer = Hearts.find(owner.server, bond);
                if (bearer != null && bearer.isAlive() && (best == null || bearer.getHealth() > best.getHealth())) {
                    best = bearer;
                }
            }
            if (best != null) {
                hurtBearer(owner.server, best, owner, superior, amount);
            } else {
                bonds.get(0).pending += amount;
                registry.setDirty();
                HeartLocator.summon(owner.server, bonds.get(0));
            }
        } else {
            float share = amount / bonds.size();
            for (HeartBond bond : bonds) {
                LivingEntity bearer = Hearts.find(owner.server, bond);
                if (bearer != null && bearer.isAlive()) {
                    hurtBearer(owner.server, bearer, owner, superior, share);
                } else {
                    bond.pending += share;
                    registry.setDirty();
                    HeartLocator.summon(owner.server, bond);
                }
            }
        }
        transferEffect(owner);
    }

    private static void hurtBearer(MinecraftServer server, LivingEntity bearer, Entity owner, boolean superior, float amount) {
        ServerLevel level = (ServerLevel) bearer.level();
        DamageSource source = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(superior ? Hearts.TRANSFER_SUPERIOR : Hearts.TRANSFER), null, owner);
        bearer.invulnerableTime = 0;
        bearer.hurt(source, amount);
        // The purple mark is only shown to the heart's owner
        if (owner instanceof ServerPlayer viewer && viewer.level() == level) {
            var c = bearer.getBoundingBox().getCenter();
            level.sendParticles(viewer, new DustParticleOptions(Hearts.PURPLE, 1.0F), true, c.x, c.y, c.z, 12, 0.3, 0.4, 0.3, 0.0);
            viewer.connection.send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.AMETHYST_CLUSTER_BREAK),
                    SoundSource.PLAYERS, bearer.getX(), bearer.getY(), bearer.getZ(), 0.8F, 0.7F, level.random.nextLong()));
        }
    }

    /** Last tick the shield effect played, per player (lava/fire hit every tick). */
    private static final java.util.Map<java.util.UUID, Integer> LAST_SHIELD_FX = new java.util.HashMap<>();

    private static void shieldEffect(ServerPlayer player) {
        Integer last = LAST_SHIELD_FX.get(player.getUUID());
        if (last != null && player.tickCount - last >= 0 && player.tickCount - last < 10) {
            return;
        }
        LAST_SHIELD_FX.put(player.getUUID(), player.tickCount);
        ServerLevel level = player.serverLevel();
        var c = player.getBoundingBox().getCenter();
        level.sendParticles(player, new DustParticleOptions(Hearts.PURPLE, 0.9F), true, c.x, c.y, c.z, 10, 0.45, 0.6, 0.45, 0.0);
        player.playNotifySound(SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8F, 1.6F);
    }

    private static void transferEffect(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        var c = player.getBoundingBox().getCenter();
        level.sendParticles(player, ParticleTypes.REVERSE_PORTAL, true, c.x, c.y, c.z, 12, 0.3, 0.5, 0.3, 0.02);
    }

    // ------------------------------------------------------------------ bearer lifecycle

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide() || entity instanceof Player || !Hearts.isBearer(entity)) {
            return;
        }
        breakBond(entity, "rangi.message.heart_lost");
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        Entity entity = event.getEntity();
        if (!entity.level().isClientSide() && !(entity instanceof Player) && entity.getServer() != null
                && entity.getRemovalReason() == Entity.RemovalReason.UNLOADED_TO_CHUNK && Hearts.isBearer(entity)) {
            HeartRegistry registry = HeartRegistry.get(entity.getServer());
            HeartBond bond = registry.bond(entity.getUUID());
            if (bond != null) {
                HeartLocator.remember(registry, bond, entity); // where to summon it from later
            }
            return;
        }
        if (entity.level().isClientSide() || entity instanceof Player || entity.getRemovalReason() != Entity.RemovalReason.DISCARDED
                || !Hearts.isBearer(entity)) {
            return;
        }
        breakBond(entity, "rangi.message.heart_lost");
    }

    private static void breakBond(Entity entity, String messageKey) {
        MinecraftServer server = entity.getServer();
        if (server == null) {
            return;
        }
        HeartBond bond = HeartRegistry.get(server).remove(entity.getUUID());
        Hearts.unmark(entity);
        if (bond != null) {
            Hearts.syncHeart(entity, null, bond.owner);
        }
        ServerPlayer owner = bond != null ? server.getPlayerList().getPlayer(bond.owner) : null;
        if (owner != null) {
            owner.displayClientMessage(Component.translatable(messageKey, entity.getDisplayName()).withStyle(ChatFormatting.DARK_PURPLE), false);
            Hearts.sendState(owner);
        }
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (entity.level().isClientSide() || !Hearts.isBearer(entity) || entity.getServer() == null) {
            return;
        }
        HeartBond bond = HeartRegistry.get(entity.getServer()).bond(entity.getUUID());
        if (bond != null) {
            HeartLocator.remember(HeartRegistry.get(entity.getServer()), bond, entity);
        }
    }

    /** Pending damage reaches bearers once they are loaded/online again. */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 20 != 0) {
            return;
        }
        MinecraftServer server = event.getServer();
        HeartRegistry registry = HeartRegistry.get(server);
        for (HeartBond bond : List.copyOf(registry.all())) {
            if (bond.pending <= 0.0F) {
                continue;
            }
            LivingEntity bearer = Hearts.find(server, bond);
            if (bearer == null) {
                HeartLocator.summon(server, bond); // keeps the ticket alive until the bearer is in
                continue;
            }
            HeartLocator.remember(registry, bond, bearer);
            if (bearer.isAlive()) {
                float amount = bond.pending;
                bond.pending = 0.0F;
                registry.setDirty();
                hurtBearer(server, bearer, server.getPlayerList().getPlayer(bond.owner), true, amount);
            }
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Hearts.sendState(player);
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && Hearts.isBearer(event.getTarget())) {
            HeartBond bond = HeartRegistry.get(viewer.server).bond(event.getTarget().getUUID());
            if (bond != null && bond.owner.equals(viewer.getUUID())) {
                io.github.miguellopesdel.rangi.network.RangiNetwork.CHANNEL.send(
                        net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> viewer),
                        new io.github.miguellopesdel.rangi.network.HeartSyncPacket(event.getTarget().getId(), bond.heart, bond.maxHeart, false));
            }
        }
    }
}
