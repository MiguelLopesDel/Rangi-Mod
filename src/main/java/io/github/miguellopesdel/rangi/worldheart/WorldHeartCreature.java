package io.github.miguellopesdel.rangi.worldheart;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import io.github.miguellopesdel.rangi.network.EclipseStrikePacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.registry.ModDamageTypes;
import net.minecraftforge.network.PacketDistributor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = Rangi.MOD_ID, bus = net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus.MOD)
public final class WorldHeartCreature extends PathfinderMob {
    /** True while a hostile mob is near: the veil is thrown back and she hunts. */
    private static final EntityDataAccessor<Boolean> REVEALED =
            SynchedEntityData.defineId(WorldHeartCreature.class, EntityDataSerializers.BOOLEAN);
    /** Entity event: the scythe swing that calls the beam down. */
    public static final byte STRIKE_EVENT = 61;
    static final double SIGHT = 16;
    static final float STRIKE_DAMAGE = 1000;
    static final double STRIKE_RADIUS = 1.6;
    private static final int REVEAL_HOLD = 100;

    private Vec3 orbitCenter;
    private LivingEntity foe;
    private int revealHold;
    private float veil = 1, veilO = 1;
    private int strikeTick = -1000;

    public WorldHeartCreature(EntityType<? extends WorldHeartCreature> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder attributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, 24).add(Attributes.MOVEMENT_SPEED, 0.18);
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void registerAttributes(net.minecraftforge.event.entity.EntityAttributeCreationEvent event) {
        event.put(ModEntities.PEARL_MANTA.get(), attributes().build());
        event.put(ModEntities.AURELIA_LUCIS.get(), attributes().build());
    }

    public boolean isManta() {
        return getType() == ModEntities.PEARL_MANTA.get();
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(REVEALED, false);
    }

    public boolean isRevealed() {
        return entityData.get(REVEALED);
    }

    /** 1 with the veil over the face, 0 with it thrown back. */
    public float veil(float partial) {
        return Mth.lerp(partial, veilO, veil);
    }

    /** Progress through the scythe swing, 0 to 1 while it plays. */
    public float strikeProgress(float partial) {
        return (tickCount - strikeTick + partial) / 14F;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide && !isManta()) {
            veilO = veil;
            veil = Mth.approach(veil, isRevealed() ? 0 : 1, .06F);
        }
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == STRIKE_EVENT) strikeTick = tickCount;
        else super.handleEntityEvent(id);
    }

    @Override
    protected void registerGoals() {
        if (isManta()) return;
        goalSelector.addGoal(0, new EclipseHunt(this));
        goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 10));
        goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }

    @Override
    public boolean isNoGravity() {
        return isManta() || super.isNoGravity();
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide || isNoAi()) return;
        if (!isManta()) {
            scanForFoes();
            float offset = Mth.wrapDegrees(getYHeadRot() - yBodyRot);
            if (Math.abs(offset) > 34.0F) {
                float target = getYHeadRot() - Math.copySign(30.0F, offset);
                float body = Mth.approachDegrees(yBodyRot, target, 4.0F);
                setYRot(body);
                setYBodyRot(body);
            }
            return;
        }
        if (orbitCenter == null) orbitCenter = position().subtract(12, 0, 0);
        double angle = (level().getGameTime() % 840) * Math.PI / 420;
        Vec3 target = orbitCenter.add(12 * Math.cos(angle), 1.2 * Math.sin(angle * 2), 12 * Math.sin(angle));
        Vec3 step = target.subtract(position());
        if (step.lengthSqr() < 1.0E-5 || !level().hasChunkAt(blockPosition().offset(
                Mth.floor(step.x), Mth.floor(step.y), Mth.floor(step.z)))) return;
        move(MoverType.SELF, step.scale(Math.min(1, 0.14 / step.length())));
        setYRot((float) (Mth.atan2(-step.x, step.z) * Mth.RAD_TO_DEG));
        setYBodyRot(getYRot());
        setYHeadRot(getYRot());
    }

    LivingEntity foe() {
        return foe != null && foe.isAlive() && foe.level() == level() ? foe : null;
    }

    private void scanForFoes() {
        if (tickCount % 10 != 0) return;
        foe = level().getNearestEntity(LivingEntity.class,
                TargetingConditions.forCombat().range(SIGHT).selector(e -> e instanceof Enemy && !(e instanceof WorldHeartCreature)),
                this, getX(), getEyeY(), getZ(), getBoundingBox().inflate(SIGHT, SIGHT / 2, SIGHT));
        revealHold = foe != null ? REVEAL_HOLD : Math.max(0, revealHold - 10);
        entityData.set(REVEALED, revealHold > 0);
    }

    /** Steps through the void to a free spot behind the foe (or beside it), facing it. */
    boolean stepBehind(LivingEntity target) {
        Vec3 facing = Vec3.directionFromRotation(0, target.getYRot());
        double reach = target.getBbWidth() / 2 + 1.3;
        for (int turn : new int[]{0, 45, -45, 90, -90, 135, -135, 180}) {
            Vec3 spot = target.position().subtract(facing.yRot(turn * Mth.DEG_TO_RAD).scale(reach));
            if (!level().noCollision(this, getBoundingBox().move(spot.subtract(position())))
                    || level().getBlockState(BlockPos.containing(spot).below()).isAir()) continue;
            Vec3 from = position();
            teleportTo(spot.x, spot.y, spot.z);
            float yaw = (float) (Mth.atan2(target.getZ() - spot.z, target.getX() - spot.x) * Mth.RAD_TO_DEG) - 90;
            setYRot(yaw);
            setYBodyRot(yaw);
            setYHeadRot(yaw);
            ServerLevel server = (ServerLevel) level();
            for (Vec3 at : new Vec3[]{from, spot}) {
                server.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y + 1, at.z, 40, .3, .8, .3, .06);
                server.playSound(null, at.x, at.y, at.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, .8F, .55F);
            }
            gameEvent(GameEvent.TELEPORT);
            return true;
        }
        return false;
    }

    /** The swing: everyone nearby sees the beam start to fall on {@code at}. */
    void beginStrike(Vec3 at, int fallTicks) {
        level().broadcastEntityEvent(this, STRIKE_EVENT);
        level().playSound(null, at.x, at.y, at.z, SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.HOSTILE, 1.2F, 1.4F);
        RangiNetwork.CHANNEL.send(PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(
                at.x, at.y, at.z, 128, level().dimension())), new EclipseStrikePacket(at, fallTicks, false));
    }

    /** The beam lands: it ignores the Resistance effect, and players caught in it see their screen blink. */
    void landStrike(Vec3 at) {
        ServerLevel server = (ServerLevel) level();
        DamageSource source = new DamageSource(server.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(ModDamageTypes.ECLIPSE), this);
        AABB column = new AABB(at.x - STRIKE_RADIUS, at.y - 1, at.z - STRIKE_RADIUS, at.x + STRIKE_RADIUS, at.y + 8, at.z + STRIKE_RADIUS);
        for (LivingEntity victim : server.getEntitiesOfClass(LivingEntity.class, column,
                e -> e.isAlive() && !(e instanceof WorldHeartCreature))) {
            double dx = victim.getX() - at.x, dz = victim.getZ() - at.z;
            if (dx * dx + dz * dz > STRIKE_RADIUS * STRIKE_RADIUS) continue;
            victim.invulnerableTime = 0;
            boolean hit = victim.hurt(source, STRIKE_DAMAGE);
            if (hit && victim instanceof ServerPlayer player) {
                RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new EclipseStrikePacket(at, 0, true));
            }
        }
        server.playSound(null, at.x, at.y, at.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.HOSTILE, 2.5F, .6F);
        server.playSound(null, at.x, at.y, at.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 1.2F, 1.3F);
        server.sendParticles(ParticleTypes.REVERSE_PORTAL, at.x, at.y + .2, at.z, 80, .9, .2, .9, .25);
        server.sendParticles(ParticleTypes.SONIC_BOOM, at.x, at.y + 1, at.z, 1, 0, 0, 0, 0);
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (isManta()) return super.mobInteract(player, hand);
        if (!level().isClientSide) player.displayClientMessage(Component.translatable("rangi.aurelia.greeting"), true);
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (orbitCenter != null) {
            tag.putDouble("OrbitX", orbitCenter.x);
            tag.putDouble("OrbitY", orbitCenter.y);
            tag.putDouble("OrbitZ", orbitCenter.z);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("OrbitX")) orbitCenter = new Vec3(tag.getDouble("OrbitX"), tag.getDouble("OrbitY"), tag.getDouble("OrbitZ"));
    }
}
