package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.ability.Targeting;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Authority of Supremacy: against one chosen entity, the user is absolutely superior in one
 * trait. Speed: always faster than it. Strength: the user's blows on it carry more force than
 * the target's own (its attack, or the hardest blow it has dealt), and ignore its armour,
 * enchantments and resistance. Defence: nothing it does can hurt the user. One trait per entity, locked until the
 * confrontation ends (it dies, leaves, or a minute passes without either touching the other).
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Supremacy {
    public static final int SPEED = 0, STRENGTH = 1, DEFENSE = 2, TRAITS = 3;
    private static final double RANGE = 64.0;
    private static final long CALM_TICKS = 1200;
    private static final UUID SPEED_ID = UUID.fromString("5d0a6c2e-2b1f-4d9a-8c35-7e1f0a6b9c21");

    /** One superiority: who over whom, in what, and when they last fought. */
    public static final class Bond {
        public final UUID user, target;
        public final int trait;
        long lastCombat;
        final Vec3[] trail = new Vec3[2];
        /** The hardest blow the target has dealt during this confrontation. */
        float strongest;

        Bond(UUID user, UUID target, int trait, long now) {
            this.user = user;
            this.target = target;
            this.trait = trait;
            this.lastCombat = now;
        }
    }

    private static final List<Bond> BONDS = new CopyOnWriteArrayList<>();
    /** Pre-armour amount of a hit that must ignore resistance (set in hurt, applied in damage). */
    private static final Map<LivingEntity, Float> RAW = new WeakHashMap<>();

    private Supremacy() {
    }

    public static Bond bond(UUID user, UUID target) {
        for (Bond b : BONDS) {
            if (b.user.equals(user) && b.target.equals(target)) {
                return b;
            }
        }
        return null;
    }

    /** Claims superiority (also used by tests). */
    static void bind(UUID user, LivingEntity target, int trait) {
        BONDS.add(new Bond(user, target.getUUID(), trait, target.level().getGameTime()));
    }

    static void clear() {
        BONDS.clear();
    }

    /** Every superiority this user claimed ends (its power is gone). */
    public static void forget(UUID user) {
        BONDS.removeIf(b -> b.user.equals(user));
    }

    /**
     * The damage source a strike of this attacker on this target is dealt with: superior strength
     * turns it into one no armour, enchantment, resistance, shield or the target's own mitigation
     * may reduce (bosses that cut every blow in their own hurt() let such damage through whole).
     */
    public static net.minecraft.world.damagesource.DamageSource strike(Entity attacker, Entity target,
                                                                      net.minecraft.world.damagesource.DamageSource source) {
        if (attacker.level().isClientSide() || !(target instanceof LivingEntity)) {
            return source;
        }
        Entity resolved = target instanceof net.minecraftforge.entity.PartEntity<?> part ? part.getParent() : target;
        Bond b = bond(attacker.getUUID(), resolved.getUUID());
        if (b == null || b.trait != STRENGTH) {
            return source;
        }
        b.lastCombat = attacker.level().getGameTime();
        return new net.minecraft.world.damagesource.DamageSource(attacker.level().registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE)
                .getHolderOrThrow(io.github.miguellopesdel.rangi.registry.ModDamageTypes.SUPREMACY), attacker, attacker);
    }

    public static void cycleMode(ServerPlayer player) {
        int trait = (RangiPowers.mode(player, RangiAbility.SUPREMACY) + 1) % TRAITS;
        RangiPowers.setMode(player, RangiAbility.SUPREMACY, trait);
        player.displayClientMessage(Component.translatable("rangi.message.supremacy_trait",
                Component.translatable("rangi.supremacy." + trait)).withStyle(ChatFormatting.WHITE), true);
    }

    /** V: claim superiority over the entity under the crosshair in the chosen trait. */
    public static void use(ServerPlayer player) {
        LivingEntity target = Targeting.creature(player, RANGE);
        if (target == null) {
            player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        int trait = RangiPowers.mode(player, RangiAbility.SUPREMACY);
        Bond existing = bond(player.getUUID(), target.getUUID());
        if (existing != null) {
            // The trait is locked until the confrontation ends.
            player.displayClientMessage(Component.translatable("rangi.message.supremacy_locked", target.getDisplayName(),
                    Component.translatable("rangi.supremacy." + existing.trait)).withStyle(ChatFormatting.GRAY), true);
            return;
        }
        bind(player.getUUID(), target, trait);
        player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_POWER_SELECT,
                SoundSource.PLAYERS, 1.0F, 1.2F);
        player.displayClientMessage(Component.translatable("rangi.message.supremacy_on", target.getDisplayName(),
                Component.translatable("rangi.supremacy." + trait)).withStyle(ChatFormatting.WHITE), true);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        var server = event.getServer();
        Map<UUID, Double> needed = new HashMap<>();
        for (Bond b : BONDS) {
            ServerPlayer user = server.getPlayerList().getPlayer(b.user);
            Entity target = user == null ? null : ((ServerLevel) user.level()).getEntity(b.target);
            long now = user == null ? 0 : user.level().getGameTime();
            boolean over = user == null || !(target instanceof LivingEntity alive) || !alive.isAlive()
                    || target.distanceToSqr(user) > 256 * 256 || now - b.lastCombat > CALM_TICKS;
            if (over) {
                BONDS.remove(b);
                if (user != null) {
                    user.displayClientMessage(Component.translatable("rangi.message.supremacy_over").withStyle(ChatFormatting.GRAY), true);
                }
                continue;
            }
            LivingEntity living = (LivingEntity) target;
            if (b.trait == SPEED) {
                // Measured speed of the target (blocks/tick) -> the walking attribute that outruns it.
                b.trail[1] = b.trail[0];
                b.trail[0] = target.position();
                double v = b.trail[1] == null ? 0 : Math.hypot(b.trail[0].x - b.trail[1].x, b.trail[0].z - b.trail[1].z);
                double attr = living.getAttributeValue(Attributes.MOVEMENT_SPEED);
                double want = Math.max(v / 2.16 * 1.35, attr * (living instanceof net.minecraft.world.entity.player.Player ? 1.35 : 0.6));
                needed.merge(b.user, want, Math::max);
            }
        }
        // Apply (or clear) the speed edge for every online user.
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            AttributeInstance speed = p.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed == null) {
                continue;
            }
            Double want = needed.get(p.getUUID());
            AttributeModifier current = speed.getModifier(SPEED_ID);
            if (want == null) {
                if (current != null) {
                    speed.removeModifier(SPEED_ID);
                }
                continue;
            }
            double base = speed.getValue() - (current == null ? 0 : current.getAmount());
            double add = Math.max(0, want - base);
            if (current == null || Math.abs(current.getAmount() - add) > 0.005) {
                speed.removeModifier(SPEED_ID);
                if (add > 0) {
                    speed.addTransientModifier(new AttributeModifier(SPEED_ID, "rangi supremacy", add, AttributeModifier.Operation.ADDITION));
                }
            }
        }
    }

    // ------------------------------------------------------------------ the confrontation

    /** Any blow between the two keeps the confrontation alive; defence makes the target's harmless. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(LivingAttackEvent event) {
        Entity attacker = event.getSource().getEntity();
        LivingEntity victim = event.getEntity();
        if (attacker == null || victim.level().isClientSide()) {
            return;
        }
        Bond mine = bond(attacker.getUUID(), victim.getUUID());
        Bond theirs = bond(victim.getUUID(), attacker.getUUID());
        long now = victim.level().getGameTime();
        if (mine != null) {
            mine.lastCombat = now;
        }
        if (theirs != null) {
            theirs.lastCombat = now;
            if (theirs.trait == DEFENSE) {
                event.setCanceled(true); // its attacks cannot overcome the user's defence
            }
        }
    }

    /** How many times the target's own strength a superior blow carries on top of the user's. */
    public static final float SUPERIORITY = 2.0F;

    /** The target's strength: its attack attribute, or the hardest blow it has dealt, if more. */
    public static float strengthOf(LivingEntity target, Bond b) {
        float attack = 0;
        var attr = target.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attr != null) {
            attack = (float) attr.getValue();
        }
        return Math.max(attack, b == null ? 0 : b.strongest);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHurt(LivingHurtEvent event) {
        Entity attacker = event.getSource().getEntity();
        if (attacker == null) {
            return;
        }
        // A bonded target hitting anyone shows how strong it is.
        for (Bond b : BONDS) {
            if (b.target.equals(attacker.getUUID()) && b.trait == STRENGTH && Float.isFinite(event.getAmount())) {
                b.strongest = Math.max(b.strongest, event.getAmount());
            }
        }
        Bond b = bond(attacker.getUUID(), event.getEntity().getUUID());
        if (b != null && b.trait == STRENGTH) {
            // Superior strength: the user's blow is stronger than anything the target can deal.
            float amount = event.getAmount() + SUPERIORITY * strengthOf(event.getEntity(), b);
            event.setAmount(amount);
            RAW.put(event.getEntity(), amount);
        }
    }

    /** Strength: whatever armour, enchantments or resistance took off, the hit lands in full. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamage(LivingDamageEvent event) {
        Float raw = RAW.remove(event.getEntity());
        if (raw != null && raw > event.getAmount()) {
            event.setAmount(raw);
        }
    }
}
