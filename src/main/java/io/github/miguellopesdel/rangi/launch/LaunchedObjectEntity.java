package io.github.miguellopesdel.rangi.launch;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.entity.IEntityAdditionalSpawnData;
import net.minecraftforge.network.NetworkHooks;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Blocks torn out of the world by the Launch ability, as one rigid body taken out of the
 * flow of time: no gravity, no air resistance, no friction.
 *
 * <p>HELD: floats in front of its owner following the crosshair and builds up momentum with
 * no time limit. FLYING: moves in a straight line at constant speed and nothing stops it: it
 * passes through every creature it meets (each takes the full blow, whatever its defences) and
 * perforates every block in its way, with no friction and no loss (see {@link AirCuts#perforate}). It
 * stays out of time for {@link #EFFECT_TICKS} (ten minutes) from when it was taken; a carried
 * player is let go sooner, after {@link #PLAYER_RANGE} blocks of flight. Then it goes back
 * into time and falls as ordinary falling blocks.
 *
 * <p>Physics (blocks, ticks):
 * <pre>
 *   mass      m = sum over blocks of (1 + min(hardness, 10) / 2)
 *   momentum  p = F * t + 0.5 * m          (t = ticks held, F = {@link #FORCE}; unbounded)
 *   speed     v = p / m                     (shown capped at {@link #MAX_SIM_SPEED})
 *   energy    E = p^2 / (2 m)
 *   damage    2 + E                         (no cap)
 *   knockback ~ p
 *   matter    everything its body passes through is perforated, its speed and energy untouched
 * </pre>
 */
public class LaunchedObjectEntity extends Entity implements IEntityAdditionalSpawnData {
    /** Every body loaded, either side: the HUD finds the one its player holds here, not in the world. */
    private static final java.util.Set<LaunchedObjectEntity> LOADED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public static final ResourceKey<DamageType> LAUNCH_DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE, Rangi.id("launch"));
    /** Momentum gained per tick while held. */
    public static final double FORCE = 0.08;
    /** Momentum of an instant throw, per unit of mass (0.5 blocks/tick). */
    public static final double BASE_PUSH = 0.5;
    /** Flight speed actually simulated (20 blocks/tick = 400 b/s); energy uses the real speed. */
    public static final double MAX_SIM_SPEED = 20.0;
    /** A launched player is let go after this many blocks of flight (or the ten minutes). */
    public static final double PLAYER_RANGE = 1000.0;
    /** Whatever the Launch takes stays out of the flow of time this long (10 minutes), blocks too. */
    public static final int EFFECT_TICKS = 10 * 60 * 20;
    private static final double STEP = 0.4;        // collision sub-step, avoids tunnelling

    private static final EntityDataAccessor<Boolean> FLYING =
            SynchedEntityData.defineId(LaunchedObjectEntity.class, EntityDataSerializers.BOOLEAN);
    /** Ticks spent held out of time: the momentum it has built up. */
    private static final EntityDataAccessor<Integer> HELD_TICKS =
            SynchedEntityData.defineId(LaunchedObjectEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> OWNER_ID =
            SynchedEntityData.defineId(LaunchedObjectEntity.class, EntityDataSerializers.INT);
    /** Mass, synced so the client HUD works for carried creatures too. */
    private static final EntityDataAccessor<Float> MASS =
            SynchedEntityData.defineId(LaunchedObjectEntity.class, EntityDataSerializers.FLOAT);

    /** Blocks relative to the body's centre (block origin offsets). */
    private final List<Piece> pieces = new ArrayList<>();
    private UUID owner;
    private Vec3 velocity = Vec3.ZERO;
    private int flightTicks;
    /** Blocks flown since it was launched (saved: a carried player's limit). */
    private double flown;
    private double lastCarve;
    /** Creatures it already passed through (each takes the blow once). */
    private java.util.Set<Integer> struck;
    /** Ticks spent out of the flow of time since it was taken (saved). */
    private int affected;
    private float radius = 0.5F;
    /**
     * On a creature taken out of time: its AI was turned off by that (and is to be turned back on however it
     * comes out: let go, its body gone, a teleport, or a reload that finds it no longer carried).
     */
    public static final String FROZE = "rangiOutOfTimeFroze";
    /** Set while we let the passenger off on purpose (otherwise dismounting is blocked). */
    private boolean releasing;
    /** Momentum and energy fixed at launch (the flight is frictionless: they never decay). */
    private double momentum;
    private double energy;
    /** Part of a volley: its place in the ring circling the owner (-1: held in front instead). */
    private int slot = -1;
    private int slots = 1;

    public record Piece(BlockPos offset, BlockState state) {
    }

    public LaunchedObjectEntity(EntityType<? extends LaunchedObjectEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    public static LaunchedObjectEntity create(ServerPlayer owner, List<BlockPos> positions, Vec3 centre) {
        LaunchedObjectEntity entity = new LaunchedObjectEntity(ModEntities.LAUNCHED_OBJECT.get(), owner.level());
        BlockPos origin = BlockPos.containing(centre);
        for (BlockPos pos : positions) {
            entity.pieces.add(new Piece(pos.subtract(origin), owner.level().getBlockState(pos)));
        }
        entity.owner = owner.getUUID();
        entity.entityData.set(OWNER_ID, owner.getId());
        entity.updateSize();
        entity.moveTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0, 0);
        return entity;
    }

    /** Takes a creature or player out of time: it rides this invisible body, frozen. */
    public static LaunchedObjectEntity carry(ServerPlayer owner, LivingEntity target) {
        LaunchedObjectEntity entity = new LaunchedObjectEntity(ModEntities.LAUNCHED_OBJECT.get(), owner.level());
        entity.owner = owner.getUUID();
        entity.entityData.set(OWNER_ID, owner.getId());
        entity.moveTo(target.getX(), target.getY(), target.getZ(), 0, 0);
        entity.radius = Math.max(0.5F, Math.max(target.getBbWidth(), target.getBbHeight()) / 2.0F + 0.3F);
        entity.entityData.set(MASS, (float) Math.max(0.3, target.getBbWidth() * target.getBbWidth() * target.getBbHeight()));
        owner.level().addFreshEntity(entity);
        target.stopRiding();
        if (target instanceof net.minecraft.world.entity.Mob mob) freeze(mob);
        if (!target.startRiding(entity, true)) {
            if (target instanceof net.minecraft.world.entity.Mob mob) thaw(mob);
            entity.discard();
            return null;
        }
        return entity;
    }

    /** Makes this body one of a volley's: it circles its owner instead of hovering in front. */
    public void orbit(int slot, int slots) {
        this.slot = slot;
        this.slots = Math.max(1, slots);
    }

    @Override
    public void onAddedToWorld() {
        super.onAddedToWorld();
        LOADED.add(this);
    }

    @Override
    public void onRemovedFromWorld() {
        super.onRemovedFromWorld();
        LOADED.remove(this);
    }

    /** The body this player is holding in that world (not flying), if any. */
    public static LaunchedObjectEntity heldBy(Level level, Player player) {
        for (LaunchedObjectEntity body : LOADED) {
            if (body.level() == level && body.ownerId() == player.getId() && !body.isFlying() && !body.isRemoved()) {
                return body;
            }
        }
        return null;
    }

    /** A creature's AI off while it is carried (unless it was off already: then it stays as it was). */
    static void freeze(net.minecraft.world.entity.Mob mob) {
        if (mob.isNoAi()) return;
        mob.getPersistentData().putBoolean(FROZE, true);
        mob.setNoAi(true);
    }

    /** Its AI back, if it was carrying that turned it off. */
    public static void thaw(net.minecraft.world.entity.Mob mob) {
        if (!mob.getPersistentData().getBoolean(FROZE)) return;
        mob.getPersistentData().remove(FROZE);
        mob.setNoAi(false);
    }

    /** However a creature leaves (let go, this body gone, taken off by anything else), it moves again. */
    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if (!level().isClientSide && passenger instanceof net.minecraft.world.entity.Mob mob) thaw(mob);
    }

    public LivingEntity carried() {
        return getFirstPassenger() instanceof LivingEntity living ? living : null;
    }

    public boolean isReleasing() {
        return releasing;
    }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction callback) {
        callback.accept(passenger, getX(), getY(), getZ());
    }

    @Override
    public double getPassengersRidingOffset() {
        return 0.0;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return getPassengers().isEmpty() && pieces.isEmpty();
    }

    /** Lets the carried creature go, giving its AI back. */
    private void dropPassenger(Vec3 motion) {
        LivingEntity living = carried();
        if (living == null) {
            return;
        }
        releasing = true;
        living.stopRiding();
        releasing = false;
        living.setDeltaMovement(motion);
        living.hurtMarked = true;
        if (living instanceof ServerPlayer rider) {
            // the rider's own client still thinks it is mounted for a moment: hand it the
            // server's position and motion now, or its next moves come from where it no longer is
            rider.connection.teleport(rider.getX(), rider.getY(), rider.getZ(), rider.getYRot(), rider.getXRot());
            rider.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(rider));
        }
    }

    private void updateSize() {
        float r = 0.5F;
        double m = 0.0;
        for (Piece p : pieces) {
            r = Math.max(r, (float) Math.sqrt(p.offset.distSqr(BlockPos.ZERO)) + 0.9F);
            if (!p.state.getFluidState().isEmpty()) {
                m += p.state.getFluidState().is(net.minecraft.tags.FluidTags.LAVA) ? 2.5 : 1.0; // liquid density
            } else {
                m += 1.0 + Math.min(Math.max(p.state.getBlock().defaultDestroyTime(), 0.0F), 10.0F) / 2.0;
            }
        }
        radius = r;
        if (!pieces.isEmpty()) {
            entityData.set(MASS, (float) Math.max(m, 0.5));
        }
    }

    /** A carried liquid (one cohesive blob) rather than solid blocks. */
    public boolean isFluid() {
        return !pieces.isEmpty() && pieces.stream().allMatch(p -> !p.state.getFluidState().isEmpty());
    }

    public double mass() {
        return entityData.get(MASS);
    }

    public int heldTicks() {
        return entityData.get(HELD_TICKS);
    }

    /** p = F*t + base push. */
    public double momentumNow() {
        return FORCE * heldTicks() + BASE_PUSH * mass();
    }

    /** E = p^2 / 2m. */
    public double energyNow() {
        double p = momentumNow();
        return p * p / (2.0 * mass());
    }

    /** 0..1 visual intensity of the stored momentum (saturates; the momentum does not). */
    public float tension() {
        return (float) (1.0 - Math.exp(-heldTicks() / 200.0));
    }

    public List<Piece> pieces() {
        return pieces;
    }

    public float radius() {
        return radius;
    }

    public boolean isFlying() {
        return entityData.get(FLYING);
    }


    public boolean isOwnedBy(Player player) {
        return player.getUUID().equals(owner);
    }

    // ------------------------------------------------------------------ server logic

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            return;
        }
        ServerPlayer player = owner == null ? null : (ServerPlayer) ((ServerLevel) level()).getPlayerByUUID(owner);
        if (pieces.isEmpty() && getPassengers().isEmpty()) {
            discard(); // the carried creature died or logged out
            return;
        }
        if (++affected >= EFFECT_TICKS) {
            release(); // ten minutes out of time: it falls back in
            return;
        }
        if (isFlying()) {
            fly(player);
            return;
        }
        if (player == null || !player.isAlive() || player.level() != level()) {
            return; // its holder is gone: it simply stays where it is, still out of time
        }
        // Held: hover in front of the owner (or circle it, in a volley), out of time, building momentum
        Vec3 target = slot >= 0 ? orbitPoint(player) : player.getEyePosition().add(player.getLookAngle().scale(2.5 + radius)).subtract(0, 0.5, 0);
        Vec3 pos = position();
        // The owner left in an instant (transit, a passage, a teleport): it stays behind, hovering
        // out of time, instead of being dragged across the world (and whoever rides it with it).
        if (io.github.miguellopesdel.rangi.launch.TimeFlight.inTransit(player) || pos.distanceToSqr(target) > 48 * 48) {
            return;
        }
        Vec3 next = pos.add(target.subtract(pos).scale(slot >= 0 ? 0.25 : 0.35));
        setPos(next.x, next.y, next.z);
        entityData.set(HELD_TICKS, heldTicks() + 1);
        float charge = tension();
        if (tickCount % 4 == 0) {
            ServerLevel level = (ServerLevel) level();
            level.sendParticles(ParticleTypes.REVERSE_PORTAL, getX(), getY() + 0.5, getZ(), 2 + (int) (charge * 6),
                    radius * 0.6, radius * 0.6, radius * 0.6, 0.02 + charge * 0.05);
        }
        if (tickCount % 20 == 0 && slot <= 0) {
            level().playSound(null, getX(), getY(), getZ(), SoundEvents.BEACON_AMBIENT, SoundSource.PLAYERS, 0.6F,
                    0.6F + charge * 1.2F);
        }
    }

    /**
     * Where a volley block circles: rings around the owner at three heights, turning slowly, the
     * whole formation together (the angle follows the world clock, not each block's own age).
     */
    private Vec3 orbitPoint(ServerPlayer player) {
        int layer = slot % 3;
        double turn = level().getGameTime() * (layer == 1 ? -0.035 : 0.035);
        double angle = Math.PI * 2 * slot / slots + turn;
        double ring = 2.2 + layer * 0.6;
        double height = 0.4 + layer * 0.9 + Math.sin((level().getGameTime() + slot * 7) * 0.08) * 0.15;
        return player.position().add(Math.cos(angle) * ring, height, Math.sin(angle) * ring);
    }

    /** Fires the held body at a point (a volley converges on the crosshair). */
    public void launchAt(ServerPlayer player, Vec3 aim) {
        Vec3 from = position().add(0, 0.5, 0);
        Vec3 dir = aim.subtract(from);
        launch(player, dir.lengthSqr() < 1e-4 ? player.getLookAngle() : dir.normalize());
    }

    /** Fires the held body along the owner's crosshair. */
    public void launch(ServerPlayer player) {
        launch(player, player.getLookAngle());
    }

    private void launch(ServerPlayer player, Vec3 direction) {
        if (isFlying()) {
            return;
        }
        momentum = momentumNow();
        energy = energyNow();
        double speed = Math.min(momentum / mass(), MAX_SIM_SPEED);
        velocity = direction.scale(speed);
        entityData.set(FLYING, true);
        flightTicks = 0;
        flown = 0;
        lastCarve = 0;
        float loud = slot >= 0 ? 0.5F : 2.0F; // a volley is many bodies at once
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.TRIDENT_RIPTIDE_3, SoundSource.PLAYERS, loud, 0.6F + tension() * 0.6F);
        if (slot <= 0) {
            level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 1.5F, 0.5F);
        }
    }

    /**
     * Constant velocity, no gravity, no drag, and nothing in the world stops it: sub-stepped so
     * every creature and block along the way is met.
     */
    private void fly(ServerPlayer player) {
        ++flightTicks;
        double length = velocity.length();
        int steps = Math.max(1, (int) Math.ceil(length / STEP));
        Vec3 step = velocity.scale(1.0 / steps);
        double stepLength = length / steps;
        ServerLevel level = (ServerLevel) level();
        // one search for the whole tick's path (not one per sub-step): whatever it may meet
        AABB swept = bodyBox(position()).minmax(bodyBox(position().add(velocity))).inflate(0.5);
        List<Entity> near = level.getEntities(this, swept, OutOfTime::strikable);
        for (int i = 0; i < steps; i++) {
            Vec3 next = position().add(step);
            if (!level.isLoaded(BlockPos.containing(next))) {
                return; // at the edge of the loaded world: it waits there, still flying, out of time
            }
            setPos(next.x, next.y, next.z);
            flown += stepLength;
            AABB box = bodyBox(next);
            if (!near.isEmpty()) {
                passThrough(level, player, box, near);
            }
            if (flown - lastCarve >= 0.9) {
                lastCarve = flown;
                carve(level, player, box);
            }
            if (carried() instanceof Player && flown >= PLAYER_RANGE) {
                release(); // a player is let go after a thousand blocks
                return;
            }
        }
        if (flightTicks % 2 == 0) {
            level.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 0.5, getZ(), 2, radius * 0.4, radius * 0.4, radius * 0.4, 0.0);
        }
    }

    /** Every creature it meets takes the whole blow, once, and it flies on. */
    private void passThrough(ServerLevel level, ServerPlayer player, AABB box, List<Entity> near) {
        LivingEntity carried = carried();
        for (Entity e : near) {
            if (!e.isAlive() || !e.getBoundingBox().intersects(box)) {
                continue;
            }
            Entity hit = OutOfTime.owner(e);
            if (hit == player || hit == carried || hit == this) {
                continue;
            }
            if (struck == null) {
                struck = new java.util.HashSet<>();
            }
            if (!struck.add(hit.getId())) {
                continue;
            }
            DamageSource source = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                    .getHolderOrThrow(LAUNCH_DAMAGE), this, player);
            OutOfTime.strike(e, source, (float) Math.min(Float.MAX_VALUE, 2.0 + energy));
            // momentum transfer: the push grows with p (kept sane for the physics engine)
            Vec3 dir = velocity.normalize();
            double push = Math.min(momentum * 0.15, 12.0);
            hit.push(dir.x * push, 0.25 + Math.max(dir.y, 0.0) * push, dir.z * push);
            hit.hurtMarked = true;
            Vec3 c = hit.getBoundingBox().getCenter();
            level.sendParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 1, 0, 0, 0, 0);
            level.playSound(null, c.x, c.y, c.z, SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1.0F, 0.6F);
        }
    }

    /** The matter it flies through is perforated: the hole is the body's own shape. */
    private void carve(ServerLevel level, ServerPlayer player, AABB box) {
        // its owner may be offline while it flies on: then the body itself is the one acting
        Entity actor = player != null ? player : this;
        io.github.miguellopesdel.rangi.limbo.LimboProtection.push(actor);
        try (TerrainBatch batch = new TerrainBatch(level)) {
            for (BlockPos pos : BlockPos.betweenClosed(Mth.floor(box.minX), Mth.floor(box.minY), Mth.floor(box.minZ),
                    Mth.floor(box.maxX - 1e-6), Mth.floor(box.maxY - 1e-6), Mth.floor(box.maxZ - 1e-6))) {
                AirCuts.perforate(level, pos, actor, batch);
            }
        } finally {
            io.github.miguellopesdel.rangi.limbo.LimboProtection.pop();
        }
    }

    /** For tests: blocks flown, and setting it (to check the player limit without a 1000-block world). */
    public double flown() {
        return flown;
    }

    public void setFlown(double blocks) {
        flown = blocks;
    }

    private AABB bodyBox(Vec3 centre) {
        LivingEntity carried = carried();
        if (carried != null) {
            double w = carried.getBbWidth() / 2.0;
            return new AABB(centre.x - w, centre.y, centre.z - w, centre.x + w, centre.y + carried.getBbHeight(), centre.z + w);
        }
        double r = Math.max(0.45, radius - 0.4);
        return new AABB(centre.x - r, centre.y, centre.z - r, centre.x + r, centre.y + r * 2.0, centre.z + r);
    }

    /** Back into the flow of time: the body falls apart into ordinary falling blocks. */
    public void release() {
        if (level().isClientSide || isRemoved()) {
            return;
        }
        BlockPos origin = BlockPos.containing(position());
        if (carried() != null) {
            dropPassenger(isFlying() ? velocity.scale(0.2) : Vec3.ZERO);
            discard();
            return;
        }
        if (isFluid()) {
            pour(origin);
            discard();
            return;
        }
        for (Piece p : pieces) {
            BlockPos at = origin.offset(p.offset);
            FallingBlockEntity falling = FallingBlockEntity.fall(level(), at, p.state);
            falling.setDeltaMovement(isFlying() ? velocity.scale(0.2) : Vec3.ZERO);
            falling.dropItem = true;
        }
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.BELL_RESONATE, SoundSource.PLAYERS, 1.0F, 1.6F);
        discard();
    }

    /** The liquid goes back into time as real source blocks around {@code centre} (nothing is lost). */
    private void pour(BlockPos centre) {
        ServerLevel level = (ServerLevel) level();
        BlockState liquid = pieces.get(0).state;
        int left = pieces.size();
        // fill the free spots closest to the centre, a few blocks around at most
        java.util.List<BlockPos> spots = new java.util.ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-3, -3, -3), centre.offset(3, 3, 3))) {
            spots.add(pos.immutable());
        }
        spots.sort(java.util.Comparator.comparingDouble(pos -> pos.distSqr(centre)));
        for (BlockPos pos : spots) {
            if (left <= 0) {
                break;
            }
            BlockState here = level.getBlockState(pos);
            if (here.isAir() || (here.canBeReplaced() && here.getFluidState().isEmpty())) {
                level.setBlock(pos, liquid, 3);
                left--;
            }
        }
        boolean lava = liquid.getFluidState().is(net.minecraft.tags.FluidTags.LAVA);
        level.sendParticles(lava ? ParticleTypes.LAVA : ParticleTypes.SPLASH, getX(), getY() + 0.5, getZ(), 40, 1.0, 0.6, 1.0, 0.2);
        level.playSound(null, getX(), getY(), getZ(), lava ? SoundEvents.BUCKET_EMPTY_LAVA : SoundEvents.GENERIC_SPLASH,
                SoundSource.PLAYERS, 1.5F, 0.8F);
    }

    // ------------------------------------------------------------------ data

    @Override
    protected void defineSynchedData() {
        entityData.define(FLYING, false);
        entityData.define(HELD_TICKS, 0);
        entityData.define(OWNER_ID, -1);
        entityData.define(MASS, 1.0F);
    }

    public int ownerId() {
        return entityData.get(OWNER_ID);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        pieces.clear();
        for (Tag t : tag.getList("pieces", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            pieces.add(new Piece(NbtUtils.readBlockPos(c.getCompound("offset")),
                    NbtUtils.readBlockState(level().holderLookup(Registries.BLOCK), c.getCompound("state"))));
        }
        // Still out of time after a reload: same holder, same flight, the same ten minutes.
        owner = tag.hasUUID("owner") ? tag.getUUID("owner") : null;
        affected = tag.getInt("affected");
        momentum = tag.getDouble("momentum");
        energy = tag.getDouble("energy");
        velocity = new Vec3(tag.getDouble("vx"), tag.getDouble("vy"), tag.getDouble("vz"));
        entityData.set(FLYING, tag.getBoolean("flying"));
        slot = tag.contains("slot") ? tag.getInt("slot") : -1;
        flown = tag.getDouble("flown");
        lastCarve = flown;
        slots = Math.max(1, tag.getInt("slots"));
        updateSize();
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Piece p : pieces) {
            CompoundTag c = new CompoundTag();
            c.put("offset", NbtUtils.writeBlockPos(p.offset));
            c.put("state", NbtUtils.writeBlockState(p.state));
            list.add(c);
        }
        tag.put("pieces", list);
        if (owner != null) {
            tag.putUUID("owner", owner);
        }
        tag.putInt("affected", affected);
        tag.putDouble("momentum", momentum);
        tag.putDouble("energy", energy);
        tag.putDouble("vx", velocity.x);
        tag.putDouble("vy", velocity.y);
        tag.putDouble("vz", velocity.z);
        tag.putBoolean("flying", isFlying());
        tag.putInt("slot", slot);
        tag.putDouble("flown", flown);
        tag.putInt("slots", slots);
    }

    /** A carried player gets out of it (teleport, dimension change, its holder moving on). */
    public void free(ServerPlayer rider) {
        if (getPassengers().contains(rider)) {
            dropPassenger(Vec3.ZERO);
            discard();
        }
    }

    /**
     * The carried player passes the effect on: the other creature or thing takes its place out of
     * time, keeping the body's flight and momentum, and the player is free.
     */
    public boolean redirect(ServerPlayer rider, Entity other) {
        if (!getPassengers().contains(rider) || other == this || other == rider || other.isPassenger() && other.getVehicle() == this
                || other instanceof net.minecraft.world.entity.player.Player) {
            return false;
        }
        dropPassenger(Vec3.ZERO);
        other.stopRiding();
        if (other instanceof net.minecraft.world.entity.Mob mob) freeze(mob);
        moveTo(other.getX(), other.getY(), other.getZ());
        if (!other.startRiding(this, true)) {
            discard();
            return false;
        }
        return true;
    }

    @Override
    public void writeSpawnData(FriendlyByteBuf buf) {
        buf.writeVarInt(pieces.size());
        for (Piece p : pieces) {
            buf.writeBlockPos(p.offset);
            buf.writeId(Block.BLOCK_STATE_REGISTRY, p.state);
        }
    }

    @Override
    public void readSpawnData(FriendlyByteBuf buf) {
        pieces.clear();
        int count = buf.readVarInt();
        for (int i = 0; i < count; i++) {
            pieces.add(new Piece(buf.readBlockPos(), buf.readById(Block.BLOCK_STATE_REGISTRY)));
        }
        updateSize();
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distanceSqr) {
        return distanceSqr < 256 * 256;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(radius + 1.0);
    }
}
