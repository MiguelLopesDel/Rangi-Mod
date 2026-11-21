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
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.level.Level;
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
    public enum Move { NONE, COMBO, THRUST, BACKSTEP, PERILOUS }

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
    private float swingYaw;
    private final Set<Integer> struck = new HashSet<>();
    /** When the last blow landed on her (the Blessing of the First Blow turns aside the first of each sequence). */
    private long lastBlowAt = Long.MIN_VALUE / 2;
    /** The marks of the Oath each one bears, and since when each one has fled her (once marked for it: never again). */
    private final java.util.Map<java.util.UUID, Integer> oath = new java.util.HashMap<>();
    private final java.util.Map<java.util.UUID, Long> fleeing = new java.util.HashMap<>();

    public Metreas(EntityType<? extends Metreas> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        xpReward = 500;
    }

    public static AttributeSupplier.Builder attributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, LIFE).add(Attributes.MOVEMENT_SPEED, SPEED)
                .add(Attributes.KNOCKBACK_RESISTANCE, KNOCKBACK_RESISTANCE).add(Attributes.FOLLOW_RANGE, FOLLOW)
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
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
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
        if (part == Part.ACTIVE) struck.clear();
    }

    /** Windups, quicker in the second phase. */
    private int paced(int windup) {
        return secondPhase ? (int) Math.round(windup * SECOND_PACE) : windup;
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
        if (move == Move.NONE) {
            choose(foe, now);
            return;
        }
        if (part == Part.WINDUP) {
            getNavigation().stop();
            face(foe);
            if (now >= partEnds) strike(move);
        } else if (part == Part.ACTIVE) {
            if (move == Move.THRUST) {
                Vec3 ahead = Vec3.directionFromRotation(0, swingYaw).scale(THRUST_RUSH);
                setDeltaMovement(ahead.x, getDeltaMovement().y, ahead.z);
            }
            cut(move, 1 - (partEnds - now) / (float) entityData.get(PART_LENGTH));
            if (now >= partEnds) after(move, foe);
        } else if (part == Part.RECOVER) {
            getNavigation().stop();
            if (now >= partEnds) {
                begin(Move.NONE, Part.NONE, 1);
                restUntil = now + REST_MIN + random.nextInt(REST_MAX - REST_MIN + 1);
            }
        }
    }

    /** What next: closing in, or one of her moves, by how far her foe is and what it is doing. */
    private void choose(LivingEntity foe, long now) {
        double gap = Ranges.gap(foe, position());
        face(foe);
        // (one eating or drinking within her reach is punished at once)
        boolean healing = foe.isUsingItem() && (foe.getUseItem().isEdible() || foe.getUseItem().getItem() instanceof PotionItem);
        if (now < restUntil && !healing) {
            if (gap > CLOSE) getNavigation().moveTo(foe, 1.1);
            else getNavigation().stop();
            return;
        }
        if (gap <= CROWDED) {
            open(Move.BACKSTEP, BACKSTEP_WINDUP);
            Vec3 away = position().subtract(foe.position()).multiply(1, 0, 1);
            away = away.lengthSqr() < 1e-4 ? Vec3.directionFromRotation(0, getYRot()).scale(-1) : away.normalize();
            setDeltaMovement(away.x * BACKSTEP_LEAP, .35, away.z * BACKSTEP_LEAP);
        } else if (gap <= CLOSE) {
            if (now >= perilousAt && random.nextDouble() < PERILOUS_CHANCE) {
                perilousAt = now + PERILOUS_COOLDOWN;
                open(Move.PERILOUS, PERILOUS_WINDUP);
            } else {
                cutsLeft = COMBO_HITS_MIN + random.nextInt(COMBO_HITS_MAX - COMBO_HITS_MIN + 1) + (secondPhase ? 1 : 0);
                entityData.set(CUT, 0);
                open(Move.COMBO, COMBO_WINDUP);
            }
        } else if (gap >= THRUST_FROM && gap <= THRUST_TO || healing && gap <= THRUST_TO) {
            open(Move.THRUST, THRUST_WINDUP);
        } else {
            getNavigation().moveTo(foe, 1.1);
        }
    }

    /** A move begins with its tell: a pose held, a sound, a glint on the blade (red for the perilous blow). */
    private void open(Move move, int windup) {
        begin(move, Part.WINDUP, paced(windup));
        getNavigation().stop();
        if (!(level() instanceof ServerLevel server)) return;
        Vec3 blade = position().add(0, getBbHeight() * .7, 0).add(Vec3.directionFromRotation(0, yBodyRot + 70).scale(.6));
        if (move == Move.PERILOUS) {
            server.sendParticles(new DustParticleOptions(new Vector3f(.9F, .05F, .05F), 2.0F), blade.x, blade.y + .6, blade.z, 24, .25, .4, .25, 0);
            playSound(SoundEvents.WARDEN_SONIC_CHARGE, 1.4F, 1.3F);
        } else {
            server.sendParticles(ParticleTypes.ELECTRIC_SPARK, blade.x, blade.y + .4, blade.z, 8, .1, .3, .1, .05);
            playSound(SoundEvents.TRIDENT_RETURN, 1.0F, .7F + random.nextFloat() * .2F);
        }
    }

    private void strike(Move move) {
        swingYaw = yBodyRot;
        int active = switch (move) {
            case COMBO -> COMBO_ACTIVE;
            case THRUST -> THRUST_ACTIVE;
            case BACKSTEP -> BACKSTEP_ACTIVE;
            case PERILOUS -> PERILOUS_ACTIVE;
            case NONE -> 1;
        };
        begin(move, Part.ACTIVE, active);
        playSound(move == Move.PERILOUS ? SoundEvents.WARDEN_ATTACK_IMPACT : SoundEvents.PLAYER_ATTACK_SWEEP, 1.2F, move == Move.PERILOUS ? .6F : .8F);
    }

    /** After the blade moved: the next cut of a combo (the last held back a while), or the recovery. */
    private void after(Move move, LivingEntity foe) {
        if (move == Move.COMBO && --cutsLeft > 0) {
            entityData.set(CUT, cut() + 1);
            int hold = COMBO_BETWEEN + (cutsLeft == 1 ? random.nextInt(COMBO_DELAY_MAX + 1) : 0);
            begin(Move.COMBO, Part.WINDUP, paced(hold));
            face(foe);
            return;
        }
        int recover = switch (move) {
            case COMBO -> COMBO_RECOVER;
            case THRUST -> THRUST_RECOVER;
            case BACKSTEP -> BACKSTEP_RECOVER;
            case PERILOUS -> PERILOUS_RECOVER;
            case NONE -> 1;
        };
        begin(move, Part.RECOVER, recover);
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
        Vec3 from = position().add(0, getBbHeight() * .6, 0), way = Vec3.directionFromRotation(0, (float) yaw);
        AABB around = getBoundingBox().inflate(reach + 1);
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, around, e -> e != this && e.isAlive() && !struck.contains(e.getId()))) {
            AABB body = e.getBoundingBox().inflate(.25);
            for (double d = .8; d <= reach; d += .4) {
                if (body.contains(from.add(way.scale(d)))) {
                    struck.add(e.getId());
                    land(move, e);
                    break;
                }
            }
        }
    }

    /** Her blade meets one: turned aside by a shield raised just in time, or it strikes. */
    private void land(Move move, LivingEntity e) {
        if (move != Move.PERILOUS && e instanceof Player p && p.isBlocking() && p.getTicksUsingItem() <= DEFLECT_WINDOW) {
            playSound(SoundEvents.ANVIL_LAND, .9F, 1.6F);
            if (level() instanceof ServerLevel server) {
                Vec3 at = e.position().add(0, e.getBbHeight() * .6, 0);
                server.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 14, .2, .2, .2, .4);
            }
            gainPosture(DEFLECT_POSTURE);
            return;
        }
        float damage = switch (move) {
            case THRUST -> THRUST_DAMAGE;
            case PERILOUS -> PERILOUS_DAMAGE;
            default -> COMBO_DAMAGE;
        };
        // (the Oath, broken three times, is paid with this blow)
        if (e instanceof Player p && oath(p) >= OATH_MARKS) {
            damage *= OATH_MULTIPLIER;
            oath.remove(p.getUUID());
            p.displayClientMessage(Component.translatable("rangi.metreas.oath.paid"), true);
            playSound(SoundEvents.WITHER_SPAWN, .8F, 1.6F);
        }
        DamageSource source = move == Move.PERILOUS
                ? new DamageSource(level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ModDamageTypes.METREAS_PERILOUS), this)
                : damageSources().mobAttack(this);
        if (e.hurt(source, damage)) {
            Vec3 push = e.position().subtract(position()).multiply(1, 0, 1);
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

    private void gainPosture(float amount) {
        if (open()) return;
        posture += amount;
        postureAt = level().getGameTime();
        if (posture >= POSTURE_MAX) breakPosture();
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
            boolean first = now - lastBlowAt > BLESSING_RESET;
            lastBlowAt = now;
            if (first && !wasOpen) {
                blessed();
                return false;
            }
        }
        // (any blow fills her posture, even one her armour turns aside; the one that finds her open strikes harder)
        if (!wasOpen && source.getEntity() != null) gainPosture(amount * HIT_POSTURE);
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

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        long now = level().getGameTime();
        if (!open() && posture > 0 && now - postureAt > POSTURE_GRACE) posture = Math.max(0, posture - POSTURE_SETTLE);
        if (getTarget() != null) watchFlight(getTarget(), now);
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
