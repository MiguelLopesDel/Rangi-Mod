package io.github.miguellopesdel.rangi.metreas;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.arms.Ranges;
import io.github.miguellopesdel.rangi.registry.ModDamageTypes;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

import static io.github.miguellopesdel.rangi.metreas.MetreasNumbers.*;

/**
 * Metreas, a guardian who fights with the sword Tenente. A duel in the manner of the hard
 * sword-fighting games: every move is told before it comes (a windup), hurts only while the blade moves, and leaves
 * her open after (a recovery); combos hold their last cut back to catch an early dodge; a perilous blow, told
 * apart, cannot be blocked. Blows on her fill her posture (a shield raised just in time against her blade fills it
 * most); full, she breaks and staggers, her armour open to one critical blow.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class Metreas extends PathfinderMob {
    /** What she is doing. */
    public enum Move { NONE, COMBO, THRUST, BACKSTEP, PERILOUS, FLANK, VAULT }

    /** Which part of it. */
    public enum Part { NONE, WINDUP, ACTIVE, RECOVER, STAGGER }

    private static final EntityDataAccessor<Byte> MOVE = SynchedEntityData.defineId(Metreas.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> PART = SynchedEntityData.defineId(Metreas.class, EntityDataSerializers.BYTE);
    /** When the part began (game time) and how long it lasts, for the pose to follow it. */
    private static final EntityDataAccessor<Integer> PART_START = SynchedEntityData.defineId(Metreas.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PART_LENGTH = SynchedEntityData.defineId(Metreas.class, EntityDataSerializers.INT);
    /** Which cut of the combo, for the pose to alternate sides. */
    private static final EntityDataAccessor<Integer> CUT = SynchedEntityData.defineId(Metreas.class, EntityDataSerializers.INT);

    private final ServerBossEvent lifeBar = new ServerBossEvent(Component.translatable("entity.rangi.metreas"),
            BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS);
    private final ServerBossEvent postureBar = new ServerBossEvent(Component.translatable("rangi.metreas.posture"),
            BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.NOTCHED_10);

    private long partEnds, restUntil, perilousAt, postureAt;
    private int cutsLeft;
    private float posture;
    private boolean secondPhase;
    /** The way she faced when the blade began to move (degrees), and what it has already struck this swing. */
    private float swingYaw, swingPitch;
    private Monster focus;
    private int assailants;
    private long counterstepAt, holdFootworkUntil;
    private long evadeAt, waveAt, nextPathAt;
    private boolean wave, risingThrust;
    private Vec3 waveFront, waveAim;
    private record Echo(long due, Move move, Vec3 from, Vec3 end, Set<Integer> hits, float damage, boolean first) {}
    private final java.util.ArrayDeque<Echo> echoes = new java.util.ArrayDeque<>();
    private Set<Integer> echoHits;
    private int swingCount;
    private boolean echoFirst;
    private Move lastOpening;
    private Vec3 pathSample;
    private long sampledAt;
    private boolean unreachable;
    private double takeoffY;
    private int repeats, crowd, honors;
    private Player duelist;
    private Player npcRival;
    private long riposteAt, braceUntil;
    private record Resistance(float force, long lastContact) {}
    private final java.util.Map<java.util.UUID, Resistance> resistance = new java.util.HashMap<>();
    private final java.util.Map<java.util.UUID, Long> lastBlows = new java.util.HashMap<>();
    private final Set<Integer> struck = new HashSet<>();

    /** The marks of the Oath each one bears, and since when each one has fled her (once marked for it: never again). */
    private final java.util.Map<java.util.UUID, Integer> oath = new java.util.HashMap<>();
    private final java.util.Map<java.util.UUID, Long> fleeing = new java.util.HashMap<>();

    public Metreas(EntityType<? extends Metreas> type, Level level) {
        super(type, level);
        setMaxUpStep((float) STEP_HEIGHT);
        setPersistenceRequired();
        xpReward = 500;
    }

    public static AttributeSupplier.Builder attributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, LIFE).add(Attributes.MOVEMENT_SPEED, SPEED)
                .add(Attributes.KNOCKBACK_RESISTANCE, KNOCKBACK_RESISTANCE).add(Attributes.FOLLOW_RANGE, FOLLOW)
                .add(Attributes.ARMOR, ARMOR).add(Attributes.ARMOR_TOUGHNESS, ARMOR_TOUGHNESS)
                .add(Attributes.ATTACK_DAMAGE, COMBO_DAMAGE);
    }

    @SubscribeEvent
    public static void registerAttributes(EntityAttributeCreationEvent event) {
        event.put(ModEntities.METREAS.get(), attributes().build());
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(MOVE, (byte) 0);
        entityData.define(PART, (byte) 0);
        entityData.define(PART_START, 0);
        entityData.define(PART_LENGTH, 1);
        entityData.define(CUT, 0);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new Duel());
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, .65));
    }

    // ------------------------------------------------------------------ her armour and sword

    @Override
    protected void populateDefaultEquipmentSlots(RandomSource random, DifficultyInstance difficulty) {
        // (no armour for now: the Divine Plates are to be made over, and she wears them again then)
        setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(MetreasItems.TENENTE.get()));
        setDropChance(EquipmentSlot.MAINHAND, 0);
    }

    @Override
    public net.minecraft.world.entity.SpawnGroupData finalizeSpawn(net.minecraft.world.level.ServerLevelAccessor level, DifficultyInstance difficulty,
                                                                  net.minecraft.world.entity.MobSpawnType reason,
                                                                  net.minecraft.world.entity.SpawnGroupData data, CompoundTag tag) {
        data = super.finalizeSpawn(level, difficulty, reason, data, tag);
        populateDefaultEquipmentSlots(random, difficulty);
        return data;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    // ------------------------------------------------------------------ what the pose reads

    public Move move() {
        return Move.values()[entityData.get(MOVE)];
    }

    public Part part() {
        return Part.values()[entityData.get(PART)];
    }

    /** How far through its part she is (0 to 1), as of this moment of the frame. */
    public float progress(float partial) {
        float t = (float) (level().getGameTime() - entityData.get(PART_START)) + partial;
        return Mth.clamp(t / Math.max(1, entityData.get(PART_LENGTH)), 0, 1);
    }

    public int cut() {
        return entityData.get(CUT);
    }

    /** Whether her armour is open: staggered, posture broken. */
    public boolean open() {
        return part() == Part.STAGGER;
    }

    // ------------------------------------------------------------------ the fight

    private void begin(Move move, Part part, int length) {
        long now = level().getGameTime();
        entityData.set(MOVE, (byte) move.ordinal());
        entityData.set(PART, (byte) part.ordinal());
        entityData.set(PART_START, (int) now);
        entityData.set(PART_LENGTH, Math.max(1, length));
        partEnds = now + Math.max(1, length);
        if (part == Part.ACTIVE) {
            struck.clear();
            int period = Math.max(1, MEASURE_ECHO_PERIOD - Integer.bitCount(honors));
            boolean echo = !challenger(getTarget()) || ++swingCount % period == 0;
            echoHits = (!wave || npcOpponent(getTarget()) && duelist == null) && echo ? new HashSet<>() : null;
            echoFirst = true;
            if (echoHits != null) playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 1, .8F);
        }
    }

    /** Windups, quicker in the second phase. */
    private int paced(int windup) {
        double pace = secondPhase ? SECOND_PACE : 1;
        if (!challenger(getTarget()) && duelist == null) pace *= MOB_WINDUP;
        return Math.max(1, (int) Math.round(windup * pace));
    }

    private void fight(LivingEntity foe) {
        long now = level().getGameTime();
        Move move = move();
        Part part = part();
        if (part == Part.STAGGER) {
            getNavigation().stop();
            if (now >= partEnds) recover();
            return;
        }
        boolean packCombat = npcOpponent(foe) && duelist == null;
        if (packCombat && now >= counterstepAt && now % FORMATION_SCAN == 0 && formationStep(foe, now)) {
            counterstepAt = now + COUNTERSTEP_COOLDOWN;
            holdFootworkUntil = now + COUNTERSTEP_COMMIT;
        }
        if (onGround() && !blessedAgainst(foe, now) && available(Move.FLANK) && now >= evadeAt && (move == Move.NONE || part == Part.WINDUP && move == Move.COMBO)
                && (now % THREAT_INTERVAL == 0 && evadeIncomingShot(foe) || evadeMelee(foe))) {
            evadeAt = now + EVADE_COOLDOWN;
            return;
        }
        if (move == Move.NONE) {
            choose(foe, now);
            return;
        }
        if (part == Part.WINDUP) {
            getNavigation().stop();
            face(foe);
            if (wave && waveAim == null && partEnds - now <= WAVE_LOCK_TICKS) {
                Vec3 origin = position().add(0, getBbHeight() * .6, 0);
                waveAim = intercept(foe, origin, WAVE_STEP).normalize();
                ServerLevel server = (ServerLevel) level();
                for (int i = 1; i <= 5; i++) {
                    Vec3 spark = origin.add(waveAim.scale(i));
                    server.sendParticles(ParticleTypes.END_ROD, spark.x, spark.y, spark.z, 1, 0, 0, 0, 0);
                }
            }
            if (now >= partEnds) strike(move, foe);
        } else if (part == Part.ACTIVE) {
            if (move == Move.THRUST && !wave) {
                Vec3 ahead = Vec3.directionFromRotation(risingThrust ? swingPitch : 0, swingYaw).scale(THRUST_RUSH);
                if (now >= holdFootworkUntil && struck.isEmpty() && !horizontalCollision && safeStep(ahead.scale(DASH_LOOKAHEAD))) {
                    setDeltaMovement(ahead.x, risingThrust ? ahead.y : getDeltaMovement().y, ahead.z);
                }
            }
            if (wave) advanceWave();
            else {
                int length = entityData.get(PART_LENGTH);
                float done = 1 - (partEnds - now) / (float) length;
                if (packCombat && move == Move.PERILOUS) cut(move, Math.max(0, done - .5F / length));
                if (!open()) cut(move, done);
            }
            if (now >= partEnds && part() == Part.ACTIVE) after(move, foe);
        } else if (part == Part.RECOVER) {
            getNavigation().stop();
            if (now >= partEnds) {
                begin(Move.NONE, Part.NONE, 1);
                restUntil = now + (packCombat ? 1 : Integer.bitCount(honors) >= HONOR_MASTERY ? REST_MIN : REST_MIN + random.nextInt(REST_MAX - REST_MIN + 1));
            }
        }
    }

    /** What next: closing in, or one of her moves, by how far her foe is and what it is doing. */
    private void choose(LivingEntity foe, long now) {
        double gap = Ranges.gap(foe, position());
        face(foe);
        // (one eating or drinking within her reach is punished at once)
        boolean healing = foe.isUsingItem() && (foe.getUseItem().isEdible() || foe.getUseItem().getItem() instanceof PotionItem);
        if (!hasLineOfSight(foe)) {
            pursue(foe, now);
            return;
        }
        boolean marked = foe instanceof Player player && oath(player) >= OATH_MARKS;
        long sinceBlow = now - lastBlows.getOrDefault(foe.getUUID(), Long.MIN_VALUE / 2);
        boolean retreating = foe.getDeltaMovement().dot(foe.position().subtract(position())) > 0;
        if (foe instanceof Player && Integer.bitCount(honors) >= HONOR_RETREAT && !marked
                && sinceBlow >= BLESSING_RESET - RETREAT_WINDOW && sinceBlow < BLESSING_RESET && gap <= CLOSE) {
            orbit(foe, true);
            return;
        }
        if (now < restUntil && !healing && !marked) {
            if (gap > CLOSE || retreating) pursue(foe, now);
            else {
                getNavigation().stop();
                orbit(foe, gap < CROWDED);
            }
            return;
        }
        boolean above = foe.getY() > getEyeY() + AIR_TARGET_HEIGHT;
        risingThrust = above && gap <= THRUST_TO && onGround();
        wave = false;
        waveAim = null;
        if (above && assailants >= HORDE_SIZE - 1 && gap <= WAVE_RANGE && now >= waveAt) {
            risingThrust = false;
            wave = true;
            waveAt = now + MOB_WAVE_COOLDOWN;
            open(available(Move.THRUST) ? Move.THRUST : Move.VAULT, THRUST_WINDUP);
            return;
        }
        if (risingThrust && available(Move.THRUST)) {
            takeoffY = getY();
            open(Move.THRUST, THRUST_WINDUP);
            return;
        }
        if (gap <= CROWDED && !marked && crowd < HORDE_SIZE && !blessedAgainst(foe, now) && available(Move.BACKSTEP) && now >= evadeAt && !horizontalCollision) {
            evadeAt = now + EVADE_COOLDOWN;
            open(Move.BACKSTEP, BACKSTEP_WINDUP);
            Vec3 away = position().subtract(foe.position()).multiply(1, 0, 1);
            away = away.lengthSqr() < 1e-4 ? Vec3.directionFromRotation(0, getYRot()).scale(-1) : away.normalize();
            if (now >= holdFootworkUntil && safeStep(away.scale(BACKSTEP_LEAP * DASH_LOOKAHEAD))) setDeltaMovement(away.x * BACKSTEP_LEAP, BACKSTEP_LIFT, away.z * BACKSTEP_LEAP);
        } else if (gap <= CLOSE || crowd >= HORDE_SIZE && gap <= PERILOUS_REACH) {
            if (available(Move.PERILOUS) && now >= perilousAt && (crowd >= HORDE_SIZE || foe instanceof Player p && (p.isBlocking() || marked || honors != 0) && lastOpening == Move.COMBO)) {
                perilousAt = now + (challenger(foe) ? PERILOUS_COOLDOWN : MOB_PERILOUS_COOLDOWN);
                open(Move.PERILOUS, PERILOUS_WINDUP);
            } else if (!available(Move.COMBO) || !marked && (lastOpening == Move.COMBO || lastOpening != Move.VAULT && retreating)) {
                open(Move.VAULT, VAULT_WINDUP);
            } else {
                cutsLeft = COMBO_HITS_MIN + random.nextInt(COMBO_HITS_MAX - COMBO_HITS_MIN + 1) + (secondPhase ? 1 : 0);
                entityData.set(CUT, 0);
                open(Move.COMBO, COMBO_WINDUP);
            }
        } else if (gap <= WAVE_RANGE && now >= waveAt && (gap > THRUST_TO || above || unreachable)) {
            wave = true;
            waveAt = now + (npcOpponent(foe) && duelist == null ? MOB_WAVE_COOLDOWN : WAVE_COOLDOWN);
            open(available(Move.THRUST) ? Move.THRUST : Move.VAULT, PERILOUS_WINDUP);
        } else if (!above && gap < VAULT_DISTANCE && onGround() && lastOpening != Move.VAULT) {
            open(Move.VAULT, VAULT_WINDUP);
        } else if (!above && available(Move.THRUST) && gap <= THRUST_TO && (gap >= THRUST_FROM || healing || marked)) {
            open(Move.THRUST, THRUST_WINDUP);
        } else if (!available(Move.THRUST) && gap > THRUST_TO && gap <= WAVE_RANGE) {
            // Reposition for a fresh firing angle before another ranged sequence.
            orbit(foe, false);
        } else {
            pursue(foe, now);
        }
    }

    private boolean blessedAgainst(LivingEntity foe, long now) {
        return now - lastBlows.getOrDefault(foe.getUUID(), Long.MIN_VALUE / 2) >= BLESSING_RESET;
    }
    private boolean available(Move move) {
        return move != lastOpening || repeats < REPEAT_LIMIT;
    }

    private void orbit(LivingEntity foe, boolean retreat) {
        Vec3 line = foe.position().subtract(position()).multiply(1, 0, 1).normalize();
        int side = (tickCount / ORBIT_PERIOD + getId()) % 2 == 0 ? 1 : -1;
        Vec3 step = new Vec3(-line.z * side, 0, line.x * side);
        if (retreat) step = step.subtract(line);
        if (!safeStep(step)) {
            step = step.scale(-1);
            if (!safeStep(step)) return;
        }
        getMoveControl().setWantedPosition(getX() + step.x, getY(), getZ() + step.z, ORBIT_SPEED);
    }

    private boolean challenger(LivingEntity entity) {
        return entity instanceof ServerPlayer player && !(player instanceof net.minecraftforge.common.util.FakePlayer)
                && player.server.getPlayerList().getPlayer(player.getUUID()) == player;
    }

    private boolean npcOpponent(LivingEntity entity) {
        return entity instanceof Monster || entity instanceof Player && !challenger(entity);
    }

    /** Compare escape lanes against the whole incoming volley while the blade finishes its own motion. */
    private boolean formationStep(LivingEntity foe, long now) {
        Vec3 center = getBoundingBox().getCenter();
        var hazards = new java.util.ArrayList<Vec3>();
        for (Projectile shot : level().getEntitiesOfClass(Projectile.class, getBoundingBox().inflate(FORMATION_RADIUS),
                shot -> shot.getOwner() instanceof Monster owner && !blessedAgainst(owner, now))) {
            Vec3 velocity = shot.getDeltaMovement();
            if (velocity.lengthSqr() < .01) continue;
            double time = center.subtract(shot.position()).dot(velocity) / velocity.lengthSqr();
            if (time < 0 || time > EVADE_LOOKAHEAD) continue;
            Vec3 impact = shot.position().add(velocity.scale(time));
            if (impact.distanceToSqr(center) < BLAST_CLEARANCE * BLAST_CLEARANCE) hazards.add(impact);
        }
        for (Monster mob : level().getEntitiesOfClass(Monster.class, getBoundingBox().inflate(CLOSE),
                mob -> mob.getTarget() == this && (!blessedAgainst(mob, now) || crowd >= HORDE_SIZE))) {
            hazards.add(mob.position().add(mob.getDeltaMovement().scale(FORMATION_SCAN)).add(0, getBbHeight() / 2, 0));
        }
        if (foe instanceof Player && !challenger(foe)) {
            for (Player npc : level().getEntitiesOfClass(Player.class, getBoundingBox().inflate(FORMATION_RADIUS),
                    npc -> npc.isAlive() && !challenger(npc) && (npc == foe || lastBlows.containsKey(npc.getUUID())))) {
                Vec3 future = npc.position().add(npc.getDeltaMovement().scale(FORMATION_SCAN));
                if (future.distanceToSqr(position()) <= VAULT_DISTANCE * VAULT_DISTANCE)
                    hazards.add(future.add(0, getBbHeight() / 2, 0));
            }
        }
        if (hazards.isEmpty()) return false;
        Vec3 best = null;
        double score = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            Vec3 step = Vec3.directionFromRotation(0, yBodyRot + i * 45).scale(COUNTERSTEP_SPEED);
            Vec3 travel = step.scale(DASH_LOOKAHEAD);
            if (!safeStep(travel)) continue;
            Vec3 end = center.add(travel);
            double clearance = Double.POSITIVE_INFINITY;
            for (Vec3 danger : hazards) clearance = Math.min(clearance, danger.distanceToSqr(end));
            double value = clearance - Math.abs(end.distanceTo(foe.position()) - CLOSE) * .25;
            if (value > score) {
                score = value;
                best = step;
            }
        }
        if (best == null) return false;
        getNavigation().stop();
        setDeltaMovement(best.x, getDeltaMovement().y, best.z);
        return true;
    }

    private boolean evadeIncomingShot(LivingEntity foe) {
        Vec3 center = getBoundingBox().getCenter();
        for (Projectile shot : level().getEntitiesOfClass(Projectile.class, getBoundingBox().inflate(EVADE_SCAN),
                shot -> shot.getOwner() == foe)) {
            Vec3 velocity = shot.getDeltaMovement();
            if (velocity.horizontalDistanceSqr() < .01) continue;
            Vec3 relative = center.subtract(shot.position());
            double ticks = relative.dot(velocity) / velocity.lengthSqr();
            if (ticks <= 0 || ticks > EVADE_LOOKAHEAD || relative.subtract(velocity.scale(ticks)).lengthSqr() > PROJECTILE_MISS_SQR) continue;
            Vec3 side = new Vec3(-velocity.z, 0, velocity.x).normalize().scale(EVADE_STEP);
            if (flank(side)) return true;
        }
        return false;
    }

    private boolean evadeMelee(LivingEntity foe) {
        if (!foe.swinging || Ranges.gap(foe, position()) > CLOSE || !hasLineOfSight(foe)) return false;
        Vec3 line = position().subtract(foe.position()).multiply(1, 0, 1).normalize();
        if (line.lengthSqr() < .01 || foe.getLookAngle().dot(line) < MELEE_FACING) return false;
        return flank(new Vec3(-line.z, 0, line.x).scale(EVADE_STEP));
    }

    private boolean flank(Vec3 side) {
        int first = random.nextBoolean() ? 1 : -1;
        for (int sign : new int[]{first, -first}) {
            Vec3 step = side.scale(sign);
            if (!safeStep(step.scale(DASH_LOOKAHEAD))) continue;
            wave = risingThrust = false;
            entityData.set(CUT, sign > 0 ? 0 : 1);
            open(Move.FLANK, FLANK_WINDUP);
            setDeltaMovement(step.x, FLANK_LIFT, step.z);
            return true;
        }
        return false;
    }

    boolean safeStep(Vec3 step) {
        Vec3 horizontal = step.multiply(1, 0, 1);
        if (level().getBlockCollisions(this, getBoundingBox().expandTowards(horizontal)).iterator().hasNext()) return false;
        Vec3 end = position().add(horizontal);
        var at = net.minecraft.core.BlockPos.containing(end);
        if (level().getFluidState(at).is(net.minecraft.tags.FluidTags.LAVA)) return false;
        // Trace to the landing surface, including when already airborne.
        double drop = SAFE_DROP + (risingThrust && !onGround() ? Math.max(0, getY() - takeoffY) : 0);
        HitResult floor = level().clip(new ClipContext(end.add(0, .1, 0), end.add(0, -drop, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, this));
        return floor.getType() != HitResult.Type.MISS && !level().getFluidState(
                net.minecraft.core.BlockPos.containing(floor.getLocation().subtract(0, .05, 0))).is(net.minecraft.tags.FluidTags.LAVA);
    }

    private void pursue(LivingEntity foe, long now) {
        if (now < nextPathAt) return;
        nextPathAt = now + PATH_INTERVAL;
        boolean stalled = pathSample != null && now - sampledAt >= STUCK_WINDOW && now - sampledAt <= STUCK_WINDOW + PATH_INTERVAL
                && pathSample.distanceToSqr(position()) < STUCK_PROGRESS * STUCK_PROGRESS;
        if (pathSample == null || now - sampledAt >= STUCK_WINDOW || now < sampledAt) {
            pathSample = position();
            sampledAt = now;
        }
        if (!stalled && hasLineOfSight(foe) && distanceTo(foe) < VAULT_DISTANCE) {
            Vec3 step = foe.position().subtract(position()).multiply(1, 0, 1).normalize();
            if (safeStep(step)) {
                getNavigation().stop();
                getMoveControl().setWantedPosition(foe.getX(), foe.getY(), foe.getZ(), PURSUIT_SPEED);
                unreachable = false;
                return;
            }
        }
        if (!stalled && getNavigation().moveTo(foe, PURSUIT_SPEED) && !horizontalCollision && !getNavigation().isStuck()) {
            unreachable = getNavigation().getPath() == null || !getNavigation().getPath().canReach();
            return;
        }
        unreachable = true;
        if (stalled || horizontalCollision) {
            getNavigation().stop();
            if (onGround() || isInWater()) getJumpControl().jump();
            Vec3 side = foe.position().subtract(position()).cross(new Vec3(0, 1, 0)).normalize().scale(EVADE_STEP);
            if (!safeStep(side)) side = side.scale(-1);
            if (safeStep(side)) setDeltaMovement(side.x, getDeltaMovement().y, side.z);
        }
        Vec3 detour = DefaultRandomPos.getPosTowards(this, DETOUR_RADIUS, DETOUR_HEIGHT, foe.position(), Math.PI / 2);
        if (detour != null) getNavigation().moveTo(detour.x, detour.y, detour.z, PURSUIT_SPEED);
    }

    /** A move begins with its tell: a pose held, a sound, a glint on the blade (red for the perilous blow). */
    private void open(Move move, int windup) {
        repeats = lastOpening == move ? repeats + 1 : 1;
        lastOpening = move;
        if (move != Move.FLANK) entityData.set(CUT, 0);
        begin(move, Part.WINDUP, paced(windup));
        getNavigation().stop();
        if (!(level() instanceof ServerLevel server)) return;
        Vec3 blade = position().add(0, getBbHeight() * .7, 0).add(Vec3.directionFromRotation(0, yBodyRot + 70).scale(.6));
        if (move == Move.PERILOUS) {
            server.sendParticles(new DustParticleOptions(new Vector3f(.9F, .05F, .05F), 2.0F), blade.x, blade.y + .6, blade.z, 24, .25, .4, .25, 0);
            playSound(SoundEvents.WARDEN_SONIC_CHARGE, 1.4F, 1.3F);
        } else {
            if (wave) playSound(SoundEvents.TRIDENT_THUNDER, .55F, 1.7F);
            server.sendParticles(ParticleTypes.ELECTRIC_SPARK, blade.x, blade.y + .4, blade.z, 8, .1, .3, .1, .05);
            playSound(SoundEvents.TRIDENT_RETURN, 1.0F, .7F + random.nextFloat() * .2F);
        }
    }

    private Vec3 intercept(LivingEntity foe, Vec3 origin, double speed) {
        Vec3 center = foe.getBoundingBox().getCenter();
        double leadTicks = Math.min(MAX_LEAD_TICKS, center.distanceTo(origin) / speed);
        return center.add(foe.getDeltaMovement().scale(leadTicks)).subtract(origin);
    }

    private void strike(Move move, LivingEntity foe) {
        Vec3 origin = position().add(0, getBbHeight() * .6, 0);
        AABB bounds = foe.getBoundingBox();
        Vec3 aim = new Vec3(foe.getX(), Mth.clamp(origin.y, bounds.minY + .1, bounds.maxY - .1), foe.getZ()).subtract(origin);
        if (wave && waveAim != null) aim = waveAim;
        else if (risingThrust) aim = intercept(foe, origin, THRUST_RUSH);
        swingYaw = (float) Math.toDegrees(Math.atan2(-aim.x, aim.z));
        swingPitch = (float) -Math.toDegrees(Math.atan2(aim.y, aim.horizontalDistance()));
        if (wave) waveFront = origin;
        if (!wave && (move == Move.VAULT || move == Move.FLANK)) {
            double speed = Math.min(aim.horizontalDistance() * .32, VAULT_SPEED);
            Vec3 step = Vec3.directionFromRotation(0, swingYaw).scale(speed);
            if (level().getGameTime() >= holdFootworkUntil && safeStep(step.scale(DASH_LOOKAHEAD))) setDeltaMovement(step.x, move == Move.VAULT ? VAULT_LIFT : getDeltaMovement().y, step.z);
        }
        if ((move == Move.COMBO || move == Move.PERILOUS) && aim.horizontalDistance() > CROWDED) {
            Vec3 step = Vec3.directionFromRotation(0, swingYaw).scale(CUT_STEP);
            if (level().getGameTime() >= holdFootworkUntil && safeStep(step.scale(DASH_LOOKAHEAD))) setDeltaMovement(step.x, getDeltaMovement().y, step.z);
        }
        int active = switch (move) {
            case FLANK -> FLANK_ACTIVE;
            case VAULT -> VAULT_ACTIVE;
            case COMBO -> COMBO_ACTIVE;
            case THRUST -> THRUST_ACTIVE;
            case BACKSTEP -> BACKSTEP_ACTIVE;
            case PERILOUS -> PERILOUS_ACTIVE;
            case NONE -> 1;
        };
        begin(move, Part.ACTIVE, wave ? THRUST_ACTIVE : active);
        playSound(move == Move.PERILOUS ? SoundEvents.WARDEN_ATTACK_IMPACT : SoundEvents.PLAYER_ATTACK_SWEEP, 1.2F, move == Move.PERILOUS ? .6F : .8F);
    }

    /** After the blade moved: the next cut of a combo (the last held back a while), or the recovery. */
    private void after(Move move, LivingEntity foe) {
        if (move == Move.PERILOUS && foe instanceof Player p && p.isAlive() && Ranges.gap(p, position()) <= PERILOUS_REACH) recognize(p, 4);
        if (move == Move.COMBO && --cutsLeft > 0 && hasLineOfSight(foe) && Ranges.gap(foe, position()) <= COMBO_REACH) {
            entityData.set(CUT, cut() + 1);
            int hold = COMBO_BETWEEN + (cutsLeft == 1 ? random.nextInt(COMBO_DELAY_MAX + 1) : 0);
            begin(Move.COMBO, Part.WINDUP, paced(hold));
            face(foe);
            return;
        }
        int recover = switch (move) {
            case FLANK -> FLANK_RECOVER;
            case VAULT -> VAULT_RECOVER;
            case COMBO -> COMBO_RECOVER;
            case THRUST -> THRUST_RECOVER;
            case BACKSTEP -> BACKSTEP_RECOVER;
            case PERILOUS -> PERILOUS_RECOVER;
            case NONE -> 1;
        };
        begin(move, Part.RECOVER, npcOpponent(foe) && duelist == null ? Math.max(1, (int) (recover * MOB_RECOVERY)) : recover);
    }

    /** The blade where it is now (done: how far through its swing), and whatever it meets. */
    private void cut(Move move, float done) {
        double reach;
        double arc;
        switch (move) {
            case THRUST -> {
                reach = THRUST_REACH;
                arc = 0;
            }
            case PERILOUS -> {
                reach = PERILOUS_REACH;
                arc = PERILOUS_ARC;
            }
            default -> {
                reach = COMBO_REACH;
                arc = COMBO_ARC;
            }
        }
        // (cuts swing from one side to the other, every other cut the other way)
        double side = cut() % 2 == 0 ? 1 : -1;
        double yaw = swingYaw + side * arc * (.5 - done);
        float pitch = swingPitch;
        if (move == Move.VAULT) {
            yaw = swingYaw;
            pitch += -45 + 110 * done;
        }
        Vec3 from = position().add(0, getBbHeight() * .6, 0), way = Vec3.directionFromRotation(pitch, (float) yaw);
        float damage = bladeDamage(move);
        Vec3 end = hitSegment(move, from, from.add(way.scale(reach)), struck, damage);
        recordEcho(move, from, end, damage);
    }

    private void recordEcho(Move move, Vec3 from, Vec3 end, float damage) {
        if (echoHits != null) {
            echoes.addLast(new Echo(level().getGameTime() + ECHO_DELAY, move, from, end, echoHits, damage, echoFirst));
            echoFirst = false;
            ghostTrail(from, end, false);
        }
    }

    private void advanceWave() {
        if (waveFront == null) return;
        Vec3 next = waveFront.add(Vec3.directionFromRotation(swingPitch, swingYaw).scale(WAVE_STEP));
        Vec3 end = hitSegment(Move.THRUST, waveFront, next, struck, THRUST_DAMAGE);
        recordEcho(Move.THRUST, waveFront, end, THRUST_DAMAGE);
        ServerLevel server = (ServerLevel) level();
        for (double d = 0; d < end.distanceTo(waveFront); d += .45) {
            Vec3 at = waveFront.lerp(end, d / end.distanceTo(waveFront));
            server.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 1, .07, .07, .07, 0);
        }
        waveFront = end.equals(next) ? next : null;
    }

    private Vec3 hitSegment(Move move, Vec3 from, Vec3 to, Set<Integer> hits, float damage) {
        HitResult block = level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        Vec3 end = block.getType() == HitResult.Type.MISS ? to : block.getLocation();
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, new AABB(from, end).inflate(BLADE_PADDING),
                e -> e != this && canAttack(e) && !hits.contains(e.getId()))) {
            AABB body = e.getBoundingBox().inflate(BLADE_PADDING);
            if (body.contains(from) || body.clip(from, end).isPresent()) {
                hits.add(e.getId());
                land(move, e, from, damage);
                if (hits == struck && open()) break;
            }
        }
        return end;
    }

    private void ghostTrail(Vec3 from, Vec3 end, boolean released) {
        var tint = new DustParticleOptions(new Vector3f(.42F, .72F, 1), released ? 1.1F : .55F);
        for (double d = 0, length = from.distanceTo(end); d < length; d += .6) {
            Vec3 at = from.lerp(end, d / length);
            ((ServerLevel) level()).sendParticles(tint, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        }
    }

    private void replayEchoes(long now) {
        while (!echoes.isEmpty() && echoes.peekFirst().due() <= now) {
            Echo echo = echoes.removeFirst();
            if (echo.first()) level().playSound(null, echo.from().x, echo.from().y, echo.from().z,
                    SoundEvents.AMETHYST_BLOCK_CHIME, getSoundSource(), 1, 1.6F);
            Vec3 end = hitSegment(echo.move(), echo.from(), echo.end(), echo.hits(), echo.damage());
            ghostTrail(echo.from(), end, true);
        }
    }

    private float bladeDamage(Move move) {
        return switch (move) {
            case THRUST -> risingThrust && !wave ? RISING_DAMAGE : THRUST_DAMAGE;
            case PERILOUS -> PERILOUS_DAMAGE;
            case COMBO -> challenger(getTarget()) && cutsLeft > 1 ? PRESSURE_DAMAGE : COMBO_DAMAGE;
            default -> COMBO_DAMAGE;
        };
    }

    /** Her blade meets one: turned aside by a shield raised just in time, or it strikes. */
    private void land(Move move, LivingEntity e, Vec3 origin, float damage) {
        if (move != Move.PERILOUS && e instanceof Player p && p.isBlocking() && p.getTicksUsingItem() <= DEFLECT_WINDOW) {
            playSound(SoundEvents.ANVIL_LAND, .9F, 1.6F);
            if (level() instanceof ServerLevel server) {
                Vec3 at = e.position().add(0, e.getBbHeight() * .6, 0);
                server.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 14, .2, .2, .2, .4);
            }
            recognize(p, 1);
            gainPosture(DEFLECT_POSTURE, p);
            return;
        }
        // (the Oath, broken three times, is paid with this blow)
        boolean paid = e instanceof Player p && oath(p) >= OATH_MARKS;
        if (paid) damage *= OATH_MULTIPLIER;
        DamageSource source = move == Move.PERILOUS
                ? new DamageSource(level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ModDamageTypes.METREAS_PERILOUS), this)
                : new DamageSource(damageSources().mobAttack(this).typeHolder(), this, this, origin);
        boolean contest = npcOpponent(e) && (getTarget() == e || lastBlows.containsKey(e.getUUID())) && !e.isBlocking();
        long now = level().getGameTime();
        Resistance previous = resistance.get(e.getUUID());
        float force = contest && previous != null ? previous.force() : 1;
        float before = e.getHealth() + e.getAbsorptionAmount();
        boolean ready = e.invulnerableTime <= 10 && !e.isInvulnerableTo(source);
        boolean landed = e.hurt(source, damage * force);
        if (contest && ready && e.isAlive()) {
            float dealt = before - e.getHealth() - e.getAbsorptionAmount();
            if (dealt < damage * RESISTANCE_THRESHOLD || previous != null && dealt < damage && dealt > 0) {
                float next = dealt > 0 ? force * damage / dealt : force * REJECTED_CUT_STEP;
                resistance.put(e.getUUID(), new Resistance(Math.min(MAX_COMMITTED_FORCE, next), now));
            } else if (previous != null) resistance.put(e.getUUID(), new Resistance(force, now));
        }
        if (landed) {
            if (paid && e instanceof Player p) {
                oath.remove(p.getUUID());
                p.displayClientMessage(Component.translatable("rangi.metreas.oath.paid"), true);
                playSound(SoundEvents.WITHER_SPAWN, .8F, 1.6F);
            }

            Vec3 push = e.position().subtract(origin).multiply(1, 0, 1);
            if (push.lengthSqr() > 1e-4) e.knockback(move == Move.PERILOUS ? 1.2 : .5, -push.x, -push.z);
        }
    }

    /** The first blow of a sequence, turned aside: a ring of light and a bell. */
    private void blessed() {
        playSound(SoundEvents.SHIELD_BLOCK, 1.0F, 1.4F);
        playSound(SoundEvents.BELL_BLOCK, .7F, 1.8F);
        if (level() instanceof ServerLevel server)
            server.sendParticles(ParticleTypes.END_ROD, getX(), getY() + getBbHeight() * .55, getZ(), 18, .45, .5, .45, .03);
    }

    // ------------------------------------------------------------------ the Oath

    public int oath(Player p) {
        return oath.getOrDefault(p.getUUID(), 0);
    }

    /** One broke the Oath (healed or fled): a mark, and a word of how many. */
    void mark(Player p) {
        int marks = Math.min(OATH_MARKS, oath(p) + 1);
        oath.put(p.getUUID(), marks);
        p.displayClientMessage(Component.translatable(marks >= OATH_MARKS ? "rangi.metreas.oath.full" : "rangi.metreas.oath", marks, OATH_MARKS), true);
        if (level() instanceof ServerLevel server)
            server.sendParticles(ParticleTypes.SOUL, p.getX(), p.getY() + p.getBbHeight() + .4, p.getZ(), 6 * marks, .25, .15, .25, .02);
        playSound(SoundEvents.SOUL_ESCAPE, 1.0F, .6F + .2F * marks);
    }

    /** Whether one is fleeing her: far, long enough, marked once for it. */
    private void watchFlight(LivingEntity foe, long now) {
        if (!(foe instanceof Player p)) return;
        if (Ranges.gap(p, position()) <= OATH_FLEE) {
            fleeing.remove(p.getUUID());
            return;
        }
        long since = fleeing.computeIfAbsent(p.getUUID(), id -> now);
        if (since != Long.MAX_VALUE && now - since >= OATH_FLEE_TIME) {
            fleeing.put(p.getUUID(), Long.MAX_VALUE);
            mark(p);
        }
    }

    private void face(LivingEntity foe) {
        getLookControl().setLookAt(foe, 30, 30);
        Vec3 to = foe.position().subtract(position());
        float yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90;
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
    }

    // ------------------------------------------------------------------ posture

    private void gainPosture(float amount, net.minecraft.world.entity.Entity attacker) {
        if (open()) return;
        posture += amount;
        postureAt = level().getGameTime();
        if (posture >= POSTURE_MAX) {
            if (attacker instanceof Player player) recognize(player, 2);
            breakPosture();
        }
    }

    private void breakPosture() {
        posture = POSTURE_MAX;
        begin(Move.NONE, Part.STAGGER, STAGGER);
        getNavigation().stop();
        playSound(SoundEvents.SHIELD_BREAK, 1.4F, .7F);
        playSound(SoundEvents.ANVIL_LAND, 1.0F, .5F);
        if (level() instanceof ServerLevel server)
            server.sendParticles(ParticleTypes.CRIT, getX(), getY() + getBbHeight() * .6, getZ(), 40, .4, .6, .4, .5);
    }

    /** Back on her feet, posture settled. */
    private void recover() {
        posture = 0;
        begin(Move.NONE, Part.NONE, 1);
        restUntil = level().getGameTime() + REST_MIN;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || amount <= 0) return super.hurt(source, amount);
        boolean wasOpen = open();
        // (the first blow of a sequence is turned aside by her blessing; a broken body has none)
        if (source.getEntity() != null && source.getEntity() != this) {
            long now = level().getGameTime();
            boolean first = source.getEntity() instanceof LivingEntity attacker && blessedAgainst(attacker, now);
            lastBlows.put(source.getEntity().getUUID(), now);

            if (source.getEntity() instanceof Player p && !challenger(p) && duelist == null
                    && (npcRival == null || !npcRival.isAlive())) npcRival = p;
            if (first && !wasOpen) {
                blessed();
                if (source.getEntity() instanceof LivingEntity attacker && canAttack(attacker)) {
                    if (getTarget() == null || !getTarget().isAlive() || challenger(attacker)) setTarget(attacker);
                    if (attacker == getTarget() && move() == Move.NONE && Ranges.gap(attacker, position()) <= CLOSE) {
                        cutsLeft = COMBO_HITS_MIN;
                        face(attacker);
                        wave = risingThrust = false;
                        open(available(Move.COMBO) ? Move.COMBO : Move.VAULT, FLANK_WINDUP);
                    } else restUntil = now;
                }
                return false;
            }
        }
        if (!wasOpen && source.getDirectEntity() instanceof LivingEntity striker && npcOpponent(striker)
                && amount >= HEAVY_IMPACT && duelist == null && hasLineOfSight(striker)
                && Ranges.gap(striker, position()) <= COMBO_REACH && level().getGameTime() >= riposteAt) {
            riposteAt = level().getGameTime() + DEFLECT_WINDOW;
            face(striker);
            Vec3 from = position().add(0, getBbHeight() * .6, 0);
            Vec3 end = striker.getBoundingBox().getCenter();
            playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1, 1.25F);
            HitResult obstruction = level().clip(new ClipContext(from, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
            if (obstruction.getType() == HitResult.Type.MISS)
                land(Move.FLANK, striker, from, Math.max(COMBO_DAMAGE, amount));
        }
        // (any blow fills her posture, even one her armour turns aside; the one that finds her open strikes harder)
        if (!wasOpen && source.getEntity() instanceof LivingEntity attacker && npcOpponent(attacker)
                && amount >= HEAVY_IMPACT && hasLineOfSight(attacker)) {
            // Catch heavy blows on the blade. A broken guard takes the full follow-up.
            float absorbed = amount * HEAVY_GUARD;
            amount -= absorbed;
            gainPosture(Math.min(amount * HIT_POSTURE, DEFLECT_POSTURE), attacker);
            braceUntil = level().getGameTime() + DEFLECT_WINDOW;
            playSound(SoundEvents.SHIELD_BLOCK, .8F, 1.25F);
        } else if (!wasOpen && source.getEntity() != null) gainPosture(amount * HIT_POSTURE, source.getEntity());
        boolean landed = super.hurt(source, wasOpen ? amount * CRITICAL : amount);
        if (wasOpen && landed) {
            playSound(SoundEvents.PLAYER_ATTACK_CRIT, 1.4F, .6F);
            recover();
        }
        if (!secondPhase && getHealth() <= getMaxHealth() * SECOND_PHASE && isAlive()) {
            secondPhase = true;
            playSound(SoundEvents.WARDEN_ROAR, 1.6F, 1.2F);
            if (level() instanceof ServerLevel server)
                server.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, getX(), getY() + 1, getZ(), 60, .5, 1, .5, .05);
        }
        return landed;
    }

    private void recognize(Player player, int feat) {
        if (player != getTarget() || (honors & feat) != 0) return;
        honors |= feat;
        playSound(SoundEvents.BELL_RESONATE, 1, 1 + .15F * Integer.bitCount(honors));
        ((ServerLevel) level()).sendParticles(ParticleTypes.ENCHANT, getX(), getEyeY(), getZ(), 16, .4, .4, .4, .1);
    }

    private double threat(Monster mob) {
        if (mob == getLastHurtByMob()) return Double.POSITIVE_INFINITY;
        return mob.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE) ? mob.getAttributeValue(Attributes.ATTACK_DAMAGE) : 0;
    }

    @Override
    public void travel(Vec3 input) {
        if (!level().isClientSide && braceUntil > level().getGameTime() && !open()) {
            Vec3 motion = getDeltaMovement();
            if (motion.lengthSqr() > THRUST_RUSH * THRUST_RUSH)
                setDeltaMovement(motion.normalize().scale(THRUST_RUSH));
        }
        super.travel(input);
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        replayEchoes(level().getGameTime());
        if (duelist != null && (!duelist.isAlive() || duelist.level() != level() || !canAttack(duelist)
                || duelist.isRemoved())) {
            duelist = null;
            honors = 0;
        }
        if (duelist == null && npcRival == null && !lastBlows.isEmpty() && !(getTarget() instanceof Player)) {
            for (java.util.UUID id : lastBlows.keySet()) {
                if (((ServerLevel) level()).getEntity(id) instanceof Player npc && !challenger(npc)
                        && npc.isAlive() && canAttack(npc) && distanceTo(npc) <= NPC_PURSUIT_RANGE) {
                    npcRival = npc;
                    break;
                }
            }
        }
        if (getTarget() instanceof Player p && challenger(p) && duelist == null) duelist = p;
        if (npcRival != null && (npcRival.isRemoved() || !npcRival.isAlive() || npcRival.level() != level()
                || !canAttack(npcRival) || distanceTo(npcRival) > NPC_PURSUIT_RANGE)) npcRival = null;
        if (duelist == null && npcRival == null && getTarget() instanceof Player npc && !challenger(npc)) npcRival = npc;
        if (duelist != null && getTarget() != duelist) setTarget(duelist);
        else if (duelist == null && npcRival != null && getTarget() != npcRival) setTarget(npcRival);
        if ((tickCount + getId()) % TARGET_INTERVAL == 0) {
            crowd = 0;
            assailants = 0;
            Monster best = null;
            for (Monster mob : level().getEntitiesOfClass(Monster.class, getBoundingBox().inflate(FOLLOW),
                    mob -> mob.isAlive() && mob.canAttack(this) && (mob.getTarget() == this || mob.distanceToSqr(this) <= HOSTILE_RANGE * HOSTILE_RANGE))) {
                if (mob.getTarget() == null && mob.hasLineOfSight(this)) mob.setTarget(this);
                if (mob.getTarget() != this || !canAttack(mob)) continue;
                assailants++;
                if (Ranges.gap(mob, position()) <= PERILOUS_REACH) crowd++;
                if (best == null || threat(mob) > threat(best)
                        || threat(mob) == threat(best) && distanceToSqr(mob) < distanceToSqr(best)) best = mob;
            }
            if (duelist == null && npcRival == null && assailants >= HORDE_SIZE - 1 && best != null) {
                if (focus == null || !focus.isAlive() || !canAttack(focus) || distanceTo(focus) > FOLLOW) focus = best;
                if (getTarget() != focus) setTarget(focus);
            } else {
                focus = null;
                if (duelist == null && npcRival == null && best != null && (getTarget() == null || !getTarget().isAlive()
                        || getTarget() instanceof Monster current && threat(best) > threat(current))) setTarget(best);
            }
            long now = level().getGameTime();
            resistance.values().removeIf(read -> now - read.lastContact() > BLESSING_RESET);
            lastBlows.values().removeIf(time -> now - time >= BLESSING_RESET);
        }
        setAggressive(getTarget() != null && getTarget().isAlive());
        long now = level().getGameTime();
        if (!open() && posture > 0 && now - postureAt > POSTURE_GRACE) posture = Math.max(0, posture - POSTURE_SETTLE);
        if (getTarget() != null) watchFlight(getTarget(), now);
        if (duelist != null && oath(duelist) >= OATH_MARKS && now % TARGET_INTERVAL == 0)
            ((ServerLevel) level()).sendParticles(ParticleTypes.SOUL_FIRE_FLAME, duelist.getX(), duelist.getEyeY(),
                    duelist.getZ(), OATH_MARKS, .25, .2, .25, 0);
        lifeBar.setProgress(getHealth() / getMaxHealth());
        postureBar.setProgress(Mth.clamp(posture / POSTURE_MAX, 0, 1));
    }

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        lifeBar.addPlayer(player);
        postureBar.addPlayer(player);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        lifeBar.removePlayer(player);
        postureBar.removePlayer(player);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("Posture", posture);
        tag.putBoolean("SecondPhase", secondPhase);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        posture = tag.getFloat("Posture");
        secondPhase = tag.getBoolean("SecondPhase");
    }

    /** Healing near her while she fights one breaks the Oath. */
    @Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
    public static final class Oath {
        private Oath() {
        }

        @SubscribeEvent
        public static void healed(net.minecraftforge.event.entity.living.LivingEntityUseItemEvent.Finish event) {
            if (!(event.getEntity() instanceof Player p) || p.level().isClientSide) return;
            ItemStack used = event.getItem();
            if (!used.isEdible() && !(used.getItem() instanceof PotionItem)) return;
            for (Metreas m : p.level().getEntitiesOfClass(Metreas.class, p.getBoundingBox().inflate(OATH_NEAR), m -> m.getTarget() == p))
                m.mark(p);
        }
    }

    /** Her one goal: the duel with whatever she fights. */
    private final class Duel extends Goal {
        Duel() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return getTarget() != null && getTarget().isAlive() || move() != Move.NONE || open();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity foe = getTarget();
            if (foe == null || !foe.isAlive()) {
                if (open() && level().getGameTime() >= partEnds) recover();
                else if (!open()) begin(Move.NONE, Part.NONE, 1);
                return;
            }
            fight(foe);
        }
    }
}
