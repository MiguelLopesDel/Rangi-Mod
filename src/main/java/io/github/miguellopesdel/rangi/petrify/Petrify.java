package io.github.miguellopesdel.rangi.petrify;

import io.github.miguellopesdel.rangi.ability.PetrifyMode;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.PetrifyBeamPacket;
import io.github.miguellopesdel.rangi.network.PetrifySyncPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.entity.PartEntity;
import net.minecraftforge.network.PacketDistributor;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Server side of the petrifying ray. The ray turns the touched region to stone and the
 * stone keeps spreading on its own; it does not tell friend from foe. Stone legs slow and
 * then stop a body, a stone arm cannot strike or use its hand, and a body wholly of stone
 * does nothing at all (see the freeze in LevelMixin and {@link PetrifyEvents}).
 */
public final class Petrify {
    public static final double RANGE = 128.0;
    /** While the ray holds a point, that seed grows this many times faster than spreading. */
    private static final float BEAM_BOOST = 4.0F;
    /** Restoring is faster than petrifying. */
    private static final float RESTORE_SPEED = 5.0F;
    private static final UUID SLOW_ID = UUID.fromString("7c1f2a8e-3c55-4c3a-9b1e-52d0a6e3f011");
    private static final Vector3f VIOLET = new Vector3f(0.62F, 0.2F, 1.0F);
    private static final Vector3f CRIMSON = new Vector3f(0.85F, 0.08F, 0.25F);

    /** Living bodies with stone on them (loaded ones; unloaded keep it in their NBT). */
    private static final Map<LivingEntity, Petrification> STONE = new WeakHashMap<>();
    /** Bodies a restoring ray touched this tick: they do not spread meanwhile. */
    private static final Map<LivingEntity, Long> RESTORING = new WeakHashMap<>();
    private static final Map<LivingEntity, Boolean> WAS_FULL = new WeakHashMap<>();
    /** Whether each body was helpless when last sent: the moment it turns, clients must know at once. */
    private static final Map<LivingEntity, Boolean> WAS_HELPLESS = new WeakHashMap<>();
    /** A statue: wholly stone at once, kept for good (no despawning, no harm), until restored. */
    public static final String STATUE = "rangi:statue";
    private static final String SKIN = "rangi:stone_skin";
    private static final UUID SKIN_ID = UUID.fromString("5b0d6e3a-1c2f-4a77-8f3e-0d9b2c7a4e61");
    /** The gaze: how far it reaches, and how wide (half-angle, degrees). */
    public static final double GAZE_RANGE = 24.0, GAZE_ANGLE = 35.0;
    private static final Map<LivingEntity, float[]> SENT = new WeakHashMap<>();
    /** Players holding the ray. */
    private static final Map<UUID, PetrifyMode> FIRING = new HashMap<>();

    private Petrify() {
    }

    // ------------------------------------------------------------------ state

    public static Petrification of(LivingEntity e) {
        Petrification p = STONE.get(e);
        if (p == null && e.getPersistentData().contains(Petrification.TAG)) {
            p = Petrification.load(e.getPersistentData().getCompound(Petrification.TAG));
            if (!p.isEmpty()) {
                STONE.put(e, p);
            }
        }
        return p;
    }

    /** Client side answer (synced seeds), installed by the client setup. */
    public static volatile java.util.function.Predicate<LivingEntity> clientFull = e -> false;

    public static boolean isFull(LivingEntity e) {
        if (e.level().isClientSide()) {
            return clientFull.test(e);
        }
        Petrification p = of(e);
        return p != null && p.full(e);
    }

    /** Client side answer for helplessness (synced seeds), installed by the client setup. */
    public static volatile java.util.function.Predicate<LivingEntity> clientHelpless = e -> false;

    /** Stone head or wholly stone: no AI, no attack, no ability (both sides). */
    public static boolean isHelpless(LivingEntity e) {
        if (e.level().isClientSide()) {
            return clientHelpless.test(e);
        }
        Petrification p = of(e);
        return p != null && p.helpless(e);
    }

    /** Whether the arm of this hand is stone (or the whole creature is helpless). */
    public static boolean armBlocked(LivingEntity e, boolean mainHand) {
        Petrification p = of(e);
        return p != null && (p.helpless(e) || p.arm(e, mainHand));
    }

    private static void store(LivingEntity e, Petrification p) {
        if (p.isEmpty()) {
            clear(e);
            return;
        }
        STONE.put(e, p);
        e.getPersistentData().put(Petrification.TAG, p.save());
    }

    public static void clear(LivingEntity e) {
        STONE.remove(e);
        WAS_FULL.remove(e);
        WAS_HELPLESS.remove(e);
        e.getPersistentData().remove(STATUE);
        SENT.remove(e);
        e.getPersistentData().remove(Petrification.TAG);
        AttributeInstance speed = e.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.removeModifier(SLOW_ID);
        }
        sync(e, new Petrification());
    }

    public static void sync(LivingEntity e, Petrification p) {
        if (e.level() instanceof ServerLevel) {
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> e),
                    new PetrifySyncPacket(e.getId(), p.pack()));
        }
    }

    public static void syncTo(ServerPlayer viewer, LivingEntity e) {
        Petrification p = of(e);
        if (p != null) {
            RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), new PetrifySyncPacket(e.getId(), p.pack()));
        }
    }

    // ------------------------------------------------------------------ ticking

    /** Spreads the stone on every loaded body and applies what it does to them. */
    public static void tick(net.minecraft.server.MinecraftServer server) {
        long now = server.getTickCount();
        for (Map.Entry<LivingEntity, Petrification> entry : Map.copyOf(STONE).entrySet()) {
            LivingEntity e = entry.getKey();
            Petrification p = entry.getValue();
            if (e.isRemoved() || !e.isAlive()) {
                if (!e.isAlive() && !e.isRemoved()) {
                    clear(e);
                } else {
                    STONE.remove(e);
                }
                continue;
            }
            Long restoring = RESTORING.get(e);
            if (restoring == null || now - restoring > 2) {
                p.grow(e, Petrification.rate(e));
            }
            store(e, p);
            if (p.isEmpty()) {
                continue;
            }
            apply(e, p);
            boolean full = p.full(e);
            Boolean wasFull = WAS_FULL.put(e, full);
            boolean helpless = p.helpless(e);
            Boolean wasHelpless = WAS_HELPLESS.put(e, helpless);
            float[] packed = p.pack();
            boolean changed = !java.util.Arrays.equals(packed, SENT.get(e));
            // turning helpless is sent at once: a client still moving it in between is what
            // made a freshly petrified creature twitch on
            if (changed && (now % 4 == 0 || wasFull == null || wasFull != full || wasHelpless == null || wasHelpless != helpless)) {
                SENT.put(e, packed);
                sync(e, p);
            }
            if (full && !Boolean.TRUE.equals(wasFull) && e.level() instanceof ServerLevel level) {
                level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.BASALT_BREAK, SoundSource.HOSTILE, 1.2F, 0.5F);
                level.sendParticles(new DustParticleOptions(VIOLET, 1.4F), e.getX(), e.getY() + e.getBbHeight() / 2, e.getZ(),
                        30, e.getBbWidth() / 2, e.getBbHeight() / 2, e.getBbWidth() / 2, 0);
                if (e instanceof ServerPlayer player) {
                    player.displayClientMessage(Component.translatable("rangi.message.petrified").withStyle(ChatFormatting.DARK_PURPLE), true);
                }
            }
        }
    }

    /** Stone legs slow the body down, then stop it; a wholly stone body cannot move at all. */
    private static void apply(LivingEntity e, Petrification p) {
        AttributeInstance speed = e.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) {
            return;
        }
        double slow = p.helpless(e) ? 1.0 : Math.min(0.95, p.legs(e) * 0.5 + p.coverage(e) * 0.4);
        AttributeModifier current = speed.getModifier(SLOW_ID);
        if (current == null || Math.abs(current.getAmount() + slow) > 0.01) {
            speed.removeModifier(SLOW_ID);
            if (slow > 0.001) {
                speed.addTransientModifier(new AttributeModifier(SLOW_ID, "rangi stone", -slow, AttributeModifier.Operation.MULTIPLY_TOTAL));
            }
        }
    }

    // ------------------------------------------------------------------ the ray

    public static void setFiring(ServerPlayer player, boolean on) {
        boolean can = on && player.isAlive() && !player.isSpectator() && RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.PETRIFY) && RangiPowers.selected(player) == RangiAbility.PETRIFY
                && !armBlocked(player, true);
        PetrifyMode before = FIRING.get(player.getUUID());
        PetrifyMode chosen = RangiPowers.petrifyMode(player);
        if (can && !chosen.held()) {
            if (before == null) {
                press(player, chosen); // pressed once: it acts once
            }
            return;
        }
        if (can) {
            PetrifyMode mode = chosen;
            FIRING.put(player.getUUID(), mode);
            if (before != mode) {
                broadcastBeam(player, true, mode);
            }
        } else if (before != null) {
            FIRING.remove(player.getUUID());
            broadcastBeam(player, false, before);
        }
    }

    private static void broadcastBeam(ServerPlayer player, boolean on, PetrifyMode mode) {
        if (mode == PetrifyMode.GAZE) {
            return; // a gaze is no beam: what it does shows on what it looks at
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new PetrifyBeamPacket(player.getId(), on, mode.ordinal()));
    }

    public static void startTracking(ServerPlayer viewer, Entity target) {
        if (target instanceof ServerPlayer shooter) {
            PetrifyMode mode = FIRING.get(shooter.getUUID());
            if (mode != null) {
                RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer),
                        new PetrifyBeamPacket(shooter.getId(), true, mode.ordinal()));
            }
        }
        if (target instanceof LivingEntity living) {
            syncTo(viewer, living);
        }
    }

    public static void cycleMode(ServerPlayer player) {
        PetrifyMode mode = RangiPowers.petrifyMode(player).next();
        RangiPowers.setPetrifyMode(player, mode);
        player.displayClientMessage(Component.translatable("rangi.message.petrify_mode", mode.displayName())
                .withStyle(ChatFormatting.LIGHT_PURPLE), true);
        if (FIRING.containsKey(player.getUUID())) {
            setFiring(player, false);
            if (mode.held()) {
                setFiring(player, true);
            }
        }
    }

    /** Player tick: a held ray hits whatever it reaches first, friend or foe. */
    public static void tickShooter(ServerPlayer player) {
        PetrifyMode mode = FIRING.get(player.getUUID());
        if (mode == null) {
            return;
        }
        if (!RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.PETRIFY) || RangiPowers.selected(player) != RangiAbility.PETRIFY || armBlocked(player, true)
                || !player.isAlive() || player.isSpectator() || !io.github.miguellopesdel.rangi.authority.BodyDivision.canAct(player)) {
            setFiring(player, false);
            return;
        }
        ServerLevel level = player.serverLevel();
        if (mode == PetrifyMode.GAZE) {
            gaze(player, level);
            return;
        }
        Vec3 from = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 to = from.add(look.scale(RANGE));
        HitResult block = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (block.getType() != HitResult.Type.MISS) {
            to = block.getLocation();
        }
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(level, player, from, to,
                new AABB(from, to).inflate(1.0), e -> e.isAlive() && !e.isSpectator() && e != player
                        && (e instanceof LivingEntity || e instanceof PartEntity<?>));
        if (player.tickCount % 10 == 0) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_AMBIENT, SoundSource.PLAYERS, 0.7F, 1.8F);
        }
        if (hit == null) {
            return;
        }
        Entity struck = hit.getEntity();
        if (struck instanceof PartEntity<?> part) {
            struck = part.getParent();
        }
        if (!(struck instanceof LivingEntity target) || target == player) {
            return;
        }
        Vec3 point = hit.getEntity().getBoundingBox().clip(from, to).orElse(hit.getLocation());
        Petrification p = of(target);
        if (mode == PetrifyMode.PETRIFY) {
            if (p == null) {
                p = new Petrification();
            }
            p.touch(target, Petrification.toLocal(target, point), Petrification.rate(target) * BEAM_BOOST);
            store(target, p);
            if (player.tickCount % 2 == 0) {
                level.sendParticles(new DustParticleOptions(player.tickCount % 4 == 0 ? CRIMSON : VIOLET, 1.0F),
                        point.x, point.y, point.z, 4, 0.12, 0.12, 0.12, 0);
            }
        } else if (p != null) {
            RESTORING.put(target, (long) player.server.getTickCount());
            p.recede(Petrification.rate(target) * RESTORE_SPEED + 0.01F);
            store(target, p);
            if (!p.isEmpty()) {
                sync(target, p);
            }
            if (player.tickCount % 2 == 0) {
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, point.x, point.y, point.z, 3, 0.15, 0.15, 0.15, 0);
            }
        }
    }

    // ------------------------------------------------------------------ the other variants

    /** Variants that act on a single press of V. */
    private static void press(ServerPlayer player, PetrifyMode mode) {
        switch (mode) {
            case SKIN -> toggleSkin(player);
            case STATUE -> {
                LivingEntity target = io.github.miguellopesdel.rangi.ability.Targeting.creature(player, 32.0);
                if (target == null) {
                    player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
                } else {
                    statue(target);
                    player.displayClientMessage(Component.translatable("rangi.message.petrify_statue", target.getDisplayName()).withStyle(ChatFormatting.DARK_PURPLE), true);
                }
            }
            case TOUCH -> player.displayClientMessage(Component.translatable("rangi.message.petrify_touch").withStyle(ChatFormatting.LIGHT_PURPLE), true);
            default -> {
            }
        }
    }

    /** The gaze: everything in the cone of sight, in plain view, slowly turns to stone. */
    static void gaze(ServerPlayer player, ServerLevel level) {
        if (player.tickCount % 2 != 0) {
            return;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        double cos = Math.cos(Math.toRadians(GAZE_ANGLE));
        for (Entity e : level.getEntities(player, player.getBoundingBox().inflate(GAZE_RANGE), e -> e.isAlive() && !e.isSpectator())) {
            Entity body = e instanceof PartEntity<?> part ? part.getParent() : e;
            if (!(body instanceof LivingEntity target) || target == player) {
                continue;
            }
            Vec3 centre = target.getBoundingBox().getCenter();
            Vec3 to = centre.subtract(eye);
            double distance = to.length();
            if (distance > GAZE_RANGE || to.normalize().dot(look) < cos || !player.hasLineOfSight(target)) {
                continue;
            }
            Petrification p = of(target);
            if (p == null) {
                p = new Petrification();
            }
            // the eyes rest on its middle; the farther, the slower it takes
            p.touch(target, Petrification.toLocal(target, centre), Petrification.rate(target) * BEAM_BOOST * 0.7F * (float) (1.0 - distance / GAZE_RANGE * 0.6));
            store(target, p);
            if (player.tickCount % 6 == 0) {
                level.sendParticles(new DustParticleOptions(VIOLET, 0.8F), centre.x, centre.y, centre.z, 3, target.getBbWidth() / 3, target.getBbHeight() / 3, target.getBbWidth() / 3, 0);
            }
        }
        if (player.tickCount % 20 == 0) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SCULK_CLICKING, SoundSource.PLAYERS, 0.6F, 0.5F);
        }
    }

    /** A blow of the touch variant: where it lands, the body turns to stone (two seconds of the ray at once). */
    public static void touchBlow(ServerPlayer attacker, LivingEntity target) {
        Vec3 eye = attacker.getEyePosition();
        Vec3 centre = target.getBoundingBox().getCenter();
        Vec3 point = target.getBoundingBox().clip(eye, centre).orElse(centre);
        Petrification p = of(target);
        if (p == null) {
            p = new Petrification();
        }
        p.touch(target, Petrification.toLocal(target, point), Petrification.rate(target) * BEAM_BOOST * 40.0F);
        store(target, p);
        sync(target, p);
        if (attacker.level() instanceof ServerLevel level) {
            level.sendParticles(new DustParticleOptions(VIOLET, 1.2F), point.x, point.y, point.z, 12, 0.15, 0.15, 0.15, 0);
            level.playSound(null, point.x, point.y, point.z, SoundEvents.BASALT_PLACE, SoundSource.PLAYERS, 1.0F, 0.6F);
        }
    }

    /** Whether this player's blows petrify (touch variant held). */
    public static boolean touching(ServerPlayer player) {
        return RangiPowers.can(player, RangiAbility.PETRIFY) && RangiPowers.selected(player) == RangiAbility.PETRIFY
                && RangiPowers.petrifyMode(player) == PetrifyMode.TOUCH && !armBlocked(player, true);
    }

    /** Turns a creature into a statue at once: wholly stone, kept for good, not to be harmed. */
    public static void statue(LivingEntity target) {
        Petrification p = new Petrification();
        Vec3 centre = Petrification.toLocal(target, target.getBoundingBox().getCenter());
        p.seeds.add(new Petrification.Seed((float) centre.x, (float) centre.y, (float) centre.z, Petrification.cap(target)));
        store(target, p);
        target.getPersistentData().putBoolean(STATUE, true);
        if (target instanceof net.minecraft.world.entity.Mob mob) {
            mob.setPersistenceRequired();
        }
        WAS_FULL.remove(target);
        sync(target, p);
        if (target.level() instanceof ServerLevel level) {
            Vec3 c = target.getBoundingBox().getCenter();
            level.playSound(null, c.x, c.y, c.z, SoundEvents.BASALT_BREAK, SoundSource.HOSTILE, 1.4F, 0.4F);
            level.sendParticles(new DustParticleOptions(VIOLET, 1.4F), c.x, c.y, c.z, 40, target.getBbWidth() / 2, target.getBbHeight() / 2, target.getBbWidth() / 2, 0);
        }
    }

    public static boolean isStatue(Entity e) {
        return e.getPersistentData().getBoolean(STATUE);
    }

    // ------------------------------------------------------------------ stone skin

    public static boolean skin(Player player) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getBoolean(SKIN);
    }

    static void setSkin(Player player, boolean on) {
        var kept = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        kept.putBoolean(SKIN, on);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, kept);
        var knockback = player.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        if (knockback != null) {
            knockback.removeModifier(SKIN_ID);
            if (on) {
                knockback.addTransientModifier(new AttributeModifier(SKIN_ID, "rangi stone skin", 1.0, AttributeModifier.Operation.ADDITION));
            }
        }
    }

    static void toggleSkin(ServerPlayer player) {
        boolean on = !skin(player);
        setSkin(player, on);
        player.displayClientMessage(Component.translatable(on ? "rangi.message.petrify_skin_on" : "rangi.message.petrify_skin_off")
                .withStyle(on ? ChatFormatting.DARK_PURPLE : ChatFormatting.GRAY), true);
        player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), on ? SoundEvents.BASALT_PLACE : SoundEvents.BASALT_BREAK,
                SoundSource.PLAYERS, 1.0F, 0.6F);
        tickSkin(player);
    }

    /** Player tick: stone skin keeps the body hard and heavy (and goes with the power). */
    public static void tickSkin(ServerPlayer player) {
        if (!skin(player)) {
            return;
        }
        if (!RangiPowers.can(player, RangiAbility.PETRIFY)) {
            setSkin(player, false);
            return;
        }
        var knockback = player.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        if (knockback != null && knockback.getModifier(SKIN_ID) == null) {
            knockback.addTransientModifier(new AttributeModifier(SKIN_ID, "rangi stone skin", 1.0, AttributeModifier.Operation.ADDITION));
        }
        if (player.tickCount % 20 == 0) {
            player.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, 40, 2, true, false, true));
            player.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN, 40, 1, true, false, true));
            player.serverLevel().sendParticles(new DustParticleOptions(new org.joml.Vector3f(0.55F, 0.55F, 0.58F), 1.0F),
                    player.getX(), player.getY() + 1.0, player.getZ(), 4, 0.3, 0.6, 0.3, 0);
        }
    }

    public static void forget(ServerPlayer player) {
        if (FIRING.containsKey(player.getUUID())) {
            setFiring(player, false);
        }
    }

    /** A body entering the world with stone saved on it. */
    public static void loaded(LivingEntity e) {
        of(e);
    }
}
