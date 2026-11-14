package io.github.miguellopesdel.rangi.arms;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;

/**
 * Two giant hands, palms up, that their owner stands on and rides through the air: the hands fly,
 * not the one on them (who never gains flight of their own). Their rider steers them as one steers
 * a mount, and the game moves them on the rider's own side as it does a boat, so the hands are
 * always just where their feet are, rising, falling or speeding. They are solid: the rider stands
 * on them.
 *
 * <p>Asked to land, they take over: they find safe ground near (where one can stand: not lava,
 * magma, fire, cactus or the like, with room above; looking farther if there is none, and failing all
 * ground, the top of the water), carry their rider straight down to it through whatever is in the way,
 * slowing as they near it, set them down on it gently, and go.
 */
public class BorneHands extends Entity {
    // (hands, not wings: the one on them never flies)
    /** How high above the hands' own feet their palms are: where their rider stands. */
    public static final double PALMS = 0.35;
    /** How fast they carry their rider (blocks a tick), and faster still when sprinting; how fast they rise. */
    private static final double SPEED = 0.65, SPRINT = 1.15, RISE = 0.55;
    /**
     * How much faster they go the longer they keep going (up to this many times as fast: sprinting, past what
     * wings and rockets reach), and how quickly they gather it (a share of the most, each tick going on).
     */
    private static final double GATHER = 2.8, GATHERING = 0.01;
    /** How far they have gathered speed (1 at rest, up to GATHER), on the side steering them; and climbing. */
    private double gathered = 1, climbing = 1;
    /** How fast they climb at the most, gathered (blocks a tick). */
    private static final double CLIMB = 2.4;
    /** How far about they look for safe ground to land on (farther each time they find none); how long landing may take (ticks). */
    private static final int SEARCH = 14, LIMIT = 200;
    private static final int[] SEARCHES = {SEARCH, 32, 64};

    private static final EntityDataAccessor<Boolean> LANDING = SynchedEntityData.defineId(BorneHands.class, EntityDataSerializers.BOOLEAN);
    /** Where they are landing (chosen by the server, flown to by the rider's side). */
    private static final EntityDataAccessor<java.util.Optional<BlockPos>> SPOT = SynchedEntityData.defineId(BorneHands.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);
    /** Landing in a hurry (asked again, or held up by something): faster down, through whatever is in the way. */
    private static final EntityDataAccessor<Boolean> HURRY = SynchedEntityData.defineId(BorneHands.class, EntityDataSerializers.BOOLEAN);

    /** The rider's bidding, set on the rider's own side every tick. */
    public float forward, strafe;
    public boolean rising, sprinting;
    /** Where they are landing (on the server), and whether they are letting their rider off now. */
    private BlockPos spot;
    private boolean letting;
    private int searched;
    /** Landing: the nearest they have come to the spot so far, and when they last came nearer. */
    private double nearest = Double.MAX_VALUE;
    private int nearer;
    /** Smoothing of where others see them go. */
    private int lerpSteps;
    private double lerpX, lerpY, lerpZ;
    private float lerpYaw;

    public BorneHands(EntityType<?> type, Level level) {
        super(type, level);
        this.noCulling = true;
        // they hold themselves up (and a server lets one ride a floating thing only if it has no weight to fall by)
        setNoGravity(true);
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(LANDING, false);
        entityData.define(HURRY, false);
        entityData.define(SPOT, java.util.Optional.empty());
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }

    public boolean landing() {
        return entityData.get(LANDING);
    }

    boolean letting() {
        return letting;
    }

    /** Down to safe ground, at once: the hands take over from their rider. */
    public void land() {
        if (level().isClientSide || landing()) return;
        entityData.set(LANDING, true);
        entityData.set(HURRY, false);
        entityData.set(SPOT, java.util.Optional.empty());
        spot = null;
        searched = 0;
        landingSince = tickCount;
        nearest = Double.MAX_VALUE;
        nearer = tickCount;
    }

    // ------------------------------------------------------------------ as a thing in the world

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    /**
     * The hands never fall: whatever height they come down by, they come down borne, not dropped. (A
     * mount's fall is passed on to whoever rides it; theirs, with none of it ever counted, hurts no one.)
     */
    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        fallDistance = 0;
        return false;
    }

    @Override
    protected void checkFallDamage(double dy, boolean onGround, net.minecraft.world.level.block.state.BlockState state, BlockPos pos) {
        fallDistance = 0;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return true;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean shouldRiderSit() {
        return false;
    }

    @Override
    public LivingEntity getControllingPassenger() {
        // always flown on their rider's side, landing too (then by themselves, to where the server chose):
        // so they move smoothly, and never through anything
        return getFirstPassenger() instanceof Player p ? p : null;
    }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction move) {
        // standing on the palms, wherever they are
        move.accept(passenger, getX(), getY() + PALMS, getZ());
    }

    /** Let off, the rider stays just where their feet were (not up on top of the hands' tall box, to drop from there). */
    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        return new Vec3(getX(), getY() + PALMS, getZ());
    }

    @Override
    public double getPassengersRidingOffset() {
        return PALMS;
    }

    @Override
    public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps, boolean teleport) {
        lerpX = x;
        lerpY = y;
        lerpZ = z;
        lerpYaw = yaw;
        lerpSteps = 3;
    }

    // ------------------------------------------------------------------ the life of them

    @Override
    public void tick() {
        super.tick();
        Entity rider = getFirstPassenger();
        if (!level().isClientSide && rider == null) {
            discard();
            return;
        }
        // steered only on the side of the rider steering them: not on the server, which counts as
        // "controlling locally" anything with no one steering it (as when landing, when it is the server that carries them down)
        if (getControllingPassenger() instanceof Player player && isControlledByLocalInstance()) {
            // on the rider's own side: they fly as they are bid, or, landing, take themselves down
            if (landing()) {
                autopilot();
            } else {
                if (level().isClientSide) net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT,
                        () -> () -> io.github.miguellopesdel.rangi.client.ClientLift.steer(this));
                steer(player);
            }
            // landing, they go straight to the ground chosen through whatever is in the way (leaves, branches, a
            // roof): nothing holds them up, so nothing can keep them from setting their rider down
            noPhysics = landing();
            move(MoverType.SELF, getDeltaMovement());
        } else if (lerpSteps > 0) {
            // as others see them: on their way to where they were last told
            setPos(getX() + (lerpX - getX()) / lerpSteps, getY() + (lerpY - getY()) / lerpSteps, getZ() + (lerpZ - getZ()) / lerpSteps);
            setYRot(getYRot() + Mth.wrapDegrees(lerpYaw - getYRot()) / lerpSteps);
            lerpSteps--;
        }
        // (on the server they are only where their rider's side says, checked by moving them there: they must pass
        // through what the rider's side lets them through, or the two never agree and it complains every tick)
        if (!level().isClientSide && getControllingPassenger() != null) noPhysics = true;
        if (!level().isClientSide && landing() && rider != null) plan(rider);
        if (rider != null) rider.fallDistance = 0;
    }

    /**
     * Where they go as bid: ahead and to the sides as their rider moves (up or down as the rider
     * looks, going ahead), up while jumping; easing into it and out of it, and hanging still in the
     * air when nothing is bid.
     */
    private void steer(Player player) {
        float yaw = player.getYRot();
        setYRot(yaw);
        Vec3 look = Vec3.directionFromRotation(player.getXRot(), yaw);
        Vec3 left = new Vec3(Math.cos(Math.toRadians(yaw)), 0, Math.sin(Math.toRadians(yaw)));
        // gathering speed the longer they keep going ahead, losing it as they slow or stop
        if (forward > 0) gathered = Math.min(GATHER, gathered + GATHERING * (sprinting ? 1.6 : 1) * gathered);
        else gathered = Math.max(1, gathered - 0.08 * gathered);
        double speed = (sprinting ? SPRINT : SPEED) * gathered;
        // climbing gathers speed too, quickly (up from where one is stuck, or out of a pit, at once)
        if (rising) climbing = Math.min(CLIMB / RISE, climbing + 0.06 * climbing + 0.05);
        else climbing = Math.max(1, climbing * 0.85);
        Vec3 want = look.scale(forward * speed).add(left.scale(strafe * speed * 0.8)).add(0, rising ? RISE * climbing : 0, 0);
        // (climbing answers at once; going ahead eases into it)
        Vec3 eased = getDeltaMovement().lerp(want, want.lengthSqr() > 1.0E-4 ? 0.16 : 0.22);
        if (rising) eased = new Vec3(eased.x, Math.max(eased.y, Mth.lerp(0.5, getDeltaMovement().y, want.y)), eased.z);
        setDeltaMovement(eased);
        // (struck into something, the speed gathered is lost)
        if (horizontalCollision) gathered = 1;
    }

    /**
     * Landing, on the server: safe ground chosen (and chosen again if it stops being safe), with the
     * height to cross at to get over it without passing through anything; told to the rider's side,
     * which flies them there; and once they are resting on it, the rider is let off onto it.
     */
    private void plan(Entity rider) {
        if (spot == null || (tickCount % 20 == 0 && !safe(level(), spot) && !water(level(), spot))) {
            // the nearest safe ground, looking farther each time; failing it, room made right under them (what is in
            // the way broken); failing that (water under them), the water's top to set down on
            if (searched < SEARCHES.length) spot = safeGround(level(), position().add(0, PALMS, 0), SEARCHES[searched]);
            else if (searched == SEARCHES.length) spot = makeRoom(level(), position(), rider);
            else spot = waterBelow(level(), position());
            searched++;
            if (spot == null) {
                entityData.set(SPOT, java.util.Optional.empty());
                if (searched > SEARCHES.length + 1) {
                    // nowhere safe to set them down here, and their rider cannot fly them (the arms gone from them, or
                    // only watching): let off where they are, rather than looked for ground over and over for ever
                    if (!(rider instanceof Player pl) || pl.isSpectator()
                            || !io.github.miguellopesdel.rangi.ability.RangiPowers.can(pl, io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS)) {
                        letting = true;
                        try {
                            rider.stopRiding();
                        } finally {
                            letting = false;
                        }
                        discard();
                        return;
                    }
                    // nowhere safe to set them down here: back to their rider's bidding
                    entityData.set(LANDING, false);
                    entityData.set(HURRY, false);
                    if (rider instanceof ServerPlayer p) {
                        p.displayClientMessage(Component.translatable("rangi.lift.unsafe").withStyle(ChatFormatting.GRAY), true);
                    }
                }
                return;
            }
            entityData.set(SPOT, java.util.Optional.of(spot));
            // (a new spot: how near they come is counted afresh)
            nearest = Double.MAX_VALUE;
            nearer = tickCount;
        }
        double across = Math.hypot(spot.getX() + 0.5 - getX(), spot.getZ() + 0.5 - getZ());
        boolean resting = across < 0.35 && getY() - spot.getY() < 0.15;
        // getting no nearer for a while: in a hurry
        double left = position().distanceTo(Vec3.atBottomCenterOf(spot));
        if (left < nearest - 0.2) {
            nearest = left;
            nearer = tickCount;
        }
        if (tickCount - Math.max(nearer, landingSince) > 40) hurry();
        // there (or, whatever kept them, ten seconds on): set down on it
        if (resting || tickCount - landingSince > LIMIT) letDown(rider);
    }

    /**
     * Landing, on the rider's side: straight to the spot the server chose, through whatever is in the way,
     * quick while far and slowing as they come, gentle over the last of it.
     */
    private void autopilot() {
        var chosen = entityData.get(SPOT);
        if (chosen.isEmpty()) {
            setDeltaMovement(getDeltaMovement().scale(0.85)); // hanging there while the server looks
            return;
        }
        BlockPos s = chosen.get();
        Vec3 to = new Vec3(s.getX() + 0.5, s.getY(), s.getZ() + 0.5).subtract(position());
        double left = to.length();
        // (in a hurry: faster)
        double pace = entityData.get(HURRY) ? 1.7 : 1;
        // quick while far, slowing as they come, and gentle over the last couple of blocks, set down softly
        double speed = left > 2 ? Mth.clamp(left * 0.12, 0.3, 1.4) * pace : Mth.lerp(left / 2, 0.04, 0.3);
        Vec3 want = left < 0.02 ? Vec3.ZERO : to.scale(Math.min(speed, left) / left);
        setDeltaMovement(getDeltaMovement().lerp(want, 0.3));
    }

    private int landingSince;
    /**
     * The top of the water under a point, to set their rider down on if there is no ground about (the water's
     * surface block, with air over it); null if there is none within reach down.
     */
    static BlockPos waterBelow(Level level, Vec3 from) {
        BlockPos.MutableBlockPos pos = BlockPos.containing(from).mutable();
        for (int i = 0; i < 128 && pos.getY() > level.getMinBuildHeight(); i++, pos.move(0, -1, 0)) {
            if (!level.isLoaded(pos)) return null;
            if (!level.getFluidState(pos).isEmpty()) return level.getFluidState(pos).is(net.minecraft.tags.FluidTags.WATER) ? pos.above().immutable() : null;
            if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) return null;
        }
        return null;
    }

    /**
     * Room made to set their rider down right under them: the first firm ground below (what would hurt to stand on,
     * as magma or a cactus, broken through to what is under it), and what fills the place for their feet and head
     * broken, as their rider would break it. Nothing that cannot be broken, nor anything holding things, nor anything
     * protected; and not through water (set down on its top instead). Null if no room can be made.
     */
    static BlockPos makeRoom(Level level, Vec3 from, Entity rider) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel server) || !(rider instanceof ServerPlayer player)) return null;
        BlockPos.MutableBlockPos pos = BlockPos.containing(from).mutable();
        for (int i = 0; i < 160 && pos.getY() > level.getMinBuildHeight() + 1; i++, pos.move(0, -1, 0)) {
            if (!level.isLoaded(pos)) return null;
            if (!level.getFluidState(pos).isEmpty()) return null;
            var st = level.getBlockState(pos);
            if (st.getCollisionShape(level, pos).isEmpty()) continue;
            // firm ground at pos: what would hurt to stand on is broken, and the search goes on below it
            BlockPos feet = pos.above();
            BlockPathTypes type = WalkNodeEvaluator.getBlockPathTypeStatic(level, feet.mutable());
            boolean hurts = type == BlockPathTypes.DAMAGE_FIRE || type == BlockPathTypes.DAMAGE_OTHER || type == BlockPathTypes.DANGER_FIRE
                    || type == BlockPathTypes.DANGER_OTHER || type == BlockPathTypes.LAVA;
            if (hurts && breakable(server, player, pos)) {
                server.destroyBlock(pos, true, player);
                continue;
            }
            for (BlockPos room : new BlockPos[]{feet, feet.above()}) {
                if (level.getBlockState(room).getCollisionShape(level, room).isEmpty() && level.getFluidState(room).isEmpty()) continue;
                if (!breakable(server, player, room)) return null;
                server.destroyBlock(room, true, player);
            }
            return safe(level, feet) ? feet.immutable() : null;
        }
        return null;
    }

    /** Whether the hands may break a block for their rider: something breakable, holding nothing, not protected. */
    private static boolean breakable(net.minecraft.server.level.ServerLevel level, ServerPlayer player, BlockPos pos) {
        var st = level.getBlockState(pos);
        if (st.isAir()) return true;
        if (st.getDestroySpeed(level, pos) < 0 || st.hasBlockEntity() || !level.getFluidState(pos).isEmpty()) return false;
        if (!level.mayInteract(player, pos)) return false;
        return io.github.miguellopesdel.rangi.limbo.LimboProtection.allowed(level, pos, player);
    }

    /** Whether a place is the top of water (as set down on when there is no ground). */
    static boolean water(Level level, BlockPos at) {
        return level.isLoaded(at) && level.getFluidState(at.below()).is(net.minecraft.tags.FluidTags.WATER) && level.getBlockState(at).isAir();
    }

    /** Asked again while landing (or held up by something): on the way down faster, through what is in the way. */
    public void hurry() {
        if (!level().isClientSide && landing()) entityData.set(HURRY, true);
    }

    /** Set down at once on the nearest safe ground (leaving the game, say), or just let off where they are if there is none. */
    public void setDownNow() {
        Entity rider = getFirstPassenger();
        if (rider == null) {
            discard();
            return;
        }
        spot = safeGround(level(), position().add(0, PALMS, 0), SEARCH * 2);
        if (spot != null) {
            letDown(rider);
            return;
        }
        letting = true;
        try {
            rider.stopRiding();
        } finally {
            letting = false;
        }
        discard();
    }

    private void letDown(Entity rider) {
        letting = true;
        try {
            rider.stopRiding();
        } finally {
            letting = false;
        }
        rider.teleportTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
        rider.setDeltaMovement(Vec3.ZERO);
        rider.fallDistance = 0;
        if (rider instanceof ServerPlayer p) p.connection.resetPosition();
        discard();
    }

    // ------------------------------------------------------------------ safe ground

    /**
     * Whether one may stand at a place: on something solid, with nothing dangerous under, in or
     * beside the feet (lava, magma, fire, cactus, berry bushes, powder snow and the like, as the
     * game's own walking creatures judge it), not in water, and with room for the head.
     */
    static boolean safe(Level level, BlockPos feet) {
        if (!level.isLoaded(feet)) return false;
        BlockPathTypes type = WalkNodeEvaluator.getBlockPathTypeStatic(level, feet.mutable());
        if (type != BlockPathTypes.WALKABLE) return false;
        if (!level.getFluidState(feet).isEmpty() || !level.getFluidState(feet.below()).isEmpty()) return false;
        return level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
                && level.getFluidState(feet.above()).isEmpty();
    }

    /** The nearest safe place to stand under and about a point (lower ones a little less near), or null. */
    static BlockPos safeGround(Level level, Vec3 from, int radius) {
        java.util.List<BlockPos> some = safeGround(level, from, radius, 1);
        return some.isEmpty() ? null : some.get(0);
    }

    /** So many of the nearest safe places to stand under and about a point, nearest first. */
    static java.util.List<BlockPos> safeGround(Level level, Vec3 from, int radius, int most) {
        java.util.List<BlockPos> places = new java.util.ArrayList<>();
        java.util.List<Double> nearness = new java.util.ArrayList<>();
        int fx = Mth.floor(from.x), fz = Mth.floor(from.z), fy = Mth.floor(from.y);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                double across = dx * dx + dz * dz;
                if (across > radius * radius) continue;
                int x = fx + dx, z = fz + dz;
                if (!level.isLoaded(pos.set(x, fy, z))) continue;
                // the first floor below (under any roof: within reach down from the hands)
                int top = Math.min(fy + 1, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z));
                for (int y = top; y > Math.max(level.getMinBuildHeight(), fy - 96); y--) {
                    pos.set(x, y - 1, z);
                    var below = level.getBlockState(pos);
                    if (below.isAir()) continue;
                    pos.set(x, y, z);
                    if (safe(level, pos)) {
                        places.add(pos.immutable());
                        nearness.add(across + (fy - y) * 0.15);
                    }
                    break; // only the first floor down this column
                }
            }
        }
        Integer[] order = new Integer[places.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, java.util.Comparator.comparingDouble(nearness::get));
        java.util.List<BlockPos> out = new java.util.ArrayList<>();
        for (int i = 0; i < Math.min(most, order.length); i++) out.add(places.get(order[i]));
        return out;
    }
}
