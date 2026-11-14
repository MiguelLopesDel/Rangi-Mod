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
 * magma, fire, cactus or the like, with room above), carry their rider down to it, slowing as they
 * near it, set them down on it gently, and go.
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
    /** How far about they look for safe ground to land on. */
    private static final int SEARCH = 14;

    private static final EntityDataAccessor<Boolean> LANDING = SynchedEntityData.defineId(BorneHands.class, EntityDataSerializers.BOOLEAN);
    /** Where they are landing, and the height they cross at to get over it (chosen by the server, flown by the rider's side). */
    private static final EntityDataAccessor<java.util.Optional<BlockPos>> SPOT = SynchedEntityData.defineId(BorneHands.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);
    private static final EntityDataAccessor<Float> CROSS = SynchedEntityData.defineId(BorneHands.class, EntityDataSerializers.FLOAT);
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
        entityData.define(CROSS, 0F);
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
            // landing, held up on the way down (leaves under them, with no gap near): they push through to the
            // ground chosen, rather than stand on top of it forever
            if (landing() && getDeltaMovement().y < -0.02 && Math.abs(getY() - lastY) < 0.01) held++;
            else held = 0;
            lastY = getY();
            noPhysics = landing() && (held > 10 || entityData.get(HURRY));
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
        if (spot == null || (tickCount % 20 == 0 && !safe(level(), spot))) {
            spot = searched++ < 3 ? reachable(safeGround(level(), position().add(0, PALMS, 0), SEARCH, 12)) : null;
            if (spot == null) {
                entityData.set(SPOT, java.util.Optional.empty());
                if (searched >= 3) {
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
            entityData.set(CROSS, (float) crossing(spot));
        }
        double across = Math.hypot(spot.getX() + 0.5 - getX(), spot.getZ() + 0.5 - getZ());
        boolean resting = across < 0.35 && getY() - spot.getY() < 0.15;
        // getting no nearer for a while (something in the way they cannot get past): set down there and then
        double left = position().distanceTo(Vec3.atBottomCenterOf(spot));
        if (left < nearest - 0.2) {
            nearest = left;
            nearer = tickCount;
        }
        // (getting no nearer: in a hurry, through whatever holds them up, still flown down to it)
        if (tickCount - Math.max(nearer, landingSince) > 60) hurry();
        // there (or, whatever kept them, long enough): set down
        if (resting || tickCount - landingSince > 400) letDown(rider);
    }

    /**
     * Landing, on the rider's side: up first if anything stands between (to the height the server
     * chose), across until right over the spot, then down onto it, easing into each and slowing as
     * the ground comes (the hands flown as always, so they go through nothing and never jump).
     */
    private void autopilot() {
        var chosen = entityData.get(SPOT);
        if (chosen.isEmpty()) {
            setDeltaMovement(getDeltaMovement().scale(0.85)); // hanging there while the server looks
            return;
        }
        BlockPos s = chosen.get();
        double sx = s.getX() + 0.5, sz = s.getZ() + 0.5, floor = s.getY(), cross = entityData.get(CROSS);
        double dx = sx - getX(), dz = sz - getZ(), across = Math.hypot(dx, dz);
        // (in a hurry: straight there, faster, through what is in the way)
        boolean hurry = entityData.get(HURRY);
        double pace = hurry ? 1.7 : 1;
        Vec3 want;
        if (!hurry && across > 0.3 && getY() < cross - 0.1) {
            want = new Vec3(0, Mth.clamp((cross - getY()) * 0.3, 0.12, 0.8), 0);
        } else if (across > 0.2) {
            double v = Mth.clamp(across * 0.2, 0.1, 1.0) * pace;
            want = new Vec3(dx / across * v, hurry ? -Mth.clamp((getY() - floor) * 0.05, 0, 0.3) : Mth.clamp((cross - getY()) * 0.15, -0.1, 0.1), dz / across * v);
        } else {
            // quick on the way down, and gentle at the last: slowing over the last couple of blocks, set down softly
            double down = Math.max(0, getY() - floor);
            double speed = down > 2 ? Mth.clamp(down * 0.2, 0.25, 1.0) * pace : Mth.lerp(down / 2, 0.05, 0.25);
            // (there: no lower, even going through things)
            want = new Vec3(dx * 0.3, down < 0.05 ? 0 : -Math.min(speed, down), dz * 0.3);
        }
        setDeltaMovement(getDeltaMovement().lerp(want, 0.22));
    }

    private int landingSince;
    /** How long, landing, they have been held up going down (by leaves, say), on the rider's side. */
    private int held;
    private double lastY;

    /**
     * Of safe places to set down, the nearest they can come straight down onto from the height they
     * cross at (in a wood, a gap in the leaves, not a floor under them that they would stop on top of);
     * the nearest of all if none.
     */
    private BlockPos reachable(java.util.List<BlockPos> places) {
        for (BlockPos p : places) {
            double cross = crossing(p);
            Vec3 above = new Vec3(p.getX() + 0.5, Math.max(cross, p.getY()), p.getZ() + 0.5);
            if (clear(above, new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5))) return p;
        }
        return places.isEmpty() ? null : places.get(0);
    }

    /** The height to cross at toward a spot: the lowest from here up at which nothing is in the way across (the hands and their rider both). */
    private double crossing(BlockPos spot) {
        Vec3 over = new Vec3(spot.getX() + 0.5, 0, spot.getZ() + 0.5);
        for (int up = 0; up <= 32; up++) {
            double y = Math.max(getY(), spot.getY() - PALMS) + up;
            if (clear(new Vec3(getX(), y, getZ()), new Vec3(over.x, y, over.z))) return y;
        }
        return getY() + 32;
    }

    /** Whether the hands (with their rider on them) pass through nothing from one place to another in a straight line. */
    private boolean clear(Vec3 from, Vec3 to) {
        double d = from.distanceTo(to);
        int n = Math.max(1, (int) Math.ceil(d / 0.5));
        for (int k = 0; k <= n; k++) {
            Vec3 at = from.lerp(to, k / (double) n);
            if (!level().noCollision(getType().getDimensions().makeBoundingBox(at).deflate(0.05))) return false;
        }
        return true;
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
