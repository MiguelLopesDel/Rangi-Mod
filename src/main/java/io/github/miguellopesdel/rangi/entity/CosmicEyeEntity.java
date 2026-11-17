package io.github.miguellopesdel.rangi.entity;

import io.github.miguellopesdel.rangi.heart.HeartGuard;

import io.github.miguellopesdel.rangi.ability.EyeMode;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.BeamPacket;
import io.github.miguellopesdel.rangi.network.ErasePacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.ScanPacket;
import io.github.miguellopesdel.rangi.registry.ModDamageTypes;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import io.github.miguellopesdel.rangi.registry.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The Cosmic Eye. Opens in the sky where its caster is looking, follows their gaze and
 * fires beams of energy at what it sees, until the caster closes it.
 *
 * <p>The entity rides along with the caster (so nearby clients always track it). The eye
 * everyone sees floats {@link #EYE_DISTANCE} blocks away in the caster's look direction,
 * trailing it with a short delay and inertia ({@link GazeFollower}): the server keeps a
 * per-tick copy for gameplay, and each client recomputes it every frame from the caster's
 * interpolated rotation, so it glides without jumps.
 *
 * <p>Single mode fires one beam when the pupil opens and then only on demand (fire key),
 * always at the creature under the crosshair. Range mode keeps firing at everything in the
 * field of view, threats to the caster first, then nearest to the caster. Creatures the eye
 * cannot see (behind opaque blocks) are safe. Victims die when the beam reaches them, not
 * when it is fired.
 */
public class CosmicEyeEntity extends Entity {
    /**
     * Every eye loaded in a world, either side (there are only ever a few). Mobs ask, every tick,
     * whether an eye darkens the sky over them: they look here instead of searching the world.
     */
    private static final java.util.Set<CosmicEyeEntity> LOADED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    // --- opening timeline ---
    /** Night falls. */
    public static final int NIGHT_END = 30;
    /** A glowing slit opens in the sky (the closed eye). */
    public static final int SLIT_END = 55;
    /** The sky around fills with stars and light, starting while the slit opens. */
    public static final int SKY_START = 40;
    public static final int SKY_END = 80;
    /** The slit tears open into a lens of space, warp streaks rushing out. */
    public static final int TEAR_START = 62;
    public static final int TEAR_END = 95;
    /** The eye snaps open: screen impact. */
    public static final int LID_END = 103;
    /** The pupil dilates; first shot. */
    public static final int PUPIL_OPEN = 120;
    // --- closing timeline, relative to the close request ---
    public static final int CLOSE_LID = 12;
    public static final int CLOSE_VANISH = 25;
    public static final int CLOSE_END = 75;

    // --- geometry (blocks) ---
    /** Everything within this radius is plunged into night. */
    public static final double NIGHT_RADIUS = 500.0;
    /** Width and height of the eye, also the cross-section of its field of view. */
    public static final double VIEW_SIZE = 200.0;
    /**
     * What the eye takes in, as an eye does: a cone from it, as wide as the eye itself looks in
     * the sky (its apparent radius at the distance it is drawn). The farther it hangs from the
     * ground, the wider the stretch of world that cone covers.
     */
    public static final double VIEW_HALF_ANGLE = Math.atan((VIEW_SIZE / 2.0) / 160.0);
    /** How far the gaze reaches from the eye. */
    public static final double VIEW_DEPTH = 700.0;
    /** Max distance from the caster for a victim. */
    public static final double KILL_RADIUS = 500.0;
    /** The eye floats this far away in the direction the caster is looking... */
    public static final double EYE_DISTANCE = 640.0;
    /** Distance at which the eye's art was designed; it is scaled so it always looks this size. */
    public static final double VISUAL_DISTANCE = 160.0;
    /** When anyone but the caster flies within this range of the eye, it recedes... */
    private static final double RECEDE_RADIUS = 400.0;
    /** ...up to this much further away... */
    private static final double MAX_EXTRA_DISTANCE = 2600.0;
    /** ...at most this fast (blocks per tick; 1.5 = 30 blocks/s, about elytra-with-rockets speed). */
    private static final double RECEDE_SPEED = 1.5;
    private static final int SCAN_INTERVAL = 5;
    /** ...but never below this elevation, so it is always up in the sky. */
    public static final double MIN_ELEVATION = Math.toRadians(20.0);
    private static final double AIM_DISTANCE = 500.0;
    /** Single mode: max angle between the crosshair and a target. */
    private static final double SINGLE_AIM_CONE = Math.toRadians(4.0);

    // --- firing ---
    private static final int SINGLE_COOLDOWN = 10;
    private static final int MAX_BEAMS_PER_VOLLEY = 24;
    private static final double BEAM_SPEED = 40.0;
    private static final int MIN_TRAVEL = 6;
    private static final int MAX_TRAVEL = 14;

    private static final EntityDataAccessor<Integer> AGE = define(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MODE = define(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CLOSE_AGE = define(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_FIRE_AGE = define(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CASTER_ENTITY = define(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> ANCHOR_X = define(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> ANCHOR_Y = define(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> ANCHOR_Z = define(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> ORBIT = define(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> FOCUS = define(EntityDataSerializers.INT);

    // server state
    private UUID casterId;
    /** Where a vigil keeps watch (set when it begins, gone when the eye leaves vigil). */
    private Vec3 vigilCentre;
    /** How far around its place a vigil reaches. */
    public static final double VIGIL_RADIUS = 40.0;
    private Vec3 gazeTarget;
    private final GazeFollower serverGaze = new GazeFollower();
    private int lastSingleShot = -1000;
    private final List<Shot> shots = new ArrayList<>();
    // loot collected from victims, merged into stacks; handed over when the eye closes
    private final List<ItemStack> loot = new ArrayList<>();
    private int lootExperience;
    private boolean delivered;

    // client state (per-frame smoothing)
    private final GazeFollower clientGaze = new GazeFollower();
    private boolean clientGazeStarted;
    private double clientOrbit;
    private long clientLastNanos;

    private record Shot(LivingEntity target, int hitAge) {
    }

    public enum FireResult {
        FIRED, NO_TARGET, COOLDOWN, NOT_READY
    }

    public CosmicEyeEntity(EntityType<? extends CosmicEyeEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    private static <T> EntityDataAccessor<T> define(EntityDataSerializer<T> serializer) {
        return SynchedEntityData.defineId(CosmicEyeEntity.class, serializer);
    }

    // ------------------------------------------------------------------ lifecycle

    public static CosmicEyeEntity summon(ServerPlayer caster, EyeMode mode) {
        CosmicEyeEntity existing = ownedEye(caster);
        if (existing != null) {
            if (existing.isClosing()) {
                // Cancel the fade on the same entity; in-flight shots retain their timeline.
                existing.entityData.set(CLOSE_AGE, -1);
                existing.delivered = false;
            }
            existing.entityData.set(MODE, mode.ordinal());
            return existing;
        }
        CosmicEyeEntity eye = new CosmicEyeEntity(ModEntities.COSMIC_EYE.get(), caster.level());
        eye.moveTo(caster.getX(), caster.getY(), caster.getZ(), 0, 0);
        eye.casterId = caster.getUUID();
        eye.entityData.set(CASTER_ENTITY, caster.getId());
        eye.entityData.set(MODE, mode.ordinal());
        Vec3 look = caster.getLookAngle();
        eye.serverGaze.update(yawOf(look), elevationOf(look), 0.0);
        eye.setAnchor(skyPoint(caster.getEyePosition(), eye.serverGaze.yaw(), eye.serverGaze.elevation(), EYE_DISTANCE));
        eye.gazeTarget = aimPoint(caster);
        caster.level().addFreshEntity(eye);
        return eye;
    }

    public static CosmicEyeEntity activeEye(Player caster) {
        CosmicEyeEntity eye = ownedEye(caster);
        return eye != null && !eye.isClosing() ? eye : null;
    }

    /** The world's entity manager is authoritative, including after hotswap or retracking. */
    private static CosmicEyeEntity ownedEye(Player caster) {
        if (!(caster.level() instanceof ServerLevel level)) {
            return null;
        }
        List<? extends CosmicEyeEntity> eyes = level.getEntities(EntityTypeTest.forClass(CosmicEyeEntity.class),
                eye -> eye.isAlive() && caster.getUUID().equals(eye.casterId));
        CosmicEyeEntity primary = eyes.stream().min(Comparator.comparing(CosmicEyeEntity::isClosing)
                .thenComparingInt(Entity::getId)).orElse(null);
        if (primary != null) {
            for (CosmicEyeEntity other : eyes) {
                if (other != primary) {
                    primary.absorbDuplicate(other);
                }
            }
        }
        return primary;
    }

    /** Retires an old duplicate without losing its drops or already-fired beams. */
    private void absorbDuplicate(CosmicEyeEntity other) {
        delivered = false;
        if (!other.delivered) {
            for (ItemStack stack : other.loot) {
                collect(stack);
            }
            collectExperience(other.lootExperience);
        }
        for (Shot shot : other.shots) {
            shots.add(new Shot(shot.target(), getAge() + Math.max(0, shot.hitAge() - other.getAge())));
        }
        other.loot.clear();
        other.lootExperience = 0;
        other.shots.clear();
        other.delivered = true;
        other.discard();
    }

    /** Starts the closing sequence. Beams already in flight still land. */
    public void close() {
        if (!isClosing()) {
            entityData.set(CLOSE_AGE, getAge());
            playAmbient(SoundEvents.BEACON_DEACTIVATE, 0.5F);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            return;
        }
        ServerPlayer caster = caster();
        if (caster != null && ownedEye(caster) != this) {
            return;
        }
        int age = getAge() + 1;
        entityData.set(AGE, age);

        if (caster == null) {
            // Caster died or left: hand the loot over now, before this area unloads
            if (shots.isEmpty()) {
                deliverLoot(null);
            }
            close();
        } else {
            setPos(caster.getX(), caster.getY(), caster.getZ());
            if (!isClosing()) {
                EyeMode mode = RangiPowers.eyeMode(caster);
                if (mode != EyeMode.SIGHT) {
                    follow(caster);
                    gazeTarget = aimPoint(caster);
                } else {
                    // seen through, it goes where its caster moves it, and looks where they look
                    Vec3 from = anchor();
                    gazeTarget = io.github.miguellopesdel.rangi.ability.Targeting.clip(level(), new ClipContext(from, from.add(caster.getLookAngle().scale(AIM_DISTANCE + EYE_DISTANCE)),
                            ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, caster)).getLocation();
                }
                entityData.set(MODE, mode.ordinal());
                vigilCentre = mode == EyeMode.VIGIL ? (vigilCentre != null ? vigilCentre : caster.position()) : null;
            }
        }

        landShots(caster, age);

        if (isClosing()) {
            if (age - getCloseAge() >= CLOSE_VANISH && shots.isEmpty()) {
                deliverLoot(caster);
            }
            if (age - getCloseAge() >= CLOSE_END && shots.isEmpty()) {
                discard();
            }
            return;
        }

        switch (age) {
            case 1 -> playAmbient(SoundEvents.END_PORTAL_SPAWN, 0.6F);
            case NIGHT_END -> playAmbient(SoundEvents.BEACON_ACTIVATE, 0.5F);
            case SLIT_END -> playAmbient(SoundEvents.ENDER_DRAGON_GROWL, 0.5F);
            case LID_END -> playAmbient(SoundEvents.ELDER_GUARDIAN_CURSE, 0.6F);
            default -> {
            }
        }

        if (caster == null) {
            return;
        }
        if (getMode() == EyeMode.SINGLE && age == LID_END) {
            // The eye snaps open (screen impact): the creature under the crosshair dies instantly
            LivingEntity target = crosshairTarget(caster);
            if (target != null) {
                lastSingleShot = age;
                fire(caster, List.of(target), age, true);
            }
        }
        if (age >= LID_END && age % SCAN_INTERVAL == 0) {
            scan(caster, age);
        }
    }

    /**
     * Continuous scan of the field of view: everything the eye sees is outlined on the
     * caster's screen, the pupil tracks its focus, and in range mode it fires at them.
     */
    private void scan(ServerPlayer caster, int age) {
        List<LivingEntity> seen = targetsInView(caster);
        LivingEntity focus = getMode() == EyeMode.SINGLE ? crosshairTarget(caster) : (seen.isEmpty() ? null : seen.get(0));
        entityData.set(FOCUS, focus != null ? focus.getId() : -1);
        int[] ids = seen.stream().limit(255).mapToInt(Entity::getId).toArray();
        if (focus != null && !seen.contains(focus)) {
            ids = java.util.stream.IntStream.concat(java.util.Arrays.stream(ids), java.util.stream.IntStream.of(focus.getId())).toArray();
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> caster), new ScanPacket(focus != null ? focus.getId() : -1, ids));
        if (getMode() == EyeMode.RANGE && age >= PUPIL_OPEN && !seen.isEmpty()) {
            fire(caster, seen.size() > MAX_BEAMS_PER_VOLLEY ? seen.subList(0, MAX_BEAMS_PER_VOLLEY) : seen, age, false);
        }
        if (getMode() == EyeMode.VIGIL && age >= PUPIL_OPEN && vigilCentre != null) {
            List<LivingEntity> intruders = new ArrayList<>();
            double r2 = VIGIL_RADIUS * VIGIL_RADIUS;
            for (LivingEntity living : candidates(caster)) {
                // the place it was set to watch, and wherever its caster is now
                boolean watched = living.distanceToSqr(vigilCentre) <= r2 || living.distanceToSqr(caster) <= r2;
                // an eye sees no more than any eye does: nothing behind solid blocks
                if (watched && intruder(living, caster) && isVisibleFromEye(living)) {
                    intruders.add(living);
                }
            }
            if (!intruders.isEmpty()) {
                fire(caster, intruders.size() > MAX_BEAMS_PER_VOLLEY ? intruders.subList(0, MAX_BEAMS_PER_VOLLEY) : intruders, age, false);
            }
        }
    }

    // ------------------------------------------------------------------ following

    private void follow(ServerPlayer caster) {
        Vec3 look = caster.getLookAngle();
        serverGaze.update(yawOf(look), elevationOf(look), 0.05);
        // Anyone else flying towards the eye pushes it further away
        Vec3 anchor = anchor();
        double nearest = Double.MAX_VALUE;
        for (ServerPlayer player : ((ServerLevel) level()).players()) {
            if (player != caster && !player.isSpectator()) {
                nearest = Math.min(nearest, player.getEyePosition().distanceTo(anchor));
            }
        }
        double target = EYE_DISTANCE + Mth.clamp((RECEDE_RADIUS - nearest) * 6.5, 0.0, MAX_EXTRA_DISTANCE);
        double orbit = getOrbit();
        orbit += Mth.clamp(target - orbit, -RECEDE_SPEED * 0.5, RECEDE_SPEED);
        entityData.set(ORBIT, (float) orbit);
        setAnchor(skyPoint(caster.getEyePosition(), serverGaze.yaw(), serverGaze.elevation(), orbit));
    }

    public double getOrbit() {
        return entityData.get(ORBIT);
    }

    /** Orbit distance smoothed per frame on the client. */
    public double renderOrbit() {
        return clientOrbit > 0.0 ? clientOrbit : getOrbit();
    }

    /** Creature the eye is focused on (pupil tracks it), or -1. */
    public int getFocusId() {
        return entityData.get(FOCUS);
    }

    /**
     * Where the eye is drawn this frame (client). Recomputed from the caster's interpolated
     * rotation and smoothed with real frame time, so the motion is continuous.
     */
    public Vec3 renderAnchor(float partialTick) {
        Entity caster = level().getEntity(entityData.get(CASTER_ENTITY));
        if (caster == null) {
            return anchor();
        }
        if (getMode() == EyeMode.SIGHT) {
            return anchor(); // seen through, it is where its caster has moved it
        }
        Vec3 look = caster.getViewVector(partialTick);
        long now = System.nanoTime();
        double dt = clientLastNanos == 0L ? 0.0 : Mth.clamp((now - clientLastNanos) / 1.0E9, 0.0, 0.1);
        clientLastNanos = now;
        if (dt > 0.0 || !clientGazeStarted) {
            clientGaze.update(yawOf(look), elevationOf(look), dt);
            clientGazeStarted = true;
            double synced = getOrbit();
            clientOrbit = clientOrbit <= 0.0 ? synced : clientOrbit + (synced - clientOrbit) * (1.0 - Math.exp(-4.0 * dt));
        }
        return skyPoint(caster.getEyePosition(partialTick), clientGaze.yaw(), clientGaze.elevation(), renderOrbit());
    }

    private static double yawOf(Vec3 look) {
        return Math.atan2(look.z, look.x);
    }

    private static double elevationOf(Vec3 look) {
        return Math.max(Math.asin(Mth.clamp(look.y, -1.0, 1.0)), MIN_ELEVATION);
    }

    private static Vec3 skyPoint(Vec3 origin, double yaw, double elevation, double distance) {
        double c = Math.cos(elevation);
        return origin.add(Math.cos(yaw) * c * distance, Math.sin(elevation) * distance, Math.sin(yaw) * c * distance);
    }

    // ------------------------------------------------------------------ firing

    /** Single mode: one beam at the creature under the crosshair. */
    public FireResult fireAtCrosshair(ServerPlayer caster) {
        int age = getAge();
        if (age < PUPIL_OPEN || isClosing()) {
            return FireResult.NOT_READY;
        }
        if (age - lastSingleShot < SINGLE_COOLDOWN) {
            return FireResult.COOLDOWN;
        }
        LivingEntity target = crosshairTarget(caster);
        if (target == null) {
            return FireResult.NO_TARGET;
        }
        lastSingleShot = age;
        fire(caster, List.of(target), age, false);
        return FireResult.FIRED;
    }

    /** Fires beams; {@code instant} kills on the spot (the beam is just a flash). */
    private void fire(ServerPlayer caster, List<LivingEntity> targets, int age, boolean instant) {
        Vec3 from = anchor();
        for (LivingEntity target : targets) {
            Vec3 to = target.getBoundingBox().getCenter();
            int travel = instant ? 1 : Mth.clamp((int) Math.round(from.distanceTo(to) / BEAM_SPEED), MIN_TRAVEL, MAX_TRAVEL);
            if (instant) {
                impact(target);
                kill(target, damageSource(caster));
            } else {
                shots.add(new Shot(target, age + travel));
            }
            BeamPacket packet = new BeamPacket(getId(), target.getId(), from, to, travel);
            for (ServerPlayer player : ((ServerLevel) level()).players()) {
                if (player.distanceToSqr(caster) <= NIGHT_RADIUS * NIGHT_RADIUS
                        || player.distanceToSqr(target) <= 128 * 128) {
                    RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
                }
            }
        }
        entityData.set(LAST_FIRE_AGE, age);
        playFireSound();
    }

    private void landShots(ServerPlayer caster, int age) {
        if (shots.isEmpty()) {
            return;
        }
        DamageSource source = null;
        Iterator<Shot> it = shots.iterator();
        while (it.hasNext()) {
            Shot shot = it.next();
            if (age < shot.hitAge()) {
                continue;
            }
            it.remove();
            LivingEntity target = shot.target();
            if (!target.isAlive() || target.level() != level()) {
                continue;
            }
            if (source == null) {
                source = damageSource(caster);
            }
            impact(target);
            kill(target, source);
        }
    }

    private DamageSource damageSource(ServerPlayer caster) {
        return new DamageSource(level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(ModDamageTypes.COSMIC_EYE), this, caster);
    }

    private static void kill(LivingEntity victim, DamageSource source) {
        // Erase effect: black body, green cracks, green flames, purple cross
        EraseState.mark(victim);
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> victim), new ErasePacket(victim.getId()));
        // Credit the caster, so "killed by player" loot and XP drop even if the hit was blocked
        if (source.getEntity() instanceof Player player) {
            victim.setLastHurtByPlayer(player);
        }
        victim.invulnerableTime = 0;
        victim.hurt(source, Float.MAX_VALUE);
        if (victim.isAlive()) {
            // Bosses with damage immunity phases: erase them anyway
            // Absolute: no protection (the heart's included) may stop the eye.
            HeartGuard.absolute(() -> {
                victim.setHealth(0.0F);
                victim.die(source);
            });
        }
    }

    // ------------------------------------------------------------------ targeting

    private LivingEntity crosshairTarget(ServerPlayer caster) {
        Vec3 from = caster.getEyePosition();
        Vec3 look = caster.getLookAngle();
        Vec3 end = from.add(look.scale(AIM_DISTANCE));
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (LivingEntity living : candidates(caster)) {
            Vec3 to = living.getBoundingBox().getCenter().subtract(from);
            double dist = to.length();
            boolean underCrosshair = living.getBoundingBox().inflate(0.75).clip(from, end).isPresent();
            double angle = Math.acos(Mth.clamp(to.dot(look) / Math.max(dist, 1.0E-6), -1.0, 1.0));
            if (!underCrosshair && angle > SINGLE_AIM_CONE) {
                continue;
            }
            if (!isVisibleFromEye(living)) {
                continue;
            }
            // Under the crosshair beats "near" the crosshair; then the one closest to the caster
            double score = (underCrosshair ? 0.0 : 1.0E6) + dist;
            if (score < bestScore) {
                bestScore = score;
                best = living;
            }
        }
        return best;
    }

    private List<LivingEntity> targetsInView(ServerPlayer caster) {
        Vec3 eyePos = anchor();
        if (gazeTarget == null) {
            return List.of();
        }
        Vec3 gaze = gazeTarget.subtract(eyePos);
        if (gaze.lengthSqr() < 1.0E-6) {
            return List.of();
        }
        gaze = gaze.normalize();
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity living : candidates(caster)) {
            if (inView(eyePos, gaze, living) && isVisibleFromEye(living)) {
                out.add(living);
            }
        }
        out.sort(Comparator.comparingInt((LivingEntity e) -> isThreatTo(e, caster) ? 0 : 1)
                .thenComparingDouble(e -> e.distanceToSqr(caster)));
        return out;
    }

    /**
     * What a vigil erases: monsters, whatever is hunting the caster, and anyone who struck the
     * caster in the last ten seconds, within its reach of the place it was set or of its caster.
     * Everything else may come and go.
     */
    public static boolean intruder(LivingEntity living, Player caster) {
        if (living == caster || !living.isAlive()) {
            return false;
        }
        // monsters (modded ones too, by the category they are registered in), and whatever hunts the caster
        if (living instanceof net.minecraft.world.entity.monster.Enemy || living.getType().getCategory() == net.minecraft.world.entity.MobCategory.MONSTER
                || living instanceof Mob mob && mob.getTarget() == caster) {
            return true;
        }
        return caster.getLastHurtByMob() == living && caster.tickCount - caster.getLastHurtByMobTimestamp() < 200;
    }

    /** Within the eye's cone of sight (a body counts as soon as any of it is inside). */
    public static boolean inView(Vec3 eyePos, Vec3 gaze, LivingEntity living) {
        Vec3 v = living.getBoundingBox().getCenter().subtract(eyePos);
        double distance = v.length();
        if (distance < 1.0E-3 || distance > EYE_DISTANCE + VIEW_DEPTH) {
            return false;
        }
        double angle = Math.acos(Mth.clamp(v.dot(gaze) / distance, -1.0, 1.0));
        double body = Math.atan2(Math.max(living.getBbWidth(), living.getBbHeight()) / 2.0, distance);
        return angle <= VIEW_HALF_ANGLE + body;
    }

    /** Mobs hunting the caster are shot first. */
    private static boolean isThreatTo(LivingEntity living, ServerPlayer caster) {
        return living instanceof Mob mob && mob.getTarget() == caster;
    }

    /** Living, killable entities near the caster that are not already being shot at. */
    private List<LivingEntity> candidates(ServerPlayer caster) {
        Set<LivingEntity> pending = new HashSet<>();
        for (Shot shot : shots) {
            pending.add(shot.target());
        }
        List<LivingEntity> out = new ArrayList<>();
        double radiusSqr = KILL_RADIUS * KILL_RADIUS;
        for (Entity entity : ((ServerLevel) level()).getAllEntities()) {
            if (entity instanceof LivingEntity living && isValidVictim(living, caster)
                    && !pending.contains(living) && living.distanceToSqr(caster) <= radiusSqr) {
                out.add(living);
            }
        }
        return out;
    }

    private static boolean isValidVictim(LivingEntity living, ServerPlayer caster) {
        if (living == caster || !living.isAlive() || living.isSpectator()) {
            return false;
        }
        // Creatures carrying a Rangi's heart are spared (for now)
        if (io.github.miguellopesdel.rangi.heart.Hearts.isBearer(living)) {
            return false;
        }
        return !(living instanceof Player player) || !player.isCreative();
    }

    /** True when an unobstructed line exists from the eye to the head, centre or feet. */
    private boolean isVisibleFromEye(LivingEntity living) {
        Vec3 from = anchor();
        AABB box = living.getBoundingBox();
        Vec3 center = box.getCenter();
        Vec3[] points = {living.getEyePosition(), center, new Vec3(center.x, box.minY + 0.1, center.z)};
        for (Vec3 point : points) {
            if (!isOccluded(level(), from, point)) {
                return true;
            }
        }
        return false;
    }

    /** Opaque blocks (not glass or leaves) between two points; unloaded chunks count as air. */
    private static boolean isOccluded(Level level, Vec3 from, Vec3 to) {
        Boolean hit = BlockGetter.traverseBlocks(from, to, level, (lvl, pos) -> {
            if (!lvl.isLoaded(pos)) {
                return null;
            }
            BlockState state = lvl.getBlockState(pos);
            return !state.isAir() && state.canOcclude() && isSolidShape(lvl, pos, state) ? Boolean.TRUE : null;
        }, lvl -> Boolean.FALSE);
        return Boolean.TRUE.equals(hit);
    }

    private static boolean isSolidShape(Level level, BlockPos pos, BlockState state) {
        return !state.getVisualShape(level, pos, CollisionContext.empty()).isEmpty();
    }

    private static Vec3 aimPoint(ServerPlayer caster) {
        Vec3 from = caster.getEyePosition();
        Vec3 to = from.add(caster.getLookAngle().scale(AIM_DISTANCE));
        return io.github.miguellopesdel.rangi.ability.Targeting.clip(caster.level(), new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, caster))
                .getLocation();
    }

    // ------------------------------------------------------------------ loot

    /** Adds a victim's drop to the eye, merging it into existing stacks. */
    public void collect(ItemStack stack) {
        ItemStack remaining = stack.copy();
        for (ItemStack held : loot) {
            if (remaining.isEmpty()) {
                return;
            }
            if (ItemStack.isSameItemSameTags(held, remaining) && held.getCount() < held.getMaxStackSize()) {
                int moved = Math.min(remaining.getCount(), held.getMaxStackSize() - held.getCount());
                held.grow(moved);
                remaining.shrink(moved);
            }
        }
        while (!remaining.isEmpty()) {
            loot.add(remaining.split(remaining.getMaxStackSize()));
        }
    }

    public void collectExperience(int amount) {
        lootExperience += Math.max(0, amount);
    }

    public boolean hasDelivered() {
        return delivered;
    }

    /** Drops everything collected at the caster's feet (or here, if the caster is gone). */
    private void deliverLoot(ServerPlayer caster) {
        if (delivered) {
            return;
        }
        delivered = true;
        if (loot.isEmpty() && lootExperience <= 0) {
            return;
        }
        ServerLevel level = (ServerLevel) level();
        Vec3 at = caster != null ? caster.position() : position();
        int items = 0;
        for (ItemStack stack : loot) {
            items += stack.getCount();
            ItemEntity entity = new ItemEntity(level, at.x, at.y + 0.5, at.z, stack);
            entity.setDeltaMovement(Vec3.ZERO);
            entity.setPickUpDelay(10);
            level.addFreshEntity(entity);
        }
        if (lootExperience > 0) {
            ExperienceOrb.award(level, at, lootExperience);
        }
        level.playSound(null, at.x, at.y, at.z, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.8F, 1.4F);
        sendFar(level, ParticleTypes.REVERSE_PORTAL, at.add(0, 1, 0), 60, 0.6);
        if (caster != null) {
            caster.displayClientMessage(Component.translatable("rangi.message.loot_delivered", items, lootExperience)
                    .withStyle(ChatFormatting.LIGHT_PURPLE), true);
        }
        loot.clear();
        lootExperience = 0;
    }

    // ------------------------------------------------------------------ effects

    /** The fire sound comes from the eye's direction, a little in front of each listener. */
    private void playFireSound() {
        playFromEye(ModSounds.COSMIC_EYE_FIRE.get(), 1.6F, 0.95F + level().getRandom().nextFloat() * 0.1F);
    }

    private void impact(LivingEntity target) {
        ServerLevel level = (ServerLevel) level();
        Vec3 p = target.getBoundingBox().getCenter();
        level.playSound(null, p.x, p.y, p.z, ModSounds.COSMIC_EYE_IMPACT.get(), SoundSource.HOSTILE, 2.0F,
                0.9F + level.getRandom().nextFloat() * 0.2F);
        sendFar(level, ParticleTypes.SONIC_BOOM, p, 1, 0.0);
        sendFar(level, ParticleTypes.SOUL_FIRE_FLAME, p, 24, 0.6);
        sendFar(level, ParticleTypes.GLOW, p, 16, 0.8);
        sendFar(level, ParticleTypes.WITCH, p, 20, 0.7);
    }

    private static void sendFar(ServerLevel level, ParticleOptions type, Vec3 p, int count, double spread) {
        for (ServerPlayer player : level.players()) {
            level.sendParticles(player, type, true, p.x, p.y, p.z, count, spread, spread, spread, 0.0);
        }
    }

    /** Plays a sound from the eye's direction, placed near each listener (the eye is far away). */
    private void playAmbient(SoundEvent sound, float pitch) {
        playFromEye(sound, 3.0F, pitch);
    }

    private void playFromEye(SoundEvent sound, float volume, float pitch) {
        Vec3 anchor = anchor();
        var holder = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound);
        long seed = level().getRandom().nextLong();
        for (ServerPlayer player : ((ServerLevel) level()).players()) {
            if (player.distanceToSqr(this) > NIGHT_RADIUS * NIGHT_RADIUS) {
                continue;
            }
            Vec3 ear = player.getEyePosition();
            Vec3 at = ear.add(anchor.subtract(ear).normalize().scale(12.0));
            player.connection.send(new ClientboundSoundPacket(holder, SoundSource.HOSTILE, at.x, at.y, at.z, volume, pitch, seed));
        }
    }

    // ------------------------------------------------------------------ night zone

    @Override
    public void onAddedToWorld() {
        super.onAddedToWorld();
        LOADED.add(this);
    }

    /**
     * The game closing with eyes still open: what each collected is handed over now, while the world is still there
     * to save it (an eye itself is never saved, and would take it with it).
     */
    public static void handOverAll() {
        for (CosmicEyeEntity eye : List.copyOf(LOADED))
            if (!eye.level().isClientSide && !eye.isRemoved()) eye.deliverLoot(eye.caster());
    }

    @Override
    public void onRemovedFromWorld() {
        super.onRemovedFromWorld();
        LOADED.remove(this);
    }

    /** 0..1: how strongly this eye turns its surroundings into night. */
    public float nightStrength(float partialTick) {
        float age = getAge() + partialTick;
        float in = Mth.clamp(age / NIGHT_END, 0.0F, 1.0F);
        if (!isClosing()) {
            return in;
        }
        float sinceClose = age - getCloseAge();
        return in * Mth.clamp(1.0F - (sinceClose - CLOSE_VANISH) / (CLOSE_END - CLOSE_VANISH), 0.0F, 1.0F);
    }

    /** 0..1: how starry and lit the sky around this eye is. */
    public float skyStrength(float partialTick) {
        float age = getAge() + partialTick;
        float in = Mth.clamp((age - SKY_START) / (SKY_END - SKY_START), 0.0F, 1.0F);
        in = in * in * (3.0F - 2.0F * in);
        if (!isClosing()) {
            return in;
        }
        float sinceClose = age - getCloseAge();
        return in * Mth.clamp(1.0F - (sinceClose - CLOSE_LID) / (CLOSE_END - CLOSE_LID), 0.0F, 1.0F);
    }

    /** Strongest night strength affecting {@code pos}, from the eyes on the given side. */
    public static float nightStrengthAt(Level level, Vec3 pos, float partialTick) {
        if (LOADED.isEmpty()) {
            return 0.0F; // the usual case: no eye anywhere, nothing to work out
        }
        float strongest = 0.0F;
        for (CosmicEyeEntity eye : LOADED) {
            if (eye.level() == level && eye.isAlive() && eye.position().distanceToSqr(pos) <= NIGHT_RADIUS * NIGHT_RADIUS) {
                strongest = Math.max(strongest, eye.nightStrength(partialTick));
            }
        }
        return strongest;
    }

    // ------------------------------------------------------------------ data

    public int getAge() {
        return entityData.get(AGE);
    }

    public EyeMode getMode() {
        return EyeMode.byId(entityData.get(MODE));
    }

    /** Age at which closing started, or -1 while open. */
    public int getCloseAge() {
        return entityData.get(CLOSE_AGE);
    }

    public boolean isClosing() {
        return getCloseAge() >= 0;
    }

    /** Age of the last beam fired (drives the pupil pulse and screen flash). */
    public int getLastFireAge() {
        return entityData.get(LAST_FIRE_AGE);
    }

    /** Server-side eye position (synced; clients prefer {@link #renderAnchor}). */
    /** Nearest and farthest a seen-through eye may be moved from its caster, and how low or high in the sky. */
    public static final double SIGHT_NEAREST = 24.0, SIGHT_FARTHEST = 180.0;
    public static final double SIGHT_LOWEST = Math.toRadians(8), SIGHT_HIGHEST = Math.toRadians(88);

    /** Where a seen-through eye is, round its caster (bearing, height in the sky, distance). */
    public static Vec3 sightPoint(Vec3 casterEye, double bearing, double elevation, double distance) {
        return skyPoint(casterEye, bearing, Mth.clamp(elevation, SIGHT_LOWEST, SIGHT_HIGHEST), Mth.clamp(distance, SIGHT_NEAREST, SIGHT_FARTHEST));
    }

    /** Looking through the eye, its caster moved it: the eye itself goes there (and sees from there). */
    public static void moveSight(ServerPlayer caster, double bearing, double elevation, double distance) {
        CosmicEyeEntity eye = activeEye(caster);
        if (eye != null && eye.getMode() == EyeMode.SIGHT) {
            eye.setAnchor(sightPoint(caster.getEyePosition(), bearing, elevation, distance));
        }
    }

    /** The entity id of whoever opened it (client side too). */
    public int casterEntityId() {
        return entityData.get(CASTER_ENTITY);
    }

    public Vec3 anchor() {
        return new Vec3(entityData.get(ANCHOR_X), entityData.get(ANCHOR_Y), entityData.get(ANCHOR_Z));
    }

    private void setAnchor(Vec3 anchor) {
        entityData.set(ANCHOR_X, (float) anchor.x);
        entityData.set(ANCHOR_Y, (float) anchor.y);
        entityData.set(ANCHOR_Z, (float) anchor.z);
    }

    private ServerPlayer caster() {
        if (casterId == null || !(level() instanceof ServerLevel level)) {
            return null;
        }
        Player player = level.getPlayerByUUID(casterId);
        return player instanceof ServerPlayer sp && sp.isAlive() ? sp : null;
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(AGE, 0);
        entityData.define(MODE, EyeMode.SINGLE.ordinal());
        entityData.define(CLOSE_AGE, -1);
        entityData.define(LAST_FIRE_AGE, -1000);
        entityData.define(CASTER_ENTITY, -1);
        entityData.define(ANCHOR_X, 0.0F);
        entityData.define(ANCHOR_Y, 0.0F);
        entityData.define(ANCHOR_Z, 0.0F);
        entityData.define(ORBIT, (float) EYE_DISTANCE);
        entityData.define(FOCUS, -1);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        // Not persisted (EntityType#noSave)
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        // Not persisted (EntityType#noSave)
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distanceSqr) {
        return true;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return AABB.ofSize(anchor(), VIEW_SIZE, VIEW_SIZE, VIEW_SIZE);
    }
}
