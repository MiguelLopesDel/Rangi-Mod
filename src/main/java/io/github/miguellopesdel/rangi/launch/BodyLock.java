package io.github.miguellopesdel.rangi.launch;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.mixin.MobEffectInstanceAccessor;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The user's own body held at one moment of time (Launch, body-lock mode). Whatever it was at that
 * moment it stays: its health (and absorption), its hunger, saturation and exhaustion, its effects
 * with exactly the time each had left. Nothing that happens to it takes: blows land on nothing,
 * healing does not heal, food does not drain, no new effect takes hold, none wears off, none is
 * washed away. V again lets time flow through it again, from where it stood.
 *
 * <p>The moment is kept in the player's data, so it outlasts logging out; dying (only what is
 * absolute can kill it) or losing the power ends it.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class BodyLock {
    private static final String KEY = "rangi:bodyLock";
    /** The moment each locked player is held at (cached from its saved copy). */
    private static final Map<UUID, Moment> HELD = new HashMap<>();

    private BodyLock() {
    }

    /** What the body was at the moment it was held. */
    record Moment(float health, float absorption, int food, float saturation, float exhaustion,
                  Map<MobEffect, MobEffectInstance> effects) {
        static Moment of(Player p) {
            Map<MobEffect, MobEffectInstance> effects = new LinkedHashMap<>();
            for (MobEffectInstance e : p.getActiveEffects()) {
                effects.put(e.getEffect(), new MobEffectInstance(e));
            }
            FoodData food = p.getFoodData();
            return new Moment(p.getHealth(), p.getAbsorptionAmount(), food.getFoodLevel(), food.getSaturationLevel(),
                    food.getExhaustionLevel(), effects);
        }

        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putFloat("health", health);
            tag.putFloat("absorption", absorption);
            tag.putInt("food", food);
            tag.putFloat("saturation", saturation);
            tag.putFloat("exhaustion", exhaustion);
            ListTag list = new ListTag();
            effects.values().forEach(e -> list.add(e.save(new CompoundTag())));
            tag.put("effects", list);
            return tag;
        }

        static Moment load(CompoundTag tag) {
            Map<MobEffect, MobEffectInstance> effects = new LinkedHashMap<>();
            for (Tag t : tag.getList("effects", Tag.TAG_COMPOUND)) {
                MobEffectInstance e = MobEffectInstance.load((CompoundTag) t);
                if (e != null) {
                    effects.put(e.getEffect(), e);
                }
            }
            return new Moment(tag.getFloat("health"), tag.getFloat("absorption"), tag.getInt("food"),
                    tag.getFloat("saturation"), tag.getFloat("exhaustion"), effects);
        }
    }

    /** The moment this player is held at, or null. */
    static Moment moment(Player player) {
        Moment m = HELD.get(player.getUUID());
        if (m == null && player.getPersistentData().contains(KEY)) {
            m = Moment.load(player.getPersistentData().getCompound(KEY));
            HELD.put(player.getUUID(), m);
        }
        return m;
    }

    public static boolean locked(Player player) {
        return moment(player) != null;
    }

    /** Locked, and still holding the power that locks it (the tick lets go of it otherwise). */
    private static boolean held(Player player) {
        return locked(player) && RangiPowers.can(player, RangiAbility.LAUNCH);
    }

    /** Held in time right now, and not being put back by the lock itself: nothing may change its effects. */
    public static boolean frozen(net.minecraft.world.entity.LivingEntity entity) {
        return restoring == 0 && entity instanceof Player p && !p.level().isClientSide() && held(p);
    }

    /**
     * What the lock leaves alone: the arms' clear sight (whoever has the arms sees by night, and nothing darkens
     * their eyes) goes on through it, so a body held in time while it was dark is not held in the dark.
     */
    public static boolean exempt(net.minecraft.world.entity.LivingEntity entity, MobEffect effect) {
        return (effect == net.minecraft.world.effect.MobEffects.NIGHT_VISION || effect == net.minecraft.world.effect.MobEffects.DARKNESS
                || effect == net.minecraft.world.effect.MobEffects.BLINDNESS)
                && entity instanceof Player p && RangiPowers.can(p, RangiAbility.ARMS);
    }

    /** V in body-lock mode: hold the body at this moment, or let time flow through it again. */
    public static void toggle(ServerPlayer player) {
        if (locked(player)) {
            release(player);
            player.displayClientMessage(Component.translatable("rangi.message.body_lock_off").withStyle(ChatFormatting.GRAY), true);
            player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.8F, 1.6F);
            return;
        }
        hold(player);
        player.displayClientMessage(Component.translatable("rangi.message.body_lock_on").withStyle(ChatFormatting.AQUA), true);
        player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 0.8F, 0.6F);
    }

    /** Holds the body at this moment. */
    public static void hold(ServerPlayer player) {
        Moment m = Moment.of(player);
        HELD.put(player.getUUID(), m);
        player.getPersistentData().put(KEY, m.save());
    }

    /** Lets time flow through the body again, from where it stood. */
    public static void release(Player player) {
        HELD.remove(player.getUUID());
        player.getPersistentData().remove(KEY);
    }

    // ------------------------------------------------------------------ holding it there

    /** Both ends of the player's tick: whatever the tick did to it, it is as it was. */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.player instanceof ServerPlayer player) {
            tick(player, event.phase == TickEvent.Phase.END);
        }
    }

    /** Puts the body back to its moment (tests call it directly). */
    public static void tick(ServerPlayer player, boolean end) {
        Moment m = moment(player);
        if (m == null) {
            return;
        }
        if (!player.isAlive() || !RangiPowers.can(player, RangiAbility.LAUNCH)) {
            release(player);
            return;
        }
        if (player.getHealth() != m.health()) {
            io.github.miguellopesdel.rangi.heart.HeartGuard.absolute(() -> player.setHealth(m.health()));
        }
        if (player.getAbsorptionAmount() != m.absorption()) {
            player.setAbsorptionAmount(m.absorption());
        }
        FoodData food = player.getFoodData();
        food.setFoodLevel(m.food());
        food.setSaturation(m.saturation());
        food.setExhaustion(m.exhaustion());
        holdEffects(player, m, end && player.tickCount % 20 == 0);
    }

    /** Above zero while the lock itself puts effects back or takes strays away (its own guards let it). */
    private static int restoring;

    private static void restoring(Runnable action) {
        restoring++;
        try {
            action.run();
        } finally {
            restoring--;
        }
    }

    /** Every effect it had stays, with the time it had left; any other is gone. */
    private static void holdEffects(ServerPlayer player, Moment m, boolean resend) {
        restoring(() -> holdEffectsInternal(player, m, resend));
    }

    private static void holdEffectsInternal(ServerPlayer player, Moment m, boolean resend) {
        List<MobEffect> stray = new ArrayList<>();
        for (MobEffectInstance e : player.getActiveEffects()) {
            if (!m.effects().containsKey(e.getEffect()) && !exempt(player, e.getEffect())) {
                stray.add(e.getEffect());
            }
        }
        stray.forEach(player::removeEffect);
        for (MobEffectInstance held : m.effects().values()) {
            if (exempt(player, held.getEffect())) continue; // (the arms' sight keeps itself)
            MobEffectInstance now = player.getEffect(held.getEffect());
            if (now == null || now.getAmplifier() != held.getAmplifier()) {
                if (now != null) {
                    player.removeEffect(held.getEffect());
                }
                player.forceAddEffect(new MobEffectInstance(held), null);
                continue;
            }
            if (now.getDuration() != held.getDuration()) {
                ((MobEffectInstanceAccessor) now).rangi$setDuration(held.getDuration());
            }
            if (resend) {
                // the client counts its copy down by itself: show it the time standing still
                player.connection.send(new ClientboundUpdateMobEffectPacket(player.getId(), now));
            }
        }
    }

    // ------------------------------------------------------------------ nothing takes

    /** Blows land on nothing (only what is absolute, like the Cosmic Eye, is let through by its own rules). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(LivingAttackEvent event) {
        if (event.getEntity() instanceof Player p && !p.level().isClientSide() && held(p)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onAttackLast(LivingAttackEvent event) {
        onAttack(event); // a later listener cannot let the blow through again
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onHealLast(LivingHealEvent event) {
        onHeal(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHeal(LivingHealEvent event) {
        if (event.getEntity() instanceof Player p && !p.level().isClientSide() && held(p)) {
            event.setCanceled(true);
        }
    }

    /**
     * Nothing takes hold: no new effect, and no change to one it had (re-applying would alter its
     * strength or time). The tick puts the held ones back itself. Checked first and again last,
     * so a later listener cannot turn the refusal back into an allowance.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEffectApplicable(MobEffectEvent.Applicable event) {
        refuse(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onEffectApplicableLast(MobEffectEvent.Applicable event) {
        refuse(event);
    }

    private static void refuse(MobEffectEvent.Applicable event) {
        if (restoring == 0 && event.getEntity() instanceof Player p && !p.level().isClientSide() && held(p)
                && !exempt(p, event.getEffectInstance().getEffect())) {
            event.setResult(Event.Result.DENY);
        }
    }

    /** None is washed away (milk, cures, other mods), and a later listener cannot undo that. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEffectRemove(MobEffectEvent.Remove event) {
        keep(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onEffectRemoveLast(MobEffectEvent.Remove event) {
        keep(event);
    }

    private static void keep(MobEffectEvent.Remove event) {
        if (restoring == 0 && event.getEntity() instanceof Player p && !p.level().isClientSide() && held(p)
                && (event.getEffect() == null || !exempt(p, event.getEffect()))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        HELD.remove(event.getEntity().getUUID()); // the saved copy brings it back on login
    }
}
