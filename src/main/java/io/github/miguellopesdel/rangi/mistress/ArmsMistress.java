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
public final class ArmsMistress extends PathfinderMob implements io.github.miguellopesdel.rangi.keep.Keepable {
    private static final EntityDataAccessor<Byte> MODE = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BYTE);
    /** Her owner's entity number, for clients (-1 with no owner about). */
    private static final EntityDataAccessor<Integer> OWNER = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.INT);
    /** Resting: sat on the palm of one of her own arms, floating. */
    private static final EntityDataAccessor<Boolean> SITTING = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BOOLEAN);
    /** Her game of snow: what she is at (see the SNOW_ phases), where she takes the snow from, and at whom she throws. */
    private static final EntityDataAccessor<Byte> SNOW = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<net.minecraft.core.BlockPos> SNOW_SPOT = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BLOCK_POS);
    private static final EntityDataAccessor<Integer> SNOW_TARGET = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.INT);
    /** Pointing something out to her owner: whether she is, and what at (a danger, an ore). */
    /** How she answers what befalls her owner (a REACT_ kind in the low bits, a count above, so each is told once). */
    private static final EntityDataAccessor<Integer> REACTION = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.INT);
    /** A bow (a great foe of theirs down, a level gained), scorn (a long fall), her eyes covered (they died). */
    public static final int REACT_BOW = 1, REACT_SCORN = 2, REACT_COVER = 3;
    /** Leaning on a wall, her arms crossed, while her owner stays put. */
    private static final EntityDataAccessor<Boolean> LEANING = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BOOLEAN);
    /** A small task of a hand of hers (a CHORE_ kind), and where: the water she fishes in, the flower she picks. */
    private static final EntityDataAccessor<Byte> CHORE = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<net.minecraft.core.BlockPos> CHORE_AT = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BLOCK_POS);
    public static final int CHORE_NONE = 0, CHORE_FISH = 1, CHORE_FLOWER = 2;
    /** How long a flower takes: reached for, picked at PICK, the hand gone again at FLOWER (ticks). */
    public static final int PICK = 30, FLOWER = 50;
    private static final EntityDataAccessor<Boolean> POINTING = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<net.minecraft.core.BlockPos> POINT_AT = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BLOCK_POS);
    /** The face she chose to show as she speaks (a FACE_ kind; FACE_NONE: her mouth follows her state). */
    private static final EntityDataAccessor<Byte> FACE = SynchedEntityData.defineId(ArmsMistress.class, EntityDataSerializers.BYTE);
    public static final int FACE_NONE = 0, FACE_SMILE = 1, FACE_SMIRK = 2, FACE_STERN = 3, FACE_OPEN = 4;
    private int faceUntil;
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
    private static final int SETTLE = 600;
    private UUID owner;
    private LivingEntity provoker;
    private int provokedAt = -1000;
    /** The foe she is going after, away from her owner if need be (see pursue). */
    private LivingEntity quarry;
    /** Her arms: the very legion a player's are, wielded by her. */
    private final MistressWielder wielder = new MistressWielder(this);
    /** Out in her vale, ownerless: the one she set out to kill there, whom her arms beat down (see mistress.wild). */
    private UUID wildPrey;
    /** How long nothing has called for her legion (ticks); after a while, it sinks. */
    private int quiet;
    private static final int QUIET = 100;
    /** Players her owner struck, and when (game time): one who only struck back was not the one who began it. */
    private final java.util.Map<UUID, Long> ownerStruck = new java.util.HashMap<>();
    /** When she may next close her owner's own dome over them, low on life (ticks). */
    private int shelterAgain;
    /** The one she is teaching a lesson, and until when (ticks); null when no one. */
    private UUID scolding;
    private int scoldUntil;
    /** How long she has been far from her owner without getting nearer (ticks). */
    private int stuck;
    private double lastGap = Double.MAX_VALUE;
    /** How long a lesson lasts, and how long a blow back counts as answering her owner's (ticks). */
    private static final int SCOLD = 80, BEGAN = 200;
    private static final float SPARED_LIFE = 6;
    /** Client: how roused she is, 0 at rest to 1 in her aggressive mode, eased. */
    private float fury, furyO;
    /** Client: how far she has settled into sitting, 0 standing to 1 sat, eased. */
    private float sit, sitO;
    /** Client: when she last bowed, when she was last struck and by whom, and when she answered it (ticks). */
    private int bowAt = -1000, scornAt = -1000, scornFrom = -1, flickedAt = -1000;
    /** Client: when she covered her eyes (ticks), and for how long she does. */
    private int coverAt = -1000;
    private static final float COVER = 100;
    /** Server: how many reactions she has told, when she may bow again, and how far her owner has been falling. */
    private int reactions, bowAgain, standUntil;
    private float fallPeak;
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
    /** Client: her lean, eased; how long she has sat (for the pebbles, toppled and begun again after five); when the hand's task began. */
    private float leanNow, leanO;
    private int seated, choreSeen;
    /** Server: where she settles while her owner stays put, facing which way, and whether she leans there (or sits). */
    private net.minecraft.core.BlockPos restSpot;
    private float restYaw;
    private boolean restLeans, restSought;
    /** Server: when the next fish comes, and when she may next think of a flower (ticks). */
    private int nextFish = -1, flowerAgain = 2400, choreAt;
    /** Client: her pointing arm, eased. Server: until when she points (ticks), and what she pointed out lately, until when. */
    private float point, pointO;
    private int pointUntil, warnAgain, senseAgain = 1200;
    private final java.util.Map<Object, Integer> pointedOut = new java.util.HashMap<>();
    /** How long she points; how long before the same thing is pointed out again (ticks). */
    private static final int POINT = 40, AGAIN = 600;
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
        entityData.define(REACTION, 0);
        entityData.define(LEANING, false);
        entityData.define(CHORE, (byte) CHORE_NONE);
        entityData.define(CHORE_AT, net.minecraft.core.BlockPos.ZERO);
        entityData.define(POINTING, false);
        entityData.define(POINT_AT, net.minecraft.core.BlockPos.ZERO);
        entityData.define(FACE, (byte) FACE_NONE);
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

    /** Client: how far she leans on a wall, arms crossed (0 to 1, eased). */
    public float lean(float partial) {
        return net.minecraft.util.Mth.lerp(partial, leanO, leanNow);
    }

    /** Client: how many pebbles she has stacked beside her, sitting long (0 to 5). */
    public int pebbles() {
        return holding(Showing.PEBBLES) ? Math.min(5, (tickCount - showingAt) / 25) : Math.min(5, seated / 80);
    }

    /** Client: the small task a hand of hers is at (a CHORE_ kind; shown on demand too). */
    public int chore() {
        if (holding(Showing.FISH)) return CHORE_FISH;
        if (holding(Showing.FLOWER) && tickCount - showingAt < FLOWER) return CHORE_FLOWER;
        return entityData.get(CHORE);
    }

    /** Client: how long the hand has been at it (ticks). */
    public float choreTime(float partial) {
        return (holding(Showing.FISH) || holding(Showing.FLOWER) ? tickCount - showingAt : tickCount - choreSeen) + partial;
    }

    /** Client: where the hand is at its task: on the water, or at the flower (shown on demand: on the ground ahead). */
    public Vec3 choreSpot() {
        if (holding(Showing.FISH) || holding(Showing.FLOWER))
            return position().add(Vec3.directionFromRotation(0, yBodyRot).scale(2.5)).add(0, holding(Showing.FISH) ? -.1 : .1, 0);
        net.minecraft.core.BlockPos p = entityData.get(CHORE_AT);
        return new Vec3(p.getX() + .5, p.getY() + (entityData.get(CHORE) == CHORE_FISH ? .85 : .3), p.getZ() + .5);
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
        if (what == Showing.COVER) coverAt = tickCount;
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

    /** Client: how far her arm is raised to point something out (0 to 1, eased). */
    public float pointing(float partial) {
        return net.minecraft.util.Mth.lerp(partial, pointO, point);
    }

    /** Client: how far through covering her eyes (0 to 1; 0 when not). */
    public float cover(float partial) {
        float t = (tickCount - coverAt + partial) / COVER;
        return t < 0 || t > 1 ? 0 : t;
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
        // (scorn of her owner, after a fall of theirs, is never answered with a flick)
        if (scornAt == flickedAt || scornFrom == ownerId() || tickCount - scornAt < 40 || tickCount - scornAt > 70 || mode() != MistressMode.AGGRESSIVE && !holding(Showing.FLICK)) return -1;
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

    /** Server, out in her vale: her arms go after this one to kill them (null: no one). */
    public void huntDown(LivingEntity prey) {
        wildPrey = prey == null ? null : prey.getUUID();
    }

    // ------------------------------------------------------------------ her arms at her own bidding, in her vale

    /** Ownerless, in her vale: the one she chose to keep (see MistressWielder.guarded), or null. */
    private UUID ward;
    /** What her arms were bidden to do there, until when (tick), and the foe they beat down (with more to come: sweeping). */
    private Legion.Behavior bidden;
    private UUID biddenFoe;
    private boolean sweeping;

    /** Server: the one she keeps in her vale (null when none). */
    public ServerPlayer ward() {
        if (ward == null || !(level() instanceof ServerLevel server)) return null;
        return server.getPlayerByUUID(ward) instanceof ServerPlayer p && p.isAlive() ? p : null;
    }

    /**
     * Server, ownerless: her arms do this until she lets them go (see unbid), keeping {@code keep} (who they never strike), on
     * {@code foe} when they beat one down (sweeping: one after another, every foe about the one she keeps).
     */
    public void bid(Legion.Behavior behavior, ServerPlayer keep, LivingEntity foe, boolean sweep) {
        ward = keep == null ? null : keep.getUUID();
        bidden = behavior;
        biddenFoe = foe == null ? null : foe.getUUID();
        sweeping = sweep;
    }

    /** Server: her arms go back (whatever they were bidden in her vale). */
    public void unbid() {
        bidden = null;
        biddenFoe = null;
        sweeping = false;
        if (owner == null && wildPrey == null && Legion.risen(wielder)) Legion.dismiss(wielder);
    }

    /** Server: what her arms are bidden to do in her vale now, or null. */
    public Legion.Behavior bidden() {
        return bidden;
    }

    /** Ownerless: keep doing what she bade her arms do; false when there is nothing (more) to do. */
    private boolean obeyBidding() {
        if (bidden == null) return false;
        if (bidden == Legion.Behavior.ATTACK && tickCount % 40 == 0) {
            LivingEntity next = nextFoe();
            if (next == null) {
                io.github.miguellopesdel.rangi.mistress.wild.AmayaWild.armsDone(this, "Your legion's war is over: no foe is left about the one you keep.");
                bidden = null;
                return false;
            }
            if (!next.isAlive()) {
                // only things beyond dying are left (spirits): her arms go to tear them apart, one after another
                bidden = Legion.Behavior.BEATDOWN;
                biddenFoe = next.getUUID();
                sweeping = true;
            }
        }
        if (bidden != Legion.Behavior.BEATDOWN) {
            Legion.wield(wielder, bidden);
            if (bidden == Legion.Behavior.CLOSED || bidden == Legion.Behavior.BARRIER) holdInDome();
            return true;
        }
        LivingEntity foe = biddenFoe == null ? null : ((ServerLevel) level()).getEntity(biddenFoe) instanceof LivingEntity e
                && io.github.miguellopesdel.rangi.mistress.mind.Foes.present(e) ? e : null;
        if (foe == null && sweeping) foe = nextFoe();
        if (foe == null) {
            io.github.miguellopesdel.rangi.mistress.wild.AmayaWild.armsDone(this, sweeping
                    ? "Your arms cleared every foe about the one you keep." : "Your arms brought down what you set them on.");
            bidden = null;
            return false;
        }
        biddenFoe = foe.getUUID();
        if (!foe.isAlive()) {
            rend(foe);
            return true;
        }
        if (Legion.focusOf(wielder) != foe.getId()) Legion.focus(wielder, foe, MistressWielder.ARMS);
        Legion.muster(wielder, MistressWielder.ARMS);
        chase(foe);
        return true;
    }

    /** How far her arms reach a foe from where she stands; beyond it she goes after it, and far beyond, she is there at once. */
    private static final double STRIKE_NEAR = 18, STRIKE_FAR = 64;

    /** She goes after the foe her arms beat down: walking, or (far off, or unreachable) there in a breath. */
    private void chase(LivingEntity foe) {
        if (foe.level() != level()) return;
        double gap = io.github.miguellopesdel.rangi.arms.Ranges.gap(foe, position());
        if (gap <= STRIKE_NEAR) {
            getNavigation().stop();
            return;
        }
        if (gap > STRIKE_FAR || tickCount % 40 == 0 && !getNavigation().isInProgress() && !getNavigation().moveTo(foe, 1.4)) {
            Vec3 toward = position().subtract(foe.position()).multiply(1, 0, 1);
            Vec3 dir = toward.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : toward.normalize();
            double reach = foe.getBbWidth() / 2 + 8;
            int x = net.minecraft.util.Mth.floor(foe.getX() + dir.x * reach), z = net.minecraft.util.Mth.floor(foe.getZ() + dir.z * reach);
            int y = level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            getNavigation().stop();
            teleportTo(x + .5, y, z + .5);
            ((ServerLevel) level()).sendParticles(net.minecraft.core.particles.ParticleTypes.SQUID_INK, getX(), getY() + 1.2, getZ(), 30, .4, .8, .4, .03);
        } else if (!getNavigation().isInProgress()) {
            getNavigation().moveTo(foe, 1.4);
        }
    }

    /** Where she and the one she keeps stood last tick, while a dome of hers stands. */
    private Vec3 domeSelf, domeWard;

    /**
     * While her dome stands, neither she nor the one she keeps is thrown out of it: a sudden great shove (more than a
     * run's step in one tick) is undone. Walking out of it is their own choice and is let be.
     */
    private void holdInDome() {
        Vec3 here = position();
        if (domeSelf != null && here.distanceToSqr(domeSelf) > THROWN * THROWN && !getNavigation().isInProgress()) {
            teleportTo(domeSelf.x, domeSelf.y, domeSelf.z);
            setDeltaMovement(Vec3.ZERO);
            here = domeSelf;
        }
        domeSelf = here;
        ServerPlayer kept = ward();
        if (kept == null || kept.level() != level()) {
            domeWard = null;
            return;
        }
        double keep = bidden == Legion.Behavior.CLOSED ? io.github.miguellopesdel.rangi.arms.DomeHands.SHUT : io.github.miguellopesdel.rangi.arms.DomeHands.RADIUS;
        Vec3 at = kept.position();
        boolean wasInside = domeWard != null && domeWard.distanceTo(here) < keep;
        if (wasInside && at.distanceToSqr(domeWard) > THROWN * THROWN && at.distanceTo(here) >= keep - .5) {
            // thrown out: set back where they stood, inside
            kept.teleportTo(domeWard.x, domeWard.y, domeWard.z);
            kept.setDeltaMovement(Vec3.ZERO);
            kept.hurtMarked = true;
            at = domeWard;
        }
        domeWard = at;
    }

    /** More than this in one tick (blocks) is a throw, not a step. */
    private static final double THROWN = 1.2;

    // ------------------------------------------------------------------ flight

    /** Where she flies to (null: she is not flying), whether she stays aloft there, and until when she may take. */
    private Vec3 flyTo;
    private boolean hover;
    private int flyUntil;
    /** How fast she flies (blocks a tick), how high above the ground she goes on her way, and the longest a flight takes. */
    private static final double FLY_SPEED = .9, CRUISE = 10;
    private static final int FLIGHT = 900;

    /**
     * Server: borne on her own hands she flies there (staying aloft when {@code stay}), taking {@code carried} along
     * in another hand when they are near enough to take. Whether she took them.
     */
    public boolean fly(Vec3 to, boolean stay, ServerPlayer carried) {
        flyTo = to;
        hover = stay;
        flyUntil = tickCount + FLIGHT;
        getNavigation().stop();
        setNoGravity(true);
        noPhysics = true;
        boolean took = false;
        if (carried != null && carried.level() == level() && !carried.isPassenger() && carried.distanceTo(this) < 8) {
            took = carried.startRiding(this, true);
        }
        return took || carried != null && carried.getVehicle() == this;
    }

    /** Server: she comes down where she is (on the ground under her) and sets down whoever she carries. */
    public void land() {
        int x = net.minecraft.util.Mth.floor(getX()), z = net.minecraft.util.Mth.floor(getZ());
        flyTo = new Vec3(getX(), level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), getZ());
        hover = false;
        flyUntil = tickCount + FLIGHT;
    }

    /** Server: whether she is in flight (or aloft). */
    public boolean flying() {
        return flyTo != null;
    }

    private void flight() {
        getNavigation().stop();
        Vec3 here = position();
        double ground = groundAt(here.x, here.z), there = groundAt(flyTo.x, flyTo.z);
        double flat = Math.hypot(flyTo.x - here.x, flyTo.z - here.z);
        // up over the ground on the way, then straight down at the end
        Vec3 aim = flat > 2 ? new Vec3(flyTo.x, Math.max(Math.max(ground, there) + CRUISE, flyTo.y), flyTo.z) : flyTo;
        Vec3 way = aim.subtract(here);
        if (flat > 2 && here.y < Math.max(ground, there) + CRUISE - 1) way = new Vec3(way.x * .3, Math.max(way.y, 1), way.z * .3);
        double gap = way.length();
        if (gap < .2 && flat <= 2 || tickCount > flyUntil) {
            if (tickCount > flyUntil) setPos(flyTo.x, flyTo.y, flyTo.z);
            setDeltaMovement(Vec3.ZERO);
            if (hover && tickCount <= flyUntil) {
                // aloft where she meant to be: she stays there, still
                flyUntil = Integer.MAX_VALUE;
                return;
            }
            flyTo = null;
            setNoGravity(false);
            noPhysics = false;
            boolean carried = !getPassengers().isEmpty();
            ejectPassengers();
            io.github.miguellopesdel.rangi.mistress.wild.AmayaWild.armsDone(this,
                    "You flew down and landed" + (carried ? ", and set the player down beside you." : "."));
            return;
        }
        Vec3 step = gap <= FLY_SPEED ? way : way.scale(FLY_SPEED / gap);
        setPos(here.x + step.x, here.y + step.y, here.z + step.z);
        setDeltaMovement(step);
        hasImpulse = true;
        if (step.horizontalDistanceSqr() > 1.0E-4) {
            float yaw = (float) (Math.toDegrees(Math.atan2(step.z, step.x)) - 90);
            setYRot(yaw);
            setYBodyRot(yaw);
            setYHeadRot(yaw);
        }
    }

    private double groundAt(double x, double z) {
        return level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                net.minecraft.util.Mth.floor(x), net.minecraft.util.Mth.floor(z));
    }

    /** Whoever she carries hangs in a hand of hers at her right side, a little ahead and below her shoulder. */
    @Override
    protected void positionRider(net.minecraft.world.entity.Entity passenger, net.minecraft.world.entity.Entity.MoveFunction move) {
        if (!hasPassenger(passenger)) return;
        double yaw = Math.toRadians(yBodyRot), x = -1.15, z = .35;
        move.accept(passenger, getX() + x * Math.cos(yaw) - z * Math.sin(yaw), getY() + .15, getZ() + x * Math.sin(yaw) + z * Math.cos(yaw));
    }

    /** How long her arms must hold a thing beyond dying to tear it apart (ticks), and how long they have held this one. */
    private static final int REND = 60;
    private int rending;
    private UUID rendingWhat;

    /**
     * A thing that acts on with no life left (a titan's spirit, gathering souls to rise again): no blow harms it, but
     * her arms can hold it and tear it apart, and it is gone. She goes to it, and after a moment's hold it is ended.
     */
    private void rend(LivingEntity thing) {
        chase(thing);
        if (!thing.getUUID().equals(rendingWhat)) {
            rendingWhat = thing.getUUID();
            rending = 0;
        }
        if (Legion.risen(wielder)) Legion.dismiss(wielder);
        if (io.github.miguellopesdel.rangi.arms.Ranges.gap(thing, position()) > STRIKE_NEAR) return;
        ServerLevel server = (ServerLevel) level();
        Vec3 at = thing.getBoundingBox().getCenter();
        server.sendParticles(net.minecraft.core.particles.ParticleTypes.SQUID_INK, at.x, at.y, at.z, 12, thing.getBbWidth() / 3, thing.getBbHeight() / 3, thing.getBbWidth() / 3, .05);
        getLookControl().setLookAt(at.x, at.y, at.z, 40, 40);
        if (++rending < REND) return;
        server.sendParticles(net.minecraft.core.particles.ParticleTypes.SOUL, at.x, at.y, at.z, 80, thing.getBbWidth() / 2, thing.getBbHeight() / 2, thing.getBbWidth() / 2, .1);
        server.playSound(null, thing.blockPosition(), net.minecraft.sounds.SoundEvents.WARDEN_SONIC_BOOM, net.minecraft.sounds.SoundSource.HOSTILE, 2.5F, .6F);
        String name = thing.getDisplayName().getString();
        thing.remove(Entity.RemovalReason.KILLED);
        rendingWhat = null;
        biddenFoe = null;
        io.github.miguellopesdel.rangi.mistress.wild.AmayaWild.armsDone(this, "Your arms tore " + name + " (a spirit beyond dying) apart; it is gone and will not rise again.");
    }

    /** The nearest hostile creature about the one she keeps (or about her), for a sweep. */
    private LivingEntity nextFoe() {
        LivingEntity about = ward() != null ? ward() : this;
        LivingEntity best = null;
        for (LivingEntity m : level().getEntitiesOfClass(LivingEntity.class, about.getBoundingBox().inflate(24),
                m -> io.github.miguellopesdel.rangi.mistress.mind.Foes.present(m) && m != this && !wielder.spares(m)
                        && (!m.isAlive() || io.github.miguellopesdel.rangi.mistress.mind.Foes.hostile(m)
                        || m instanceof net.minecraft.world.entity.Mob mob && mob.getTarget() == about
                        || m instanceof Player p && !Mistress.person(p) && !p.isSpectator()))) {
            if (best == null || about.distanceToSqr(m) < about.distanceToSqr(best)) best = m;
        }
        return best;
    }

    private static String name(Legion.Behavior b) {
        return b.name().toLowerCase(java.util.Locale.ROOT);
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
            if (!(attacker instanceof Player striker0) || !Mistress.person(striker0)) assaulted(attacker);
            wronged(attacker, amount);
            // out in her vale, a player's blow also counts against them there
            // (only a person's own blow: their fist or their shot; not a blast or a power that merely names them, nor a
            // body in a player's shape)
            if (attacker instanceof Player striker && Mistress.person(striker) && !source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)
                    && (source.getDirectEntity() == striker || source.getDirectEntity() instanceof net.minecraft.world.entity.projectile.Projectile))
                io.github.miguellopesdel.rangi.mistress.wild.AmayaWild.struck(this, striker);
            io.github.miguellopesdel.rangi.mistress.wild.AmayaWild.assailed(this, attacker);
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

    // ------------------------------------------------------------------ kept (see keep.Keep)

    /**
     * Whether she is kept (from the moment she enters the world: before that, as she is made, nothing is
     * guarded), and whether she has been let go the right way (only then may she leave the world). On both
     * sides: a client's copy of her is kept from other mods too (the server would never send her again).
     */
    private boolean watched, leaving;

    @Override
    public boolean mayLeave() {
        return leaving || !watched;
    }

    /** She may leave the world now: her way out was granted (see Mistress.mayLeave). */
    public void letGo() {
        leaving = true;
    }

    /**
     * Kept from the moment she joins a world, before anything else hears of it: other mods turn away whatever they
     * once marked dead, and they mark by entity number, which a client's copy shares with the server's.
     */
    public void joining() {
        watched = true;
        io.github.miguellopesdel.rangi.keep.Keep.watch(this);
    }

    @Override
    public void onAddedToWorld() {
        super.onAddedToWorld();
        joining();
    }

    @Override
    public void onRemovedFromWorld() {
        if (!io.github.miguellopesdel.rangi.keep.Keep.foreign(this, ArmsMistress.class)) super.onRemovedFromWorld();
    }

    @Override
    public void setLevelCallback(net.minecraft.world.level.entity.EntityInLevelCallback callback) {
        if (!io.github.miguellopesdel.rangi.keep.Keep.foreign(this, ArmsMistress.class)) super.setLevelCallback(callback);
    }

    @Override
    public void setInvisible(boolean invisible) {
        if (!io.github.miguellopesdel.rangi.keep.Keep.foreign(this, ArmsMistress.class)) super.setInvisible(invisible);
    }

    /** She never dies: a death told about her (by whatever) plays nothing. */
    @Override
    public void handleEntityEvent(byte id) {
        if (id != net.minecraft.world.entity.EntityEvent.DEATH) super.handleEntityEvent(id);
    }

    @Override
    public void canUpdate(boolean value) {
        if (!io.github.miguellopesdel.rangi.keep.Keep.foreign(this, ArmsMistress.class)) super.canUpdate(value);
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

    /** No blast moves her (nor hurts her): she stays where she stands. */
    @Override
    public boolean ignoreExplosion() {
        return true;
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
        if (!level().isClientSide) {
            // what she was told to show for a moment wears off (her owner's goals clear their own; out in her vale nothing else does)
            if (entityData.get(FACE) != FACE_NONE && tickCount >= faceUntil) entityData.set(FACE, (byte) FACE_NONE);
            if (owner == null && entityData.get(POINTING) && tickCount >= pointUntil) entityData.set(POINTING, false);
        }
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
            double moved = Math.sqrt((getX() - xo) * (getX() - xo) + (getY() - yo) * (getY() - yo) + (getZ() - zo) * (getZ() - zo));
            carryO = carry;
            // (and aloft: flying, she sits on a hand of hers)
            boolean borne = moved > .2 || isNoGravity() || holding(Showing.CARRIED);
            carry = net.minecraft.util.Mth.approach(carry, borne ? 1 : 0, borne ? .1F : .04F);
            // asleep while her owner sleeps near her; eyes narrowed in a strong light; sheltered from the rain
            net.minecraft.world.entity.Entity sleeper = level().getEntity(ownerId());
            boolean dozing = sleeper instanceof LivingEntity l && l.isSleeping() && distanceToSqr(sleeper) < io.github.miguellopesdel.rangi.arms.Ranges.DOZE * io.github.miguellopesdel.rangi.arms.Ranges.DOZE;
            sleepO = sleep;
            sleep = net.minecraft.util.Mth.approach(sleep, dozing || holding(Showing.SLEEP) ? 1 : 0, .025F);
            net.minecraft.core.BlockPos eyes = net.minecraft.core.BlockPos.containing(getX(), getEyeY(), getZ());
            squintO = squint;
            squint = net.minecraft.util.Mth.approach(squint, level().getBrightness(net.minecraft.world.level.LightLayer.BLOCK, eyes) >= 13 || holding(Showing.SQUINT) ? 1 : 0, .05F);
            shelterO = shelter;
            shelter = net.minecraft.util.Mth.approach(shelter, level().isRainingAt(eyes.above(2)) || holding(Showing.UMBRELLA) ? 1 : 0, .04F);
            // she bows when she comes, and when her owner comes back to her after a while away
            net.minecraft.world.entity.Entity master = level().getEntity(ownerId());
            boolean near = master != null && distanceToSqr(master) < io.github.miguellopesdel.rangi.arms.Ranges.BOW_NEAR * io.github.miguellopesdel.rangi.arms.Ranges.BOW_NEAR;
            if (tickCount == 5 || near && ownerAway > 200) bowAt = tickCount;
            ownerAway = near ? 0 : ownerAway + 1;
            idle = walkAnimation.speed() < .05F && tickCount - scornAt > 80 ? idle + 1 : 0;
            leanO = leanNow;
            leanNow = net.minecraft.util.Mth.approach(leanNow, entityData.get(LEANING) || holding(Showing.LEAN) ? 1 : 0, .05F);
            // (sat long, she stacks pebbles beside her; five high, they topple and she begins again)
            seated = sit > .9F ? seated + 1 : 0;
            if (seated > 5 * 80 + 120) seated = 0;
            pointO = point;
            point = net.minecraft.util.Mth.approach(point, entityData.get(POINTING) ? 1 : 0, entityData.get(POINTING) ? .15F : .06F);
        } else {
            if (flyTo != null) flight();
            LivingEntity master = owner();
            entityData.set(OWNER, master == null ? -1 : master.getId());
            // (with no owner about, nothing calls for her arms: but one she set out to kill in her vale)
            LivingEntity prey = master == null && wildPrey != null
                    && ((ServerLevel) level()).getEntity(wildPrey) instanceof LivingEntity p && p.isAlive() ? p : null;
            if (prey != null) {
                // all her arms on them, as on one who wronged her owner (see avenge)
                if (Legion.focusOf(wielder) != prey.getId()) Legion.focus(wielder, prey, MistressWielder.ARMS);
                Legion.muster(wielder, MistressWielder.ARMS);
            } else if (master == null && obeyBidding()) {
                // (bidden by her, in her vale: see bid)
            } else if (master == null && Legion.risen(wielder)) Legion.dismiss(wielder);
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
        AABB around = getBoundingBox().inflate(io.github.miguellopesdel.rangi.arms.Ranges.MISTRESS_REACH, io.github.miguellopesdel.rangi.arms.Ranges.MISTRESS_REACH / 2, io.github.miguellopesdel.rangi.arms.Ranges.MISTRESS_REACH);
        if (mode == MistressMode.AGGRESSIVE) {
            List<LivingEntity> all = level().getEntitiesOfClass(LivingEntity.class, around, e -> prey(e, master) && !leftToOwner(e));
            all.sort(Comparator.comparingDouble(this::distanceToSqr));
            return all;
        }
        // Defensive: whoever struck her owner or her lately, whoever her owner is fighting, whatever has set itself on
        // them, and whatever keeps trying to harm her.
        List<LivingEntity> threats = new ArrayList<>();
        LivingEntity struck = master.getLastHurtByMob();
        if (struck != null && master.tickCount - master.getLastHurtByMobTimestamp() < 200) threats.add(struck);
        LivingEntity fought = master.getLastHurtMob();
        if (fought != null && master.tickCount - master.getLastHurtMobTimestamp() < 200) threats.add(fought);
        if (provoker != null && tickCount - provokedAt < 200) threats.add(provoker);
        // (and every creature that wronged her owner lately and is about still)
        long now = now();
        grudges().forEach((id, g) -> {
            if (!g.player && g.active(now) && ((ServerLevel) level()).getEntity(id) instanceof LivingEntity e) threats.add(e);
        });
        threats.addAll(level().getEntitiesOfClass(Mob.class, around, e -> e.getTarget() == master || e.getTarget() == this));
        // (and whatever she finds hard to bring down, about her wherever she is: she goes after it)
        threats.addAll(level().getEntitiesOfClass(LivingEntity.class, around, e -> e != this && wielder.relentless(e)));
        // (and whatever keeps trying to harm her, set on her as a target or not)
        for (UUID id : assaults.keySet())
            if (((ServerLevel) level()).getEntity(id) instanceof LivingEntity e && assailant(e)) threats.add(e);
        threats.removeIf(e -> !prey(e, master) || io.github.miguellopesdel.rangi.arms.Ranges.gap(e, position()) > io.github.miguellopesdel.rangi.arms.Ranges.MISTRESS_KEEP * pursuit(e) || leftToOwner(e));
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
                    || distanceToSqr(master) > io.github.miguellopesdel.rangi.arms.Ranges.SNOW_NEAR * io.github.miguellopesdel.rangi.arms.Ranges.SNOW_NEAR) return false;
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
                if (d < io.github.miguellopesdel.rangi.arms.Ranges.SNOW_ARRIVE * io.github.miguellopesdel.rangi.arms.Ranges.SNOW_ARRIVE) {
                    getNavigation().stop();
                    snow(random.nextBoolean() ? SNOW_GATHER : SNOW_STOOP);
                } else if (t > SNOW_WALK || distanceToSqr(master) > io.github.miguellopesdel.rangi.arms.Ranges.SNOW_STRAY * io.github.miguellopesdel.rangi.arms.Ranges.SNOW_STRAY) {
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
                if (distanceToSqr(master) > io.github.miguellopesdel.rangi.arms.Ranges.SNOW_HOLD * io.github.miguellopesdel.rangi.arms.Ranges.SNOW_HOLD) {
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
            if (p.distToCenterSqr(master.position()) > io.github.miguellopesdel.rangi.arms.Ranges.SNOW_SPOT * io.github.miguellopesdel.rangi.arms.Ranges.SNOW_SPOT) continue;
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
            if (p.distToCenterSqr(position()) < io.github.miguellopesdel.rangi.arms.Ranges.SNOW_BESIDE * io.github.miguellopesdel.rangi.arms.Ranges.SNOW_BESIDE || getNavigation().createPath(p.above(), 1) != null) return p;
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
        for (Mob m : level().getEntitiesOfClass(Mob.class, getBoundingBox().inflate(io.github.miguellopesdel.rangi.arms.Ranges.MISTRESS_SPOT), m -> m instanceof net.minecraft.world.entity.monster.Enemy && m.isAlive() && hasLineOfSight(m))) {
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
                if (d > io.github.miguellopesdel.rangi.arms.Ranges.SNOW_HEAP * io.github.miguellopesdel.rangi.arms.Ranges.SNOW_HEAP + random.nextDouble() * io.github.miguellopesdel.rangi.arms.Ranges.SNOW_HEAP_RAGGED) continue;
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
        if (CHORE.equals(key)) choreSeen = tickCount;
        if (REACTION.equals(key) && level().isClientSide) {
            switch (entityData.get(REACTION) & 3) {
                case REACT_BOW -> bowAt = tickCount;
                case REACT_SCORN -> scorned(ownerId());
                case REACT_COVER -> coverAt = tickCount;
                default -> { }
            }
        }
    }

    // ------------------------------------------------------------------ her grudges

    /** What she holds against whom (kept by {@link Mistress}, so it outlives this body). */
    private java.util.Map<UUID, Grudge> grudges() {
        return Mistress.get(getServer()).grudges;
    }

    /** She tells her owner what she thinks of a creature that will not stay hurt: a test first (last: the end). */
    public void taunt(boolean last) {
        ServerPlayer master = owner();
        if (master == null) return;
        master.sendSystemMessage(net.minecraft.network.chat.Component.translatable("rangi.mistress.say", getDisplayName(),
                net.minecraft.network.chat.Component.translatable(last ? "rangi.mistress.taunt.end" : "rangi.mistress.taunt.test")));
    }

    /** How many tries at her, on as many ticks, make a creature her foe, and how long one lasts after the last (ticks). */
    static final int ASSAULTS = 3;
    static final long ASSAULT_SPAN = 600;

    /** Creatures that tried to harm her: how many ticks they tried on, and the last (gone a span after it). */
    private final java.util.Map<UUID, long[]> assaults = new java.util.HashMap<>();

    /**
     * A creature tried to harm her (a player's try is a grudge instead: see wronged). Several blows count once in
     * a tick; one that tries again and again is fought, though it never set itself on her owner or her as a target.
     */
    private void assaulted(LivingEntity attacker) {
        long now = now();
        assaults.values().removeIf(k -> now - k[1] > ASSAULT_SPAN);
        long[] k = assaults.computeIfAbsent(attacker.getUUID(), id -> new long[]{0, Long.MIN_VALUE});
        if (k[1] == now) return;
        k[0]++;
        k[1] = now;
    }

    /** Whether this creature has tried to harm her again and again lately. */
    public boolean assailant(LivingEntity e) {
        long[] k = assaults.get(e.getUUID());
        return k != null && k[0] >= ASSAULTS && now() - k[1] <= ASSAULT_SPAN;
    }

    private long now() {
        return level().getGameTime();
    }

    /** Server: someone struck her owner (or her) so hard. */
    public void wronged(LivingEntity attacker, float amount) {
        if (attacker == this || attacker instanceof ArmsMistress || attacker.getUUID().equals(owner)) return;
        long now = now();
        Grudge g = grudges().computeIfAbsent(attacker.getUUID(), k -> new Grudge());
        if (g.blows == 0) {
            g.first = now;
            g.player = attacker instanceof Player;
            Long began = ownerStruck.get(attacker.getUUID());
            g.provoked = began != null && now - began < BEGAN;
        }
        g.last = now;
        g.blows++;
        g.dealt += amount;
        LivingEntity master = owner();
        if (master != null && master.getHealth() - amount <= master.getMaxHealth() * .4F) g.whileLow = true;
        Mistress.get(getServer()).setDirty();
    }

    /** Server: her owner struck this player (so a blow back from them is not the start of anything). */
    public void ownerStruck(LivingEntity victim) {
        if (victim instanceof Player) ownerStruck.put(victim.getUUID(), now());
    }

    /** Whether she acts on this one's wrongs still. */
    public boolean holdsGrudge(Entity e) {
        Grudge g = grudges().get(e.getUUID());
        return g != null && g.active(now());
    }

    /** How much harder her arms strike than a player's. */
    private static final float STRENGTH = 3;

    /**
     * As much of a blow as she lets land: three times what a player's arms would; but a player she is teaching a
     * lesson is hit lightly and never brought low.
     */
    public float temper(LivingEntity victim, float damage) {
        if (!(victim instanceof Player) || mode() == MistressMode.AGGRESSIVE || victim.getUUID().equals(wildPrey)) return damage * STRENGTH;
        Grudge g = grudges().get(victim.getUUID());
        if (g != null && g.enemy(true)) return damage * STRENGTH;
        return Math.min(Math.min(damage, 2), Math.max(0, victim.getHealth() + victim.getAbsorptionAmount() - SPARED_LIFE));
    }

    /**
     * Whether a foe is her owner's own fight, left to them: one they are striking at close quarters, not much for
     * them, while they are winning (above half their life). Once they are not, it is hers too.
     */
    public boolean leftToOwner(LivingEntity foe) {
        LivingEntity master = owner();
        if (master == null || master.getLastHurtMob() != foe || master.tickCount - master.getLastHurtMobTimestamp() > 100) return false;
        // (never one hard to bring down: that one is hers too, however the fight goes)
        if (wielder.relentless(foe)) return false;
        if (io.github.miguellopesdel.rangi.arms.Ranges.gap(foe, master.position()) > io.github.miguellopesdel.rangi.arms.Ranges.OWNER_FIGHT || foe instanceof net.minecraft.world.entity.monster.Creeper) return false;
        return master.getHealth() > master.getMaxHealth() * .5F && foe.getMaxHealth() <= master.getMaxHealth() * 5;
    }

    /**
     * Whom she goes after for a grudge now (not in her passive mode): the nearest player who wronged her owner and is about,
     * with all her arms on them; a lesson lasts a few seconds and settles the grudge. Whether one has her now.
     */
    private boolean avenge(LivingEntity master) {
        long now = now();
        java.util.Map<UUID, Grudge> grudges = grudges();
        if (grudges.values().removeIf(g -> !g.kept(now))) Mistress.get(getServer()).setDirty();
        ownerStruck.values().removeIf(at -> now - at >= BEGAN);
        if (mode() == MistressMode.PASSIVE || grudges.isEmpty()) return false;
        if (scolding != null) {
            if (tickCount < scoldUntil && ((ServerLevel) level()).getEntity(scolding) instanceof LivingEntity p && p.isAlive()) return true;
            grudges.remove(scolding);
            Mistress.get(getServer()).setDirty();
            scolding = null;
            Legion.dismiss(wielder);
            return false;
        }
        LivingEntity nearest = null;
        for (java.util.Map.Entry<UUID, Grudge> held : grudges.entrySet()) {
            // (only players are gone after one at a time: creatures that wronged her owner are fought by her legion
            // as a whole, with as many arms as all of them together call for: see targets)
            if (!held.getValue().active(now) || !(((ServerLevel) level()).getEntity(held.getKey()) instanceof Player e) || !e.isAlive()
                    || io.github.miguellopesdel.rangi.arms.Ranges.gap(e, master.position()) > io.github.miguellopesdel.rangi.arms.Ranges.GRUDGE_HUNT || e.isCreative() || e.isSpectator()
                    || master.isAlliedTo(e) || leftToOwner(e)) continue;
            if (nearest == null || e.distanceToSqr(this) < nearest.distanceToSqr(this)) nearest = e;
        }
        if (nearest == null) return false;
        int count = Muster.arms(Muster.need(io.github.miguellopesdel.rangi.arms.ArmToll.most(nearest)), MistressWielder.ARMS);
        if (Legion.focusOf(wielder) != nearest.getId()) Legion.focus(wielder, nearest, count);
        Legion.muster(wielder, count);
        if (!grudges.get(nearest.getUUID()).enemy(nearest instanceof Player)) {
            scolding = nearest.getUUID();
            scoldUntil = tickCount + SCOLD;
        }
        return true;
    }

    /**
     * An enemy of old come back (one she only remembers now): she keeps her eyes on them, and between them and her
     * owner when they come near. Whether one has her eyes.
     */
    private boolean watch(LivingEntity master) {
        long now = now();
        Player seen = null;
        for (java.util.Map.Entry<UUID, Grudge> held : grudges().entrySet()) {
            Grudge g = held.getValue();
            if (!g.player || g.active(now) || !g.kept(now)) continue;
            Player p = level().getPlayerByUUID(held.getKey());
            if (p != null && p.isAlive() && !p.isSpectator() && io.github.miguellopesdel.rangi.arms.Ranges.gap(p, master.position()) < io.github.miguellopesdel.rangi.arms.Ranges.GRUDGE_WATCH
                    && (seen == null || p.distanceToSqr(master) < seen.distanceToSqr(master))) seen = p;
        }
        if (seen == null) return false;
        getLookControl().setLookAt(seen, 30, 30);
        if (io.github.miguellopesdel.rangi.arms.Ranges.gap(seen, master.position()) < io.github.miguellopesdel.rangi.arms.Ranges.GRUDGE_BETWEEN) {
            Vec3 between = master.position().lerp(seen.position(), .35);
            getNavigation().moveTo(between.x, between.y, between.z, 1.3);
        }
        return true;
    }

    // ------------------------------------------------------------------ looking after her owner

    /**
     * She points it out to her owner: turns to it and raises her arm at it, for a moment. The same thing (a creature,
     * or a place) is not pointed out again for a while. Whether she does now.
     */
    private boolean pointAt(Object what, Vec3 at) {
        Integer last = pointedOut.get(what);
        if (last != null && tickCount - last < AGAIN) return false;
        pointedOut.put(what, tickCount);
        entityData.set(POINT_AT, net.minecraft.core.BlockPos.containing(at));
        entityData.set(POINTING, true);
        pointUntil = tickCount + POINT;
        return true;
    }

    /** Server: she shows this face (a FACE_ kind) for so many ticks. */
    public void face(int kind, int ticks) {
        entityData.set(FACE, (byte) kind);
        faceUntil = tickCount + ticks;
    }

    /** The face she chose to show (FACE_NONE: none). */
    public int face() {
        return entityData.get(FACE);
    }

    /** Server, ownerless: she sits down where she is, or stands up. */
    public void seat(boolean sat) {
        entityData.set(SITTING, sat);
        entityData.set(LEANING, false);
    }

    /** Server: she points at this place for so many ticks (turned to it by whoever drives her). */
    public void pointTo(Vec3 at, int ticks) {
        entityData.set(POINT_AT, net.minecraft.core.BlockPos.containing(at));
        entityData.set(POINTING, true);
        pointUntil = tickCount + ticks;
    }

    private Vec3 glanceAt;
    private int glanceUntil;

    /** Server: she turns her head to something for so many ticks (whoever drives her body honours it). */
    public void glance(Vec3 at, int ticks) {
        glanceAt = at;
        glanceUntil = tickCount + ticks;
    }

    /** Server: what she is turned to look at, or null. */
    public Vec3 glancing() {
        return glanceAt != null && tickCount < glanceUntil ? glanceAt : null;
    }

    /** Server: where she points, or null when she does not. */
    public Vec3 pointed() {
        return entityData.get(POINTING) ? Vec3.atCenterOf(entityData.get(POINT_AT)) : null;
    }

    /** Server: she answers what befalls her owner (a REACT_ kind); a bow not more than once every ten seconds. */
    public void react(int kind) {
        if (kind == REACT_BOW) {
            if (tickCount < bowAgain) return;
            bowAgain = tickCount + 200;
        }
        entityData.set(REACTION, kind | ++reactions << 2);
        // (she stands for it: answered sat, the moment would be lost in the sitting)
        standUntil = tickCount + 80;
    }

    /** A long fall of her owner's (more than ten blocks), once they land: she scorns it. */
    private void fall(ServerPlayer master) {
        if (!master.onGround()) {
            fallPeak = Math.max(fallPeak, master.fallDistance);
            return;
        }
        if (fallPeak > 10) react(REACT_SCORN);
        fallPeak = 0;
    }

    // ------------------------------------------------------------------ her quiet hours

    /**
     * Her owner staying put: she settles beside their bed, their fire or their chest (sat, facing it), or failing
     * those, against a wall near them (leaning, arms crossed). Whether she is settling or settled.
     */
    private boolean settle(ServerPlayer master) {
        if (ownerStill < SETTLE || Legion.risen(wielder)) {
            restSpot = null;
            restSought = false;
            entityData.set(LEANING, false);
            return false;
        }
        if (!restSought) {
            restSought = true;
            findRest(master);
        }
        if (restSpot == null) return false;
        Vec3 to = Vec3.atBottomCenterOf(restSpot);
        if (distanceToSqr(to) > io.github.miguellopesdel.rangi.arms.Ranges.SEAT * io.github.miguellopesdel.rangi.arms.Ranges.SEAT) {
            entityData.set(SITTING, false);
            entityData.set(LEANING, false);
            if (!getNavigation().moveTo(to.x, to.y, to.z, 1.0)) restSpot = null;
            return restSpot != null;
        }
        getNavigation().stop();
        setYRot(restYaw);
        setYBodyRot(restYaw);
        setYHeadRot(restYaw);
        entityData.set(SITTING, !restLeans);
        entityData.set(LEANING, restLeans);
        return true;
    }

    /** The place for her to settle about her owner, if there is one (see settle). */
    private void findRest(ServerPlayer master) {
        net.minecraft.core.BlockPos at = master.blockPosition(), thing = null;
        for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(at.offset(-6, -2, -6), at.offset(6, 2, 6))) {
            var block = level().getBlockState(p).getBlock();
            if (!(block instanceof net.minecraft.world.level.block.BedBlock || block instanceof net.minecraft.world.level.block.CampfireBlock
                    || block instanceof net.minecraft.world.level.block.ChestBlock || block instanceof net.minecraft.world.level.block.BarrelBlock
                    || block instanceof net.minecraft.world.level.block.EnderChestBlock)) continue;
            if (thing == null || p.distSqr(at) < thing.distSqr(at)) thing = p.immutable();
        }
        if (thing != null) {
            for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                net.minecraft.core.BlockPos spot = thing.relative(side);
                if (!free(spot) || spot.equals(at)) continue;
                restSpot = spot;
                restYaw = side.getOpposite().toYRot();
                restLeans = false;
                return;
            }
        }
        double best = Double.MAX_VALUE;
        for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(at.offset(-4, -1, -4), at.offset(4, 1, 4))) {
            if (p.distSqr(at) < 2 || p.distSqr(at) >= best || !free(p)) continue;
            for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                net.minecraft.core.BlockPos wall = p.relative(side);
                if (!level().getBlockState(wall).isFaceSturdy(level(), wall, side.getOpposite())
                        || !level().getBlockState(wall.above()).isFaceSturdy(level(), wall.above(), side.getOpposite())) continue;
                best = p.distSqr(at);
                restSpot = p.immutable();
                restYaw = side.getOpposite().toYRot();
                restLeans = true;
                break;
            }
        }
    }

    /** Room for her to stand there, safely. */
    private boolean free(net.minecraft.core.BlockPos feet) {
        return safe(feet) && level().noCollision(this, getBoundingBox().move(Vec3.atBottomCenterOf(feet).subtract(position())));
    }

    /**
     * Her owner fishing: a hand of hers rests in the water near their float, and now and then brings up a fish of
     * its own (what the water gives, as to a rod) and sends it to them.
     */
    private void fish(ServerPlayer master) {
        var hook = master.fishing;
        if (hook == null || !hook.isAlive() || hook.distanceToSqr(this) > io.github.miguellopesdel.rangi.arms.Ranges.FISH * io.github.miguellopesdel.rangi.arms.Ranges.FISH) {
            if (entityData.get(CHORE) == CHORE_FISH) entityData.set(CHORE, (byte) CHORE_NONE);
            nextFish = -1;
            return;
        }
        if (entityData.get(CHORE) != CHORE_FISH) {
            net.minecraft.core.BlockPos water = null, bob = hook.blockPosition();
            for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(bob.offset(-3, -1, -3), bob.offset(3, 0, 3))) {
                if (p.equals(bob) || !level().getFluidState(p).is(net.minecraft.tags.FluidTags.WATER) || !level().getBlockState(p.above()).isAir()) continue;
                if (water == null || p.distSqr(blockPosition()) < water.distSqr(blockPosition())) water = p.immutable();
            }
            if (water == null) return;
            entityData.set(CHORE_AT, water);
            entityData.set(CHORE, (byte) CHORE_FISH);
            nextFish = tickCount + 400 + random.nextInt(500);
            return;
        }
        if (tickCount < nextFish) return;
        nextFish = tickCount + 400 + random.nextInt(500);
        ServerLevel server = (ServerLevel) level();
        Vec3 at = Vec3.atCenterOf(entityData.get(CHORE_AT)).add(0, .6, 0);
        var params = new net.minecraft.world.level.storage.loot.LootParams.Builder(server)
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN, at)
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.TOOL, net.minecraft.world.item.ItemStack.EMPTY)
                .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.FISHING);
        for (net.minecraft.world.item.ItemStack stack : server.getServer().getLootData()
                .getLootTable(net.minecraft.world.level.storage.loot.BuiltInLootTables.FISHING_FISH).getRandomItems(params)) {
            var item = new net.minecraft.world.entity.item.ItemEntity(server, at.x, at.y, at.z, stack);
            item.setDeltaMovement(Vec3.ZERO);
            server.addFreshEntity(item);
            io.github.miguellopesdel.rangi.arms.ArmLoot.deliver(master, item);
        }
        server.sendParticles(ParticleTypes.SPLASH, at.x, at.y - .5, at.z, 12, .3, .1, .3, .1);
        server.playSound(null, at.x, at.y, at.z, SoundEvents.FISHING_BOBBER_SPLASH, SoundSource.NEUTRAL, .6F, 1.2F);
    }

    /** Now and then, idle, she picks a flower near and gives it to her owner (a hand reaches it, plucks it, and it flies to them). */
    private void flower(ServerPlayer master) {
        if (entityData.get(CHORE) == CHORE_FLOWER) {
            int t = tickCount - choreAt;
            net.minecraft.core.BlockPos p = entityData.get(CHORE_AT);
            if (t == PICK && level().getBlockState(p).is(net.minecraft.tags.BlockTags.SMALL_FLOWERS)) {
                net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(level().getBlockState(p).getBlock());
                level().removeBlock(p, false);
                var item = new net.minecraft.world.entity.item.ItemEntity(level(), p.getX() + .5, p.getY() + .5, p.getZ() + .5, stack);
                item.setDeltaMovement(Vec3.ZERO);
                level().addFreshEntity(item);
                io.github.miguellopesdel.rangi.arms.ArmLoot.deliver(master, item);
            }
            if (t >= FLOWER) entityData.set(CHORE, (byte) CHORE_NONE);
            return;
        }
        if (entityData.get(CHORE) != CHORE_NONE || --flowerAgain > 0) return;
        flowerAgain = 2400 + random.nextInt(3600);
        if (Legion.risen(wielder) || random.nextFloat() > .5F) return;
        net.minecraft.core.BlockPos at = blockPosition(), best = null;
        for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(at.offset(-7, -2, -7), at.offset(7, 2, 7))) {
            if (!level().getBlockState(p).is(net.minecraft.tags.BlockTags.SMALL_FLOWERS)) continue;
            if (best == null || p.distSqr(at) < best.distSqr(at)) best = p.immutable();
        }
        if (best == null) return;
        entityData.set(CHORE_AT, best);
        entityData.set(CHORE, (byte) CHORE_FLOWER);
        choreAt = tickCount;
    }

    /** While she points: facing it, still (unless her owner is getting away from her). Whether she is pointing. */
    private boolean pointing(LivingEntity master) {
        if (!entityData.get(POINTING)) return false;
        if (tickCount >= pointUntil) {
            entityData.set(POINTING, false);
            return false;
        }
        Vec3 at = Vec3.atCenterOf(entityData.get(POINT_AT));
        getLookControl().setLookAt(at.x, at.y, at.z, 40, 40);
        float yaw = (float) (Math.toDegrees(Math.atan2(at.z - getZ(), at.x - getX())) - 90);
        setYRot(yaw);
        setYBodyRot(yaw);
        if (distanceToSqr(master) < io.github.miguellopesdel.rangi.arms.Ranges.POINT_NEAR * io.github.miguellopesdel.rangi.arms.Ranges.POINT_NEAR) getNavigation().stop();
        return true;
    }

    /**
     * Dangers about her owner, pointed out: a creeper behind them or about to go off, lava close to them, a sheer drop
     * just ahead of them. Looked for every half second.
     */
    private void warn(ServerPlayer master) {
        pointedOut.values().removeIf(at -> tickCount - at >= AGAIN);
        if (tickCount < warnAgain || tickCount % 10 != 0 || master.level() != level()) return;
        Vec3 look = master.getLookAngle().multiply(1, 0, 1);
        for (net.minecraft.world.entity.monster.Creeper c : level().getEntitiesOfClass(net.minecraft.world.entity.monster.Creeper.class,
                master.getBoundingBox().inflate(io.github.miguellopesdel.rangi.arms.Ranges.CREEPER_WARN), net.minecraft.world.entity.LivingEntity::isAlive)) {
            Vec3 to = c.position().subtract(master.position()).multiply(1, 0, 1);
            boolean behind = look.lengthSqr() > 1e-6 && to.lengthSqr() > 1e-6 && to.normalize().dot(look.normalize()) < .2;
            if ((behind || c.getSwellDir() > 0) && pointAt(c.getUUID(), c.getEyePosition())) {
                warnAgain = tickCount + 60;
                return;
            }
        }
        net.minecraft.core.BlockPos feet = master.blockPosition();
        for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(feet.offset(-3, -2, -3), feet.offset(3, 1, 3))) {
            if (level().getFluidState(p).is(net.minecraft.tags.FluidTags.LAVA) && pointAt(p.immutable(), Vec3.atCenterOf(p))) {
                warnAgain = tickCount + 60;
                return;
            }
        }
        if (look.lengthSqr() < 1e-6 || !master.onGround()) return;
        Vec3 ahead = master.position().add(look.normalize().scale(2));
        net.minecraft.core.BlockPos edge = net.minecraft.core.BlockPos.containing(ahead.x, master.getY() - .5, ahead.z);
        int depth = 0;
        while (depth < 8 && level().getBlockState(edge.below(depth)).getCollisionShape(level(), edge.below(depth)).isEmpty()) depth++;
        if (depth >= 8 && pointAt(edge.immutable(), Vec3.atCenterOf(edge.below(2)))) warnAgain = tickCount + 60;
    }

    /** Now and then she feels a vein of ore near her owner and points toward it (she never digs it out). */
    private void sense(ServerPlayer master) {
        if (--senseAgain > 0 || master.level() != level()) return;
        senseAgain = 1200;
        if (random.nextFloat() > .35F) return;
        net.minecraft.core.BlockPos feet = master.blockPosition(), best = null;
        for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(feet.offset(-12, -10, -12), feet.offset(12, 6, 12))) {
            if (!level().getBlockState(p).is(net.minecraftforge.common.Tags.Blocks.ORES)) continue;
            if (best == null || p.distSqr(feet) < best.distSqr(feet)) best = p.immutable();
        }
        if (best != null) pointAt(best, Vec3.atCenterOf(best));
    }

    /** What lies on the ground about her owner (dropped, not thrown away by them) is gathered and taken to them. */
    private void gather(ServerPlayer master) {
        if (tickCount % 10 != 0 || master.level() != level()) return;
        int taken = 0;
        for (net.minecraft.world.entity.item.ItemEntity item : level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                master.getBoundingBox().inflate(io.github.miguellopesdel.rangi.arms.Ranges.PICKUP, io.github.miguellopesdel.rangi.arms.Ranges.PICKUP_HIGH, io.github.miguellopesdel.rangi.arms.Ranges.PICKUP), i -> i.isAlive() && i.getAge() > 30 && !io.github.miguellopesdel.rangi.arms.ArmLoot.carried(i)
                        && i.getOwner() != master && i.distanceToSqr(master) > io.github.miguellopesdel.rangi.arms.Ranges.PICKUP_LEAST * io.github.miguellopesdel.rangi.arms.Ranges.PICKUP_LEAST)) {
            io.github.miguellopesdel.rangi.arms.ArmLoot.deliver(master, item);
            if (++taken == 8) return;
        }
    }

    /**
     * Her owner low (under a third of their life) with something hostile close: their own arms close over them for
     * a moment (not again for half a minute).
     */
    private void shelter(ServerPlayer master) {
        if (tickCount < shelterAgain || master.getHealth() > master.getMaxHealth() / 3 || Legion.guarding(master)) return;
        if (level().getEntitiesOfClass(Mob.class, master.getBoundingBox().inflate(io.github.miguellopesdel.rangi.arms.Ranges.SHELTER),
                m -> m.isAlive() && (m instanceof net.minecraft.world.entity.monster.Enemy || m.getTarget() == master)).isEmpty()) return;
        Legion.guard(master, 100);
        shelterAgain = tickCount + 600;
    }

    /**
     * Her legion: out while something calls for it (in her aggressive mode it hunts everyone about but her owner;
     * in her defensive one it keeps her owner's back), sunk after a quiet while; never out in her passive mode.
     */
    private void arms(LivingEntity master) {
        MistressMode mode = mode();
        List<LivingEntity> foes = mode == MistressMode.PASSIVE || master.level() != level() ? List.of() : new ArrayList<>(targets(master));
        // (keeping her owner, whatever threatens them about them calls her arms too, not only what has struck already)
        if (mode == MistressMode.DEFENSIVE && master.level() == level()) foes.addAll(threats(master));
        boolean called = !foes.isEmpty();
        quiet = called ? 0 : quiet + 1;
        if (called) {
            int count = called(foes, master);
            Legion.wield(wielder, mode == MistressMode.AGGRESSIVE ? Legion.Behavior.HUNT_ALL : Legion.Behavior.REARGUARD, count);
            Legion.muster(wielder, count);
        } else if (Legion.risen(wielder) && (mode == MistressMode.PASSIVE || quiet > QUIET)) Legion.dismiss(wielder);
    }

    /** What threatens her owner (or her) about them, as far round as she keeps guard: what her arms go for, defending. */
    private List<LivingEntity> threats(LivingEntity master) {
        return level().getEntitiesOfClass(Mob.class, master.getBoundingBox().inflate(io.github.miguellopesdel.rangi.arms.Ranges.MISTRESS_GUARD * io.github.miguellopesdel.rangi.arms.Ranges.PURSUIT), m -> m.isAlive()
                && io.github.miguellopesdel.rangi.arms.Ranges.gap(m, master.position()) <= io.github.miguellopesdel.rangi.arms.Ranges.MISTRESS_GUARD * pursuit(m) && Legion.threat(wielder, m) && prey(m, master) && !wielder.spares(m))
                .stream().map(m -> (LivingEntity) m).toList();
    }

    /**
     * How many arms the fight calls for (see Muster): asked by what she would strike, and, keeping her owner's
     * back, by every hostile thing about them too.
     */
    private int called(List<LivingEntity> foes, LivingEntity master) {
        java.util.Set<LivingEntity> all = new java.util.HashSet<>(foes);
        double asked = 0;
        // (by the life it truly has, and the harder it is to bring down the more arms it calls for)
        for (LivingEntity e : all) asked += Muster.need(io.github.miguellopesdel.rangi.arms.ArmToll.most(e)) * (1 + io.github.miguellopesdel.rangi.arms.ArmToll.danger(e));
        return Muster.arms(asked, MistressWielder.ARMS);
    }

    /** How much further she keeps a foe: as far again as she finds it hard to bring down (see ArmToll.danger). */
    private double pursuit(LivingEntity e) {
        return wielder.relentless(e) ? io.github.miguellopesdel.rangi.arms.Ranges.PURSUIT : 1;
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
    /**
     * Going after a foe hard to bring down (see ArmToll.danger), away from her owner if need be, as near its body
     * as her arms reach; called back the moment anything threatens her owner where they are. Whether she is.
     */
    private boolean pursue(ServerPlayer master) {
        if (mode() == MistressMode.PASSIVE || master.level() != level()) return let(null);
        // (something threatening her owner where they are: she goes back to them)
        for (LivingEntity near : level().getEntitiesOfClass(LivingEntity.class, master.getBoundingBox().inflate(io.github.miguellopesdel.rangi.arms.Ranges.MISTRESS_GUARD),
                e -> e != quarry && e.isAlive() && io.github.miguellopesdel.rangi.arms.Ranges.gap(e, master.position()) <= io.github.miguellopesdel.rangi.arms.Ranges.MISTRESS_GUARD
                        && io.github.miguellopesdel.rangi.arms.Legion.threat(wielder, e) && prey(e, master) && !wielder.spares(e)))
            if (!wielder.relentless(near)) return let(null);
        if (quarry == null || !quarry.isAlive() || quarry.level() != level() || !wielder.relentless(quarry) || wielder.spares(quarry)
                || io.github.miguellopesdel.rangi.arms.Ranges.gap(quarry, master.position()) > io.github.miguellopesdel.rangi.arms.Ranges.PURSUIT_LEASH) {
            quarry = null;
            for (LivingEntity e : targets(master))
                if (wielder.relentless(e) && (quarry == null || io.github.miguellopesdel.rangi.arms.Ranges.gap(e, position()) < io.github.miguellopesdel.rangi.arms.Ranges.gap(quarry, position()))) quarry = e;
        }
        if (quarry == null) return false;
        if (io.github.miguellopesdel.rangi.arms.Ranges.gap(quarry, position()) > io.github.miguellopesdel.rangi.arms.Ranges.PURSUIT_NEAR) getNavigation().moveTo(quarry, 1.4);
        else getNavigation().stop();
        getLookControl().setLookAt(quarry, 30, 30);
        return true;
    }

    private boolean let(LivingEntity foe) {
        quarry = foe;
        return false;
    }

    /** How far from her owner she may be before she is brought beside them again: further while she goes after a foe. */
    public double leash() {
        return quarry != null && quarry.isAlive() ? io.github.miguellopesdel.rangi.arms.Ranges.PURSUIT_LEASH : io.github.miguellopesdel.rangi.arms.Ranges.LEASH;
    }

    private void follow(LivingEntity master) {
        double d = distanceToSqr(master), k = closeness(master), gap = Math.sqrt(d);
        stuck = gap > io.github.miguellopesdel.rangi.arms.Ranges.FOLLOW_CLOSE * k && gap > lastGap - .05 ? stuck + 1 : 0;
        lastGap = gap;
        if ((gap > io.github.miguellopesdel.rangi.arms.Ranges.FOLLOW_BLINK * k || stuck > 40) && stepTo(master)) return;
        if (gap > io.github.miguellopesdel.rangi.arms.Ranges.FOLLOW_CLOSE * k) getNavigation().moveTo(master, gap > io.github.miguellopesdel.rangi.arms.Ranges.FOLLOW_RUN * k ? 1.6 : 1.1);
        else if (gap < Math.max(io.github.miguellopesdel.rangi.arms.Ranges.FOLLOW_STOP_LEAST, io.github.miguellopesdel.rangi.arms.Ranges.FOLLOW_STOP * k)) {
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
            ServerPlayer master = owner();
            if (master == null) {
                entityData.set(SITTING, false);
                entityData.set(LEANING, false);
                return;
            }
            boolean still = ownerLast != null && master.position().distanceToSqr(ownerLast) < io.github.miguellopesdel.rangi.arms.Ranges.STILL * io.github.miguellopesdel.rangi.arms.Ranges.STILL;
            ownerLast = master.position();
            ownerStill = still ? ownerStill + 1 : 0;
            gather(master);
            shelter(master);
            warn(master);
            sense(master);
            fall(master);
            fish(master);
            flower(master);
            if (!avenge(master)) arms(master);
            if (pursue(master)) {
                entityData.set(SITTING, false);
                entityData.set(LEANING, false);
                return;
            }
            if (snowPlay(master)) {
                entityData.set(SITTING, false);
                entityData.set(LEANING, false);
                return;
            }
            if (pointing(master)) return;
            boolean standing = tickCount < standUntil;
            if (standing) {
                entityData.set(SITTING, false);
                entityData.set(LEANING, false);
            } else if (settle(master)) return;
            boolean rest = !standing && mode() == MistressMode.PASSIVE && ownerStill > SETTLE && distanceToSqr(master) < io.github.miguellopesdel.rangi.arms.Ranges.REST * io.github.miguellopesdel.rangi.arms.Ranges.REST;
            entityData.set(SITTING, rest);
            if (rest) {
                getNavigation().stop();
                getLookControl().setLookAt(master, 10, 10);
                return;
            }
            follow(master);
            watch(master);
        }
    }
}
