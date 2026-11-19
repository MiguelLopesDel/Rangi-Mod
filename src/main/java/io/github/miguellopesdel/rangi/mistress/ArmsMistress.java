package io.github.miguellopesdel.rangi.mistress;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.MistressStrikePacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.registry.ModDamageTypes;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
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
    /** How long her owner has to stand still near her, with nothing about, before she sits (ticks). */
    private static final int SETTLE = 100;
    private static final double REACH = 24;
    private UUID owner;
    private LivingEntity provoker;
    private int provokedAt = -1000;
    private int cooldown;
    /** Client: how roused she is, 0 at rest to 1 in her aggressive mode, eased. */
    private float fury, furyO;
    /** Client: how far she has settled into sitting, 0 standing to 1 sat, eased. */
    private float sit, sitO;
    /** Where her owner stood last tick, and for how long they have stood still. */
    private net.minecraft.world.phys.Vec3 ownerLast;
    private int ownerStill;

    public ArmsMistress(EntityType<? extends ArmsMistress> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        xpReward = 0;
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

    public float fury(float partial) {
        return net.minecraft.util.Mth.lerp(partial, furyO, fury);
    }

    LivingEntity owner() {
        if (owner == null || !(level() instanceof ServerLevel server)) return null;
        Player p = server.getPlayerByUUID(owner);
        return p != null && p.isAlive() ? p : null;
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
        if (Mistress.mayLeave(reason)) super.remove(reason);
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
            fury = net.minecraft.util.Mth.approach(fury, mode == MistressMode.AGGRESSIVE ? 1 : mode == MistressMode.DEFENSIVE ? .3F : 0, .05F);
            sitO = sit;
            sit = net.minecraft.util.Mth.approach(sit, sitting() ? 1 : 0, .06F);
        } else {
            LivingEntity master = owner();
            entityData.set(OWNER, master == null ? -1 : master.getId());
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

    /** One strike of the arms: she steps through the dark to the first, and the arms take it and the nearest others with it. */
    private void strike(List<LivingEntity> targets) {
        LivingEntity first = targets.get(0);
        if (distanceToSqr(first) > 5 * 5) stepTo(first);
        int arms = mode() == MistressMode.AGGRESSIVE ? 4 : 2;
        List<LivingEntity> taken = new ArrayList<>();
        for (LivingEntity t : targets) {
            if (taken.size() == arms) break;
            if (t.distanceToSqr(this) < 7.5 * 7.5) taken.add(t);
        }
        if (taken.isEmpty()) return;
        ServerLevel server = (ServerLevel) level();
        DamageSource source = new DamageSource(server.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(ModDamageTypes.MISTRESS), this);
        int[] ids = taken.stream().mapToInt(LivingEntity::getId).toArray();
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> this), new MistressStrikePacket(getId(), ids));
        for (LivingEntity t : taken) {
            t.invulnerableTime = 0;
            t.hurt(source, Math.max(Vigor.WHOLE, t.getMaxHealth() * 10));
            server.sendParticles(ParticleTypes.SQUID_INK, t.getX(), t.getY(.6), t.getZ(), 12, .3, .4, .3, .05);
        }
        getLookControl().setLookAt(first, 60, 60);
        server.playSound(null, getX(), getY(), getZ(), SoundEvents.WARDEN_ATTACK_IMPACT, SoundSource.HOSTILE, .9F, .7F + random.nextFloat() * .3F);
    }

    /** Through the dark to a free place beside {@code target}, on her side of it. */
    private void stepTo(LivingEntity target) {
        Vec3 away = position().subtract(target.position()).multiply(1, 0, 1);
        away = away.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : away.normalize();
        for (int turn = 0; turn < 8; turn++) {
            Vec3 spot = target.position().add(away.yRot(turn * (float) Math.PI / 4).scale(target.getBbWidth() / 2 + 1.6));
            if (!level().noCollision(this, getBoundingBox().move(spot.subtract(position())))) continue;
            ((ServerLevel) level()).sendParticles(ParticleTypes.SQUID_INK, getX(), getY(1), getZ(), 20, .3, .7, .3, .02);
            teleportTo(spot.x, spot.y, spot.z);
            return;
        }
    }

    private void follow(LivingEntity master) {
        double d = distanceToSqr(master);
        if (d > 16 * 16) {
            Vec3 behind = master.position().subtract(Vec3.directionFromRotation(0, master.getYRot()).scale(2));
            if (level().noCollision(this, getBoundingBox().move(behind.subtract(position())))) {
                teleportTo(behind.x, master.getY(), behind.z);
                getNavigation().stop();
                return;
            }
        }
        if (d > 4 * 4) getNavigation().moveTo(master, d > 10 * 10 ? 1.6 : 1.1);
        else if (d < 2.5 * 2.5) getNavigation().stop();
        getLookControl().setLookAt(master, 20, 20);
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
            boolean rest = mode() == MistressMode.PASSIVE && ownerStill > SETTLE && distanceToSqr(master) < 6 * 6;
            entityData.set(SITTING, rest);
            if (rest) {
                getNavigation().stop();
                getLookControl().setLookAt(master, 10, 10);
                return;
            }
            if (cooldown > 0) cooldown--;
            if (cooldown == 0 && master.level() == level()) {
                List<LivingEntity> targets = targets(master);
                if (!targets.isEmpty()) {
                    strike(targets);
                    cooldown = mode() == MistressMode.AGGRESSIVE ? 4 : 8;
                    return;
                }
            }
            if (cooldown < 3) follow(master);
        }
    }
}
