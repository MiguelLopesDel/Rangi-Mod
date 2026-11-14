package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.Targeting;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Authority of Persistence: whatever temporary thing already holds a target lasts forever. It
 * cannot create anything, only prolong what exists: potion effects (slowness, regeneration...),
 * burning, being frozen, and Rangi's own timed workings (an Exclusion, a Division, a Black Hole).
 * R gives all of that a normal end again.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Persistence {
    private static final double RANGE = 64.0;
    private static final String FIRE = "rangi:persist_fire", FROST = "rangi:persist_frost";
    /** Entities kept burning / frozen (loaded ones; the flag is saved on them). */
    private static final Set<UUID> BURNING = ConcurrentHashMap.newKeySet(), FROZEN = ConcurrentHashMap.newKeySet();

    private Persistence() {
    }

    /** V: what holds the target (yourself, aiming at nothing) becomes permanent. */
    public static void use(ServerPlayer player) {
        apply(player, true);
    }

    /** R: give it all an end again. */
    public static void release(ServerPlayer player) {
        apply(player, false);
    }

    private static void apply(ServerPlayer player, boolean forever) {
        ServerLevel level = player.serverLevel();
        LivingEntity aimed = Targeting.creature(player, RANGE);
        Vec3 aim = Targeting.point(player, RANGE);
        LivingEntity target = aimed != null ? aimed : player;
        List<Component> what = persist(level, target, aimed, aim, forever);
        if (what.isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.message.persistence_nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        Component list = what.stream().reduce((a, b) -> a.copy().append(", ").append(b)).orElseThrow();
        player.displayClientMessage(Component.translatable(forever ? "rangi.message.persistence_on" : "rangi.message.persistence_off",
                target.getDisplayName(), list).withStyle(ChatFormatting.DARK_AQUA), true);
        level.playSound(null, target.getX(), target.getY(), target.getZ(), forever ? SoundEvents.RESPAWN_ANCHOR_CHARGE : SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(),
                SoundSource.PLAYERS, 0.8F, 1.2F);
    }

    /** Prolongs (or ends again) everything temporary on the target; returns what it touched. */
    static List<Component> persist(ServerLevel level, LivingEntity target, LivingEntity aimed, Vec3 aim, boolean forever) {
        List<Component> what = new ArrayList<>();
        for (MobEffectInstance e : List.copyOf(target.getActiveEffects())) {
            if (forever == e.isInfiniteDuration()) {
                continue;
            }
            int duration = forever ? MobEffectInstance.INFINITE_DURATION : 30 * 20;
            target.removeEffect(e.getEffect());
            target.addEffect(new MobEffectInstance(e.getEffect(), duration, e.getAmplifier(), e.isAmbient(), e.isVisible(), e.showIcon()));
            what.add(e.getEffect().getDisplayName());
        }
        if (forever ? target.getRemainingFireTicks() > 0 : BURNING.contains(target.getUUID())) {
            mark(target, FIRE, BURNING, forever);
            what.add(Component.translatable("rangi.persistence.fire"));
        }
        if (forever ? target.getTicksFrozen() > 0 : FROZEN.contains(target.getUUID())) {
            mark(target, FROST, FROZEN, forever);
            what.add(Component.translatable("rangi.persistence.frost"));
        }
        if (Exclusion.prolong(target, forever)) {
            what.add(Component.translatable("rangi.ability.exclusion"));
        }
        if (Division.prolong(level, aimed, aim, forever)) {
            what.add(Component.translatable("rangi.ability.division"));
        }
        if (BlackHoles.prolong(level, aim, forever)) {
            what.add(Component.translatable("rangi.ability.black_hole"));
        }
        return what;
    }

    private static void mark(Entity e, String tag, Set<UUID> set, boolean on) {
        if (on) {
            e.getPersistentData().putBoolean(tag, true);
            set.add(e.getUUID());
        } else {
            e.getPersistentData().remove(tag);
            set.remove(e.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        for (UUID id : BURNING) {
            Entity e = level.getEntity(id);
            if (e != null && e.isAlive() && e.getRemainingFireTicks() < 40) {
                e.setRemainingFireTicks(60); // water puts the flames out for a moment; they come back
            }
        }
        for (UUID id : FROZEN) {
            Entity e = level.getEntity(id);
            if (e != null && e.isAlive()) {
                e.setTicksFrozen(Math.max(e.getTicksFrozen(), e.getTicksRequiredToFreeze() + 2));
            }
        }
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        Entity e = event.getEntity();
        if (e.getPersistentData().getBoolean(FIRE)) {
            BURNING.add(e.getUUID());
        }
        if (e.getPersistentData().getBoolean(FROST)) {
            FROZEN.add(e.getUUID());
        }
    }

    /** The world closing: nothing of this one carries into the next opened (kept on the creatures themselves, read back as they load). */
    @SubscribeEvent
    public static void stopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        BURNING.clear(); FROZEN.clear();
    }
}
