package io.github.miguellopesdel.rangi.mistress;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.arms.Legion;
import io.github.miguellopesdel.rangi.arms.MistressWielder;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.registry.ModDamageTypes;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * Her body. Nothing ends it: her life is her own ({@link Vigor}) and never the game's; blows, effects, the void,
 * {@code /kill} and being taken out of the world by anything but {@link Mistress} all pass her by.
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = Rangi.MOD_ID, bus = net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus.MOD)
public final class ArmsMistress extends PathfinderMob {
    private static final EntityDataAccessor<Byte> MODE = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BYTE);
    /** Her owner's entity number, for clients (-1 with no owner about). */
    private static final EntityDataAccessor<Integer> OWNER = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.INT);
    /** Resting: sat on the palm of one of her own arms, floating. */
    private static final EntityDataAccessor<Boolean> SITTING = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BOOLEAN);
    /** Her game of snow: what she is at (see the SNOW_ phases), where she takes the snow from, and at whom she throws. */
    private static final EntityDataAccessor<Byte> SNOW = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<net.minecraft.core.BlockPos> SNOW_SPOT = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BLOCK_POS);
    private static final EntityDataAccessor<Integer> SNOW_TARGET = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.INT);
    /**
     * Not at it; gathering snow with a hand of shadow; packing it into a ball; holding it ready; throwing it at her
     * owner; hurling it at a foe; gathering it stooped, with her own hands; walking to the snow.
     */
    public static final int SNOW_NONE = 0, SNOW_GATHER = 1, SNOW_PACK = 2, SNOW_HOLD = 3, SNOW_THROW = 4, SNOW_HURL = 5, SNOW_STOOP = 6, SNOW_SEEK = 7;
    /** How often she may take a fancy to the snow (ticks), how likely she does then, how far she looks, and the longest she walks. */
    private static final int SNOW_THOUGHT = 100, SNOW_LOOK = 10, SNOW_WALK = 200;
    private static final float SNOW_FANCY = .3F;
    /** How long each part of it takes (ticks): three scoops, the packing, the longest she holds it, the throws. */
    public static final int GATHER = 60, PACK = 50, HOLD = 200, THROW = 14, HURL = 18;
    /** How long her owner has to stand still near her, with nothing about, before she sits (ticks). */
    private static final int SETTLE = 100;
    private static final double REACH = 24;
    private UUID owner;
    private LivingEntity provoker;
    private int provokedAt = -1000;
    /** Her arms: the very legion a player's are, wielded by her. */
    private final MistressWielder wielder = new MistressWielder(this);
    /** How long nothing has called for her legion (ticks); after a while, it sinks. */
    private int quiet;
    private static final int QUIET = 100;
    /**
     * Who wronged her owner (or her), by who they are: when they first and last did, how many blows and how much,
     * whether one of them came while her owner was low, and whether her owner struck them first.
     */
    private final java.util.Map<UUID, Grudge> grudges = new java.util.HashMap<>();
    /** Players her owner struck, and when: one who only struck back was not the one who began it. */
    private final java.util.Map<UUID, Integer> ownerStruck = new java.util.HashMap<>();
    /** The one she is teaching a lesson, and until when (ticks); null when no one. */
    private UUID scolding;
    private int scoldUntil;
    /** How long she has been far from her owner without getting nearer (ticks). */
    private int stuck;
    private double lastGap = Double.MAX_VALUE;
    /** How long a grudge is kept, how long a lesson lasts, and how much life a lesson always leaves them. */
    private static final int GRUDGE = 6000, SCOLD = 80, BEGAN = 200;
    private static final float SPARED_LIFE = 6;
    /** Client: how roused she is, 0 at rest to 1 in her aggressive mode, eased. */
    private float fury, furyO;
    /** Client: how far she has settled into sitting, 0 standing to 1 sat, eased. */
    private float sit, sitO;
    /** Client: when she last bowed, when she was last struck and by whom, and when she answered it (ticks). */
    private int bowAt = -1000, scornAt = -1000, scornFrom = -1, flickedAt = -1000;
    /** Client: how long her owner has been away, and how long she has stood idle (ticks). */
    private int ownerAway, idle;
    /** Client: her halo's turn (degrees), which speeds up with her fury and slows as she sleeps. */
    private float halo, haloO;
    /**
     * Client, eased 0 to 1: carried (borne along at speed on a hand of hers), asleep (while her owner sleeps), squinting
     * (in a strong light), sheltering (in the rain).
     */
    private float carry, carryO, sleep, sleepO, squint, squintO, shelter, shelterO;
    /** Client: an animation shown on demand, and when (to test it without waiting for its moment). */
    private Showing showing;
    private int showingAt;
    /** Server: when her present part of the game of snow began, and how long until she may play again (ticks). */
    private int snowAt, snowRest = 200;
    /** Client: when the present part of the game of snow began here (its phases come from the server). */
    private int snowSeen;
    /** Where her owner stood last tick, and for how long they have stood still. */
    private net.minecraft.world.phys.Vec3 ownerLast;
    private int ownerStill;

    public ArmsMistress(EntityType<? extends ArmsMistress> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        xpReward = 0;
        // (her way never goes through fire or lava)
        setPathfindingMalus(net.minecraft.world.level.pathfinder.BlockPathTypes.LAVA, -1);
        setPathfindingMalus(net.minecraft.world.level.pathfinder.BlockPathTypes.DAMAGE_FIRE, -1);
        setPathfindingMalus(net.minecraft.world.level.pathfinder.BlockPathTypes.DANGER_FIRE, 16);
    }

    public static AttributeSupplier.Builder attributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, Vigor.WHOLE).add(Attributes.MOVEMENT_SPEED, .34)
                .add(Attributes.FOLLOW_RANGE, 48).add(Attributes.KNOCKBACK_RESISTANCE, 1);
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void registerAttributes(net.minecraftforge.event.entity.EntityAttributeCreationEvent event) {
        event.put(ModEntities.ARMS_MISTRESS.get(), attributes().build());
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(MODE, (byte) MistressMode.DEFENSIVE.ordinal());
        entityData.define(OWNER, -1);
        entityData.define(SITTING, false);
        entityData.define(SNOW, (byte) SNOW_NONE);
        entityData.define(SNOW_SPOT, net.minecraft.core.BlockPos.ZERO);
        entityData.define(SNOW_TARGET, -1);
    }

    void bind(UUID owner, MistressMode mode) {
        this.owner = owner;
        entityData.set(MODE, (byte) mode.ordinal());
    }

    public MistressMode mode() {
        return MistressMode.byId(entityData.get(MODE));
    }

    /** Her owner's entity number as clients know it, or -1. */
    public int ownerId() {
        return entityData.get(OWNER);
    }

    public float sit(float partial) {
        return net.minecraft.util.Mth.lerp(partial, sitO, sit);
    }

    public boolean sitting() {
        return entityData.get(SITTING);
    }

    /**
     * Client: shows one of her animations now, whatever her moment ({@code by}: who plays the one striking her, for a
     * scorn). Moments play once; states hold for {@link Showing#HOLD}.
     */
    public void show(Showing what, int by) {
        showing = what;
        showingAt = tickCount;
        if (what == Showing.BOW) bowAt = tickCount;
        if (what == Showing.SCORN || what == Showing.FLICK) scorned(by);
    }

    /** Whether this is being shown on demand, and still within its span. */
    private boolean holding(Showing what) {
        return showing == what && tickCount - showingAt < Showing.HOLD;
    }

    /** Client: she was struck by this entity (told by the server). */
    public void scorned(int attacker) {
        scornAt = tickCount;
        scornFrom = attacker;
    }

    /** Client: how far through her bow (0 to 1; 0 when not bowing). */
    public float bow(float partial) {
        float t = (tickCount - bowAt + partial) / 40;
        return t < 0 || t > 1 ? 0 : t;
    }

    /** Client: how far through her scorn of a blow (0 to 1; 0 when there is none). */
    public float scorn(float partial) {
        float t = (tickCount - scornAt + partial) / 70;
        return t < 0 || t > 1 ? 0 : t;
    }

    /** Client: where the one who struck her is, in degrees from where her body faces (0 when unknown). */
    public float scornYaw(float partial) {
        net.minecraft.world.entity.Entity from = level().getEntity(scornFrom);
        if (from == null) return 0;
        net.minecraft.world.phys.Vec3 d = from.getPosition(partial).subtract(getPosition(partial));
        float yaw = (float) (net.minecraft.util.Mth.atan2(d.z, d.x) * net.minecraft.util.Mth.RAD_TO_DEG) - 90;
        return net.minecraft.util.Mth.wrapDegrees(yaw - net.minecraft.util.Mth.rotLerp(partial, yBodyRotO, yBodyRot));
    }

    /** Client, once per blow, in her aggressive mode, after her look: the one to flick back at, or -1. */
    public int flickDue() {
        if (scornAt == flickedAt || tickCount - scornAt < 40 || tickCount - scornAt > 70 || mode() != MistressMode.AGGRESSIVE && !holding(Showing.FLICK)) return -1;
        flickedAt = scornAt;
        return scornFrom;
    }

    public float carry(float partial) {
        return net.minecraft.util.Mth.lerp(partial, carryO, carry);
    }

    public float asleep(float partial) {
        return net.minecraft.util.Mth.lerp(partial, sleepO, sleep);
    }

    public float squint(float partial) {
        return net.minecraft.util.Mth.lerp(partial, squintO, squint);
    }

    public float shelter(float partial) {
        return net.minecraft.util.Mth.lerp(partial, shelterO, shelter);
    }

    /**
     * Client: how far through tucking a lock of hair back with a hand of shadow (0 to 1; 0 between): once in each
     * half minute she stands at ease, at a moment of her own.
     */
    public float tuck(float partial) {
        if (holding(Showing.TUCK)) {
            float t = (tickCount - showingAt + partial) / 50;
            return t > 1 ? 0 : t;
        }
        if (walkAnimation.speed() > .05F || sitting() || sleep > 0 || shelter > 0 || idle >= 600) return 0;
        float t = ((tickCount + getId() * 97) % 600 + partial - 200) / 50;
        return t < 0 || t > 1 ? 0 : t;
    }

    /** Client: her halo's turn, degrees. */
    public float halo(float partial) {
        return net.minecraft.util.Mth.lerp(partial, haloO, halo);
    }

    /**
     * Client: what she does when long idle (half a minute still): every twenty seconds a yawn (0) or a drum of her
     * fingers (1), in turn; -1 while she is not bored.
     */
    public int boredWith() {
        if (holding(Showing.YAWN) && tickCount - showingAt < 80) return 0;
        if (holding(Showing.DRUM) && tickCount - showingAt < 80) return 1;
        if (idle < 600) return -1;
        return (idle - 600) / 400 % 2;
    }

    /** Client: how far through her idle gesture (0 to 1; 0 between them). */
    public float bored(float partial) {
        if ((holding(Showing.YAWN) || holding(Showing.DRUM)) && tickCount - showingAt < 80)
            return (tickCount - showingAt + partial) / 80;
        if (idle < 600) return 0;
        float t = ((idle - 600) % 400 + partial) / 80;
        return t > 1 ? 0 : t;
    }

    public float fury(float partial) {
        return net.minecraft.util.Mth.lerp(partial, furyO, fury);
    }

    /** Server: her owner, while they are alive in her world (null otherwise). */
    public ServerPlayer owner() {
        if (owner == null || !(level() instanceof ServerLevel server)) return null;
        return server.getPlayerByUUID(owner) instanceof ServerPlayer p && p.isAlive() ? p : null;
    }

    // ------------------------------------------------------------------ what nothing can do to her

    @Override
    public float getHealth() {
        return Vigor.current();
    }

    @Override
    public void setHealth(float health) {
        super.setHealth(Vigor.current());
    }

    @Override
    public boolean isDeadOrDying() {
        return false;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!level().isClientSide && source.getEntity() instanceof LivingEntity attacker && !attacker.getUUID().equals(owner)) {
            provoker = attacker;
            provokedAt = tickCount;
            wronged(attacker, amount);
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> this), new io.github.miguellopesdel.rangi.network.MistressScornPacket(getId(), attacker.getId()));
        }
        return false;
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return true;
    }

    @Override
    public boolean isInvulnerable() {
        return true;
    }

    @Override
    public void kill() {
    }

    @Override
    public void die(DamageSource source) {
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!Mistress.mayLeave(this, reason)) return;
        if (!level().isClientSide) Legion.dismiss(wielder);
        super.remove(reason);
    }

    @Override
    protected void onBelowWorld() {
        LivingEntity master = owner();
        if (master != null && master.level() == level()) teleportTo(master.getX(), master.getY(), master.getZ());
        else teleportTo(getX(), level().getMinBuildHeight() + 128, getZ());
    }

    @Override
    public boolean canBeAffected(MobEffectInstance effect) {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public void checkDespawn() {
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public void tick() {
        // whatever wrote the game's health down, it is hers again
        if (super.getHealth() != Vigor.current()) super.setHealth(Vigor.current());
        super.tick();
        if (level().isClientSide) {
            furyO = fury;
            MistressMode mode = mode();
            float wanted = mode == MistressMode.AGGRESSIVE ? 1 : mode == MistressMode.DEFENSIVE ? .3F : 0;
            // roused all at once; calmed slowly
            fury = net.minecraft.util.Mth.approach(fury, wanted, wanted > fury ? .09F : .015F);
            sitO = sit;
            sit = net.minecraft.util.Mth.approach(sit, sitting() || holding(Showing.SIT) ? 1 : 0, .06F);
            haloO = halo;
            halo += (.9F + 3.5F * fury) * (1 - .75F * sleep);
            // borne along on a hand when she must go fast (her owner running, say)
            double moved = Math.hypot(getX() - xo, getZ() - zo);
            carryO = carry;
            boolean borne = moved > .2 || holding(Showing.CARRIED);
            carry = net.minecraft.util.Mth.approach(carry, borne ? 1 : 0, borne ? .1F : .04F);
            // asleep while her owner sleeps near her; eyes narrowed in a strong light; sheltered from the rain
            net.minecraft.world.entity.Entity sleeper = level().getEntity(ownerId());
            boolean dozing = sleeper instanceof LivingEntity l && l.isSleeping() && distanceToSqr(sleeper) < 16 * 16;
            sleepO = sleep;
            sleep = net.minecraft.util.Mth.approach(sleep, dozing || holding(Showing.SLEEP) ? 1 : 0, .025F);
            net.minecraft.core.BlockPos eyes = net.minecraft.core.BlockPos.containing(getX(), getEyeY(), getZ());
            squintO = squint;
            squint = net.minecraft.util.Mth.approach(squint, level().getBrightness(net.minecraft.world.level.LightLayer.BLOCK, eyes) >= 13 || holding(Showing.SQUINT) ? 1 : 0, .05F);
            shelterO = shelter;
            shelter = net.minecraft.util.Mth.approach(shelter, level().isRainingAt(eyes.above(2)) || holding(Showing.UMBRELLA) ? 1 : 0, .04F);
            // she bows when she comes, and when her owner comes back to her after a while away
            net.minecraft.world.entity.Entity master = level().getEntity(ownerId());
            boolean near = master != null && distanceToSqr(master) < 12 * 12;
            if (tickCount == 5 || near && ownerAway > 200) bowAt = tickCount;
            ownerAway = near ? 0 : ownerAway + 1;
            idle = walkAnimation.speed() < .05F && tickCount - scornAt > 80 ? idle + 1 : 0;
        } else {
            LivingEntity master = owner();
            entityData.set(OWNER, master == null ? -1 : master.getId());
            // (with no owner about, nothing calls for her arms)
            if (master == null && Legion.risen(wielder)) Legion.dismiss(wielder);
            Legion.tickFor(wielder);
        }
    }

    // ------------------------------------------------------------------ what she does

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new Behaviour());
    }

    /** Whether she may strike this: anything living about her, but never her owner, what is theirs, or herself. */
    private boolean prey(LivingEntity e, LivingEntity master) {
        if (e == this || e == master || !e.isAlive() || !e.isAttackable() || e instanceof ArmsMistress || e instanceof ArmorStand) return false;
        if (e instanceof Player p && (p.isCreative() || p.isSpectator())) return false;
        if (e instanceof OwnableEntity pet && master.getUUID().equals(pet.getOwnerUUID())) return false;
        return !e.isPassengerOfSameVehicle(master) && !master.hasPassenger(e);
    }

    private List<LivingEntity> targets(LivingEntity master) {
        MistressMode mode = mode();
        if (mode == MistressMode.PASSIVE) return List.of();
        AABB around = getBoundingBox().inflate(REACH, REACH / 2, REACH);
        if (mode == MistressMode.AGGRESSIVE) {
            List<LivingEntity> all = level().getEntitiesOfClass(LivingEntity.class, around, e -> prey(e, master));
            all.sort(Comparator.comparingDouble(this::distanceToSqr));
            return all;
        }
        // Defensive: whoever struck her owner or her lately, whoever her owner is fighting, whatever has set itself on them.
        List<LivingEntity> threats = new ArrayList<>();
        LivingEntity struck = master.getLastHurtByMob();
        if (struck != null && master.tickCount - master.getLastHurtByMobTimestamp() < 200) threats.add(struck);
        LivingEntity fought = master.getLastHurtMob();
        if (fought != null && master.tickCount - master.getLastHurtMobTimestamp() < 200) threats.add(fought);
        if (provoker != null && tickCount - provokedAt < 200) threats.add(provoker);
        threats.addAll(level().getEntitiesOfClass(Mob.class, around, e -> e.getTarget() == master || e.getTarget() == this));
        threats.removeIf(e -> !prey(e, master) || e.distanceToSqr(this) > REACH * REACH * 2);
        threats.sort(Comparator.comparingDouble(this::distanceToSqr));
        return threats;
    }

    // ------------------------------------------------------------------ her game of snow

    /**
     * In the snow she makes a snowball: a hand of shadow scoops snow off the ground three times, she packs it in her
     * hands and holds it, then throws it at her owner (a snowball, harmless). If a foe comes while she has it ready
     * she hurls it at the foe instead, so hard that the ground breaks where it lands. Not when roused. Whether it has
     * her this tick (then she does nothing else).
     */
    private boolean snowPlay(LivingEntity master) {
        int phase = entityData.get(SNOW), t = tickCount - snowAt;
        ServerLevel server = (ServerLevel) level();
        if (phase == SNOW_NONE) {
            // now and then, if there is snow about, she takes a fancy to it (not madly: a chance every few seconds)
            if (snowRest > 0) snowRest--;
            if (snowRest > 0 || tickCount % SNOW_THOUGHT != 0 || random.nextFloat() >= SNOW_FANCY || mode() == MistressMode.AGGRESSIVE
                    || distanceToSqr(master) > 10 * 10) return false;
            net.minecraft.core.BlockPos spot = snowNear(master);
            if (spot == null) return false;
            entityData.set(SNOW_SPOT, spot);
            snow(SNOW_SEEK);
            return true;
        }
        if (phase != SNOW_SEEK) getNavigation().stop();
        // a foe while the ball is ready (or nearly): it goes at the foe, with all her strength
        if ((phase == SNOW_PACK && t > PACK / 2 || phase == SNOW_HOLD)) {
            LivingEntity foe = foe(master);
            if (foe != null) {
                entityData.set(SNOW_TARGET, foe.getId());
                snow(SNOW_HURL);
                return true;
            }
        }
        // a foe before there is a ball to throw: she leaves the snow and sees to it the usual way
        if (phase == SNOW_SEEK || phase == SNOW_GATHER || phase == SNOW_STOOP || phase == SNOW_PACK && t <= PACK / 2) {
            if (foe(master) != null) {
                snow(SNOW_NONE);
                snowRest = 200;
                return false;
            }
        }
        Entity target = level().getEntity(entityData.get(SNOW_TARGET));
        switch (phase) {
            case SNOW_SEEK -> {
                // she walks over to it, unhurried; at it, she gathers it with a hand of shadow or stoops for it herself
                net.minecraft.core.BlockPos spot = entityData.get(SNOW_SPOT);
                Vec3 to = Vec3.atBottomCenterOf(spot);
                double d = new Vec3(to.x - getX(), 0, to.z - getZ()).lengthSqr();
                if (d < 1.4 * 1.4) {
                    getNavigation().stop();
                    snow(random.nextBoolean() ? SNOW_GATHER : SNOW_STOOP);
                } else if (t > SNOW_WALK || distanceToSqr(master) > 14 * 14) {
                    getNavigation().stop();
                    snow(SNOW_NONE);
                    snowRest = 400;
                } else if (t % 10 == 0) {
                    getNavigation().moveTo(to.x, spot.getY() + 1, to.z, .9);
                }
                getLookControl().setLookAt(to.x, spot.getY() + 1, to.z);
            }
            case SNOW_GATHER, SNOW_STOOP -> {
                net.minecraft.core.BlockPos spot = entityData.get(SNOW_SPOT);
                getLookControl().setLookAt(spot.getX() + .5, spot.getY() + 1, spot.getZ() + .5);
                if (phase == SNOW_STOOP) {
                    // stooped over it, she faces it
                    float yaw = (float) (Mth.atan2(spot.getZ() + .5 - getZ(), spot.getX() + .5 - getX()) * Mth.RAD_TO_DEG) - 90;
                    setYRot(yaw);
                    setYBodyRot(yaw);
                    setYHeadRot(yaw);
                }
                if (t % 20 == 9) scoop(server, spot);
                if (t >= GATHER) snow(SNOW_PACK);
            }
            case SNOW_PACK -> {
                getLookControl().setLookAt(getX() + Math.sin(-yBodyRot * Mth.DEG_TO_RAD), getEyeY() - 1, getZ() + Math.cos(yBodyRot * Mth.DEG_TO_RAD));
                if (t % 10 == 0) server.playSound(null, getX(), getY(), getZ(), SoundEvents.SNOW_STEP, SoundSource.NEUTRAL, .4F, 1.2F + random.nextFloat() * .3F);
                if (t >= PACK) snow(SNOW_HOLD);
            }
            case SNOW_HOLD -> {
                getLookControl().setLookAt(master, 30, 30);
                if (distanceToSqr(master) > 12 * 12) {
                    snow(SNOW_NONE);
                    snowRest = 300;
                } else if (t >= 30 && hasLineOfSight(master) && (random.nextInt(40) == 0 || t >= HOLD)) {
                    entityData.set(SNOW_TARGET, master.getId());
                    snow(SNOW_THROW);
                }
            }
            case SNOW_THROW -> {
                if (target != null) getLookControl().setLookAt(target, 60, 60);
                if (t == 6 && target != null) throwAt(server, target);
                if (t >= THROW) {
                    snow(SNOW_NONE);
                    snowRest = 600 + random.nextInt(600);
                }
            }
            case SNOW_HURL -> {
                if (target != null) getLookControl().setLookAt(target, 90, 90);
                if (t == 9 && target instanceof LivingEntity foe && foe.isAlive()) hurl(server, foe);
                if (t >= HURL) {
                    snow(SNOW_NONE);
                    snowRest = 400;
                }
            }
            default -> snow(SNOW_NONE);
        }
        return true;
    }

    private void snow(int phase) {
        entityData.set(SNOW, (byte) phase);
        snowAt = tickCount;
    }

    /**
     * The nearest snow about her she can reach and stand by, not far from her owner: snow lying, a block of it, powder
     * snow, or ground under snow, open above.
     */
    private net.minecraft.core.BlockPos snowNear(LivingEntity master) {
        net.minecraft.core.BlockPos at = blockPosition();
        List<net.minecraft.core.BlockPos> found = new ArrayList<>();
        for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(at.offset(-SNOW_LOOK, -3, -SNOW_LOOK), at.offset(SNOW_LOOK, 2, SNOW_LOOK))) {
            if (p.distToCenterSqr(master.position()) > 14 * 14) continue;
            net.minecraft.world.level.block.state.BlockState state = level().getBlockState(p);
            boolean lying = state.is(net.minecraft.world.level.block.Blocks.SNOW);
            boolean snowy = lying || state.is(net.minecraft.world.level.block.Blocks.SNOW_BLOCK) || state.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW)
                    || state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY)
                    && state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY);
            if (snowy && (lying || level().getBlockState(p.above()).isAir())) found.add(p.immutable());
        }
        found.sort(Comparator.comparingDouble(p -> p.distToCenterSqr(position())));
        // the nearest she can walk to (only the first few are tried: finding a way is not cheap)
        for (int i = 0; i < Math.min(6, found.size()); i++) {
            net.minecraft.core.BlockPos p = found.get(i);
            if (p.distToCenterSqr(position()) < 2 * 2 || getNavigation().createPath(p.above(), 1) != null) return p;
        }
        return null;
    }


    /** A scoop of snow, taken gently: a layer of lying snow goes; a block of snow or snowy ground only gives some. */
    private void scoop(ServerLevel server, net.minecraft.core.BlockPos spot) {
        net.minecraft.world.level.block.state.BlockState state = server.getBlockState(spot);
        if (state.is(net.minecraft.world.level.block.Blocks.SNOW) && server.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_MOBGRIEFING)) {
            int layers = state.getValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS);
            server.setBlock(spot, layers > 1 ? state.setValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS, layers - 1)
                    : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        }
        server.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, net.minecraft.world.level.block.Blocks.SNOW_BLOCK.defaultBlockState()),
                spot.getX() + .5, spot.getY() + 1, spot.getZ() + .5, 10, .2, .05, .2, .05);
        server.playSound(null, spot, SoundEvents.SNOW_BREAK, SoundSource.NEUTRAL, .35F, 1.3F);
    }

    /** The nearest hostile thing in sight, or one going for her owner or her. */
    private LivingEntity foe(LivingEntity master) {
        List<LivingEntity> threats = targets(master);
        if (!threats.isEmpty()) return threats.get(0);
        LivingEntity nearest = null;
        for (Mob m : level().getEntitiesOfClass(Mob.class, getBoundingBox().inflate(16), m -> m instanceof net.minecraft.world.entity.monster.Enemy && m.isAlive() && hasLineOfSight(m))) {
            if (nearest == null || m.distanceToSqr(this) < nearest.distanceToSqr(this)) nearest = m;
        }
        return nearest;
    }

    /** Where her right hand is when it lets a snowball go: up beside her right shoulder. */
    private Vec3 throwingHand() {
        Vec3 side = Vec3.directionFromRotation(0, yBodyRot - 90);
        return position().add(side.scale(.35)).add(0, 2.0, 0);
    }

    /** A playful throw: a snowball at her owner, in an easy arc. */
    private void throwAt(ServerLevel server, Entity target) {
        Vec3 from = throwingHand(), to = target.getEyePosition();
        net.minecraft.world.entity.projectile.Snowball ball = new net.minecraft.world.entity.projectile.Snowball(server, this);
        ball.setPos(from);
        Vec3 d = to.subtract(from);
        ball.shoot(d.x, d.y + d.horizontalDistance() * .12, d.z, 1.1F, 1.5F);
        server.addFreshEntity(ball);
        server.playSound(null, getX(), getY(), getZ(), SoundEvents.SNOWBALL_THROW, SoundSource.NEUTRAL, .6F, .9F + random.nextFloat() * .2F);
    }

    /**
     * Hurled with all her strength: it reaches the foe at once (or whatever stands in the way), strikes it down and
     * opens the ground where it lands. The ground is spared without mob griefing; bedrock, obsidian and blocks that
     * hold things always are.
     */
    private void hurl(ServerLevel server, LivingEntity foe) {
        Vec3 from = throwingHand(), aim = foe.position().add(0, foe.getBbHeight() * .5, 0);
        net.minecraft.world.phys.BlockHitResult wall = server.clip(new net.minecraft.world.level.ClipContext(from, aim,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, this));
        Vec3 hit = wall.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? wall.getLocation() : aim;
        // its way: a streak of snow
        Vec3 way = hit.subtract(from);
        for (double k = 0; k < 1; k += .5 / Math.max(.5, way.length()))
            server.sendParticles(ParticleTypes.SNOWFLAKE, from.x + way.x * k, from.y + way.y * k, from.z + way.z * k, 2, .03, .03, .03, 0);
        if (hit == aim) {
            DamageSource source = new DamageSource(server.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                    .getHolderOrThrow(ModDamageTypes.MISTRESS), this);
            foe.invulnerableTime = 0;
            foe.hurt(source, 60);
            Vec3 push = way.normalize();
            foe.push(push.x * 2.5, .6, push.z * 2.5);
            foe.hurtMarked = true;
        }
        // the ground opens where it lands
        net.minecraft.core.BlockPos centre = net.minecraft.core.BlockPos.containing(hit.x, hit.y - (hit == aim ? foe.getBbHeight() * .5 : 0), hit.z);
        if (server.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_MOBGRIEFING)) {
            for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(centre.offset(-3, -3, -3), centre.offset(3, 3, 3))) {
                double d = p.distToCenterSqr(centre.getX() + .5, centre.getY() + .5, centre.getZ() + .5);
                if (d > 2.6 * 2.6 + random.nextDouble() * 1.5) continue;
                net.minecraft.world.level.block.state.BlockState state = server.getBlockState(p);
                if (state.isAir() || state.hasBlockEntity() || state.getDestroySpeed(server, p) < 0 || state.getDestroySpeed(server, p) >= 40) continue;
                server.destroyBlock(p, random.nextInt(4) == 0, this);
            }
        }
        server.sendParticles(ParticleTypes.EXPLOSION_EMITTER, hit.x, hit.y, hit.z, 1, 0, 0, 0, 0);
        server.sendParticles(ParticleTypes.SNOWFLAKE, hit.x, hit.y, hit.z, 120, 1.2, .8, 1.2, .25);
        server.playSound(null, hit.x, hit.y, hit.z, SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE, 1.4F, .9F);
        server.playSound(null, getX(), getY(), getZ(), SoundEvents.SNOWBALL_THROW, SoundSource.HOSTILE, 1, .5F);
    }

    /**
     * Client, shown on demand: where the game of snow is, ticks into it: its phase and the ticks into that phase
     * (gathering, packing, then holding and throwing it, or hurling it); null when it is over.
     */
    private float[] snowShown(float partial) {
        if (showing != Showing.SNOWBALL && showing != Showing.SCOOP && showing != Showing.HURL) return null;
        float e = tickCount - showingAt + partial;
        if (e < GATHER) return new float[]{showing == Showing.SCOOP ? SNOW_STOOP : SNOW_GATHER, e};
        if ((e -= GATHER) < PACK) return new float[]{SNOW_PACK, e};
        if (showing == Showing.HURL) return (e -= PACK) < HURL ? new float[]{SNOW_HURL, e} : null;
        if ((e -= PACK) < 40) return new float[]{SNOW_HOLD, e};
        return (e -= 40) < THROW ? new float[]{SNOW_THROW, e} : null;
    }

    /** Client: what she is at in her game of snow (a SNOW_ phase). */
    public int snowPhase() {
        float[] shown = snowShown(0);
        return shown != null ? (int) shown[0] : entityData.get(SNOW);
    }

    /** Client: how long she has been at it (ticks). */
    public float snowTime(float partial) {
        float[] shown = snowShown(partial);
        return shown != null ? shown[1] : tickCount - snowSeen + partial;
    }

    /** Client: the snow she scoops, its top's middle (shown on demand: the ground just before her). */
    public Vec3 snowSpot() {
        if (snowShown(0) != null) return position().add(Vec3.directionFromRotation(0, yBodyRot).scale(1.1)).add(0, .05, 0);
        net.minecraft.core.BlockPos p = entityData.get(SNOW_SPOT);
        return new Vec3(p.getX() + .5, p.getY() + (level().getBlockState(p).is(net.minecraft.world.level.block.Blocks.SNOW) ? .15 : 1), p.getZ() + .5);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (SNOW.equals(key)) snowSeen = tickCount;
    }

    // ------------------------------------------------------------------ her grudges

    /** Server: someone struck her owner (or her) so hard. */
    public void wronged(LivingEntity attacker, float amount) {
        if (attacker == this || attacker instanceof ArmsMistress || attacker.getUUID().equals(owner)) return;
        Grudge g = grudges.computeIfAbsent(attacker.getUUID(), k -> new Grudge());
        if (g.blows == 0) {
            g.first = tickCount;
            Integer began = ownerStruck.get(attacker.getUUID());
            g.provoked = began != null && tickCount - began < BEGAN;
        }
        g.last = tickCount;
        g.blows++;
        g.dealt += amount;
        LivingEntity master = owner();
        if (master != null && master.getHealth() - amount <= master.getMaxHealth() * .4F) g.whileLow = true;
    }

    /** Server: her owner struck this player (so a blow back from them is not the start of anything). */
    public void ownerStruck(LivingEntity victim) {
        if (victim instanceof Player) ownerStruck.put(victim.getUUID(), tickCount);
    }

    /** Whether she holds this one's wrongs against them still. */
    public boolean holdsGrudge(Entity e) {
        Grudge g = grudges.get(e.getUUID());
        return g != null && tickCount - g.last < GRUDGE;
    }

    /** As much of a blow as she lets land: a player she is teaching a lesson is hit lightly and never brought low. */
    public float temper(LivingEntity victim, float damage) {
        if (!(victim instanceof Player) || mode() == MistressMode.AGGRESSIVE) return damage;
        Grudge g = grudges.get(victim.getUUID());
        if (g != null && g.enemy(true)) return damage;
        return Math.min(Math.min(damage, 2), Math.max(0, victim.getHealth() + victim.getAbsorptionAmount() - SPARED_LIFE));
    }

    /**
     * Whom she goes after for a grudge now (not in her passive mode): the nearest who wronged her owner and is about,
     * with all her arms on them; a lesson lasts a few seconds and settles the grudge. Whether one has her now.
     */
    private boolean avenge(LivingEntity master) {
        grudges.values().removeIf(g -> tickCount - g.last >= GRUDGE);
        ownerStruck.values().removeIf(at -> tickCount - at >= BEGAN);
        if (mode() == MistressMode.PASSIVE || grudges.isEmpty()) return false;
        if (scolding != null) {
            if (tickCount < scoldUntil && ((ServerLevel) level()).getEntity(scolding) instanceof LivingEntity p && p.isAlive()) return true;
            grudges.remove(scolding);
            scolding = null;
            Legion.dismiss(wielder);
            return false;
        }
        LivingEntity nearest = null;
        for (UUID id : grudges.keySet()) {
            if (!(((ServerLevel) level()).getEntity(id) instanceof LivingEntity e) || !e.isAlive() || e.distanceToSqr(master) > 32 * 32
                    || e instanceof Player p && (p.isCreative() || p.isSpectator()) || master.isAlliedTo(e)) continue;
            if (nearest == null || e.distanceToSqr(this) < nearest.distanceToSqr(this)) nearest = e;
        }
        if (nearest == null) return false;
        int count = Muster.arms(Muster.need(nearest.getMaxHealth()), MistressWielder.ARMS);
        if (Legion.focusOf(wielder) != nearest.getId()) Legion.focus(wielder, nearest, count);
        Legion.muster(wielder, count);
        if (!grudges.get(nearest.getUUID()).enemy(nearest instanceof Player)) {
            scolding = nearest.getUUID();
            scoldUntil = tickCount + SCOLD;
        }
        return true;
    }

    /**
     * Her legion: out while something calls for it (in her aggressive mode it hunts everyone about but her owner;
     * in her defensive one it keeps her owner's back), sunk after a quiet while; never out in her passive mode.
     */
    private void arms(LivingEntity master) {
        MistressMode mode = mode();
        List<LivingEntity> foes = mode == MistressMode.PASSIVE || master.level() != level() ? List.of() : targets(master);
        boolean called = !foes.isEmpty();
        quiet = called ? 0 : quiet + 1;
        if (called) {
            int count = called(foes, master);
            Legion.wield(wielder, mode == MistressMode.AGGRESSIVE ? Legion.Behavior.HUNT_ALL : Legion.Behavior.REARGUARD, count);
            Legion.muster(wielder, count);
        } else if (Legion.risen(wielder) && (mode == MistressMode.PASSIVE || quiet > QUIET)) Legion.dismiss(wielder);
    }

    /**
     * How many arms the fight calls for (see Muster): asked by what she would strike, and, keeping her owner's
     * back, by every hostile thing about them too.
     */
    private int called(List<LivingEntity> foes, LivingEntity master) {
        java.util.Set<LivingEntity> all = new java.util.HashSet<>(foes);
        if (mode() == MistressMode.DEFENSIVE)
            all.addAll(level().getEntitiesOfClass(Mob.class, master.getBoundingBox().inflate(18),
                    m -> m instanceof net.minecraft.world.entity.monster.Enemy && m.isAlive()));
        double asked = 0;
        for (LivingEntity e : all) asked += Muster.need(e.getMaxHealth());
        return Muster.arms(asked, MistressWielder.ARMS);
    }

    /**
     * How near she keeps (a share of her usual distance): closer at night under the open sky, and closer still
     * underground; 1 otherwise.
     */
    private double closeness(LivingEntity master) {
        net.minecraft.core.BlockPos at = master.blockPosition();
        if (!level().canSeeSky(at) && at.getY() < level().getSeaLevel()) return .5;
        return level().isNight() ? .65 : 1;
    }

    /**
     * After her owner: walking, or (far off, or a while far without getting any nearer) stepping through the dark
     * to their side. She keeps out of doorways while she waits.
     */
    private void follow(LivingEntity master) {
        double d = distanceToSqr(master), k = closeness(master), gap = Math.sqrt(d);
        stuck = gap > 4 * k && gap > lastGap - .05 ? stuck + 1 : 0;
        lastGap = gap;
        if ((gap > 16 * k || stuck > 40) && stepTo(master)) return;
        if (gap > 4 * k) getNavigation().moveTo(master, gap > 10 * k ? 1.6 : 1.1);
        else if (gap < Math.max(1.5, 2.5 * k)) {
            getNavigation().stop();
            if (tickCount % 10 == 0) clearDoorway();
        }
        getLookControl().setLookAt(master, 20, 20);
    }

    /** Through the dark to a free, safe place beside her owner (never into fire or lava). Whether she found one. */
    private boolean stepTo(LivingEntity master) {
        Vec3 back = Vec3.directionFromRotation(0, master.getYRot()).scale(-1);
        for (int turn = 0; turn < 8; turn++) {
            Vec3 spot = master.position().add(back.yRot(turn * (float) Math.PI / 4).scale(1.8));
            net.minecraft.core.BlockPos feet = net.minecraft.core.BlockPos.containing(spot);
            if (!level().noCollision(this, getBoundingBox().move(spot.subtract(position()))) || !safe(feet)) continue;
            ((ServerLevel) level()).sendParticles(ParticleTypes.SQUID_INK, getX(), getY(1), getZ(), 20, .3, .7, .3, .02);
            teleportTo(spot.x, spot.y, spot.z);
            getNavigation().stop();
            stuck = 0;
            lastGap = Double.MAX_VALUE;
            ((ServerLevel) level()).sendParticles(ParticleTypes.SQUID_INK, spot.x, spot.y + 1, spot.z, 20, .3, .7, .3, .02);
            return true;
        }
        return false;
    }

    /** Ground to stand on, and no fire or lava where she would stand. */
    private boolean safe(net.minecraft.core.BlockPos feet) {
        var below = level().getBlockState(feet.below());
        if (below.getCollisionShape(level(), feet.below()).isEmpty() || below.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK)) return false;
        for (net.minecraft.core.BlockPos p : new net.minecraft.core.BlockPos[]{feet, feet.above()}) {
            var state = level().getBlockState(p);
            if (state.is(net.minecraft.tags.BlockTags.FIRE) || !state.getFluidState().isEmpty() && state.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) return false;
        }
        return true;
    }

    /** Standing in a doorway (a door or a gate), she steps out of it to the nearest free place beside. */
    private void clearDoorway() {
        net.minecraft.core.BlockPos at = blockPosition();
        if (!doorway(at)) return;
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            for (int far = 1; far <= 2; far++) {
                net.minecraft.core.BlockPos to = at.relative(side, far);
                if (doorway(to) || !safe(to) || !level().noCollision(this, getBoundingBox().move(Vec3.atBottomCenterOf(to).subtract(position()))))
                    continue;
                getNavigation().moveTo(to.getX() + .5, to.getY(), to.getZ() + .5, 1.0);
                return;
            }
        }
    }

    private boolean doorway(net.minecraft.core.BlockPos at) {
        for (net.minecraft.core.BlockPos p : new net.minecraft.core.BlockPos[]{at, at.above()}) {
            var block = level().getBlockState(p).getBlock();
            if (block instanceof net.minecraft.world.level.block.DoorBlock || block instanceof net.minecraft.world.level.block.FenceGateBlock) return true;
        }
        return false;
    }

    private final class Behaviour extends Goal {
        Behaviour() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return owner() != null;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity master = owner();
            if (master == null) {
                entityData.set(SITTING, false);
                return;
            }
            boolean still = ownerLast != null && master.position().distanceToSqr(ownerLast) < .04 * .04;
            ownerLast = master.position();
            ownerStill = still ? ownerStill + 1 : 0;
            if (!avenge(master)) arms(master);
            if (snowPlay(master)) {
                entityData.set(SITTING, false);
                return;
            }
            boolean rest = mode() == MistressMode.PASSIVE && ownerStill > SETTLE && distanceToSqr(master) < 6 * 6;
            entityData.set(SITTING, rest);
            if (rest) {
                getNavigation().stop();
                getLookControl().setLookAt(master, 10, 10);
                return;
            }
            follow(master);
        }
    }
}
