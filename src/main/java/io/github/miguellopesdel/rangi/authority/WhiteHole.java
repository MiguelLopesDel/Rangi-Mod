package io.github.miguellopesdel.rangi.authority;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

/**
 * A white hole's physics: a field that drives everything out, the same law as a black hole's
 * pull turned round. Everything it does to bodies and to the ground follows from a handful of
 * equations (units: blocks, ticks; a block's mass is 1 + hardness / 2, a creature's its volume).
 * <pre>
 *   field        a(d) = min(A_MAX, G / d^2), outward          (acceleration at distance d)
 *
 *   tearing      a block comes loose when a(d) > TEAR * (1 + R)  (R its blast resistance; only
 *                where it faces open air: the ground erodes from the surface in). So soft ground
 *                goes far out (dirt ~12 blocks), stone only near (~6), obsidian and bedrock never.
 *                Torn loose, it flies out as a falling block, launched at a(d) and kept driven.
 *
 *   impacts      a flying block that is stopped by a block carries E = 1/2 m dv^2:
 *                  the block it hits breaks if E > BREAK * (1 + H)   (H that block's hardness),
 *                  and the flying block goes on, slowed: v' = sqrt(v^2 - 2 S / m);
 *                  otherwise it shatters itself if E > 1.5 * BREAK * (1 + H_own), or comes to rest.
 *                A flying block that meets a creature hurts it: DEBRIS * 1/2 m v^2.
 *
 *   bodies       driven by a(d) like everything else; slammed against a wall (or the ground)
 *                they take IMPACT * 1/2 m dv^2 (m their volume, dv the speed the wall took away).
 * </pre>
 */
public final class WhiteHole {
    public static final double G = 34.0, A_MAX = 1.6;
    /** Acceleration needed to tear a block loose, per unit of (1 + blast resistance). */
    public static final double TEAR = 0.157;
    /** Impact energy a block withstands, per unit of (1 + hardness). */
    public static final double BREAK = 0.8;
    /** Damage per unit of kinetic energy: a body slammed into a wall, a flying block striking a body. */
    public static final double IMPACT = 8.0, DEBRIS = 6.0;
    /** Blocks torn loose per pass (every other tick), nearest first. */
    private static final int TEAR_BUDGET = 48;
    /** The farthest anything can be torn loose: where the field just tears the weakest block. */
    public static final double TEAR_RADIUS = Math.sqrt(G / TEAR);

    private WhiteHole() {
    }

    // ------------------------------------------------------------------ the equations

    /** The field at distance d. */
    public static double field(double d) {
        return Math.min(A_MAX, G / Math.max(d * d, 1.0E-4));
    }

    /** Whether the field at distance d tears loose a block of this blast resistance. */
    public static boolean tears(double resistance, double d) {
        return field(d) > TEAR * (1.0 + resistance);
    }

    /** A block's mass. */
    public static double mass(BlockState state) {
        return 1.0 + Math.min(Math.max(state.getBlock().defaultDestroyTime(), 0.0F), 10.0F) / 2.0;
    }

    /** The impact energy a block of this hardness withstands. */
    public static double strength(float hardness) {
        return BREAK * (1.0 + Math.max(0.0F, hardness));
    }

    public static double kinetic(double mass, double speed) {
        return 0.5 * mass * speed * speed;
    }

    /** What a body slammed into a wall takes. */
    public static float impactDamage(double volume, double speedLost) {
        return (float) (IMPACT * kinetic(volume, speedLost));
    }

    /** What a flying block does to a body it strikes. */
    public static float debrisDamage(double mass, double speed) {
        return (float) (DEBRIS * kinetic(mass, speed));
    }

    private static double volume(Entity e) {
        return Math.max(0.1, e.getBbWidth() * e.getBbWidth() * e.getBbHeight());
    }

    // ------------------------------------------------------------------ a tick of it

    /** One tick of a white hole: the ground torn, the bodies driven, the impacts settled. */
    public static void tick(ServerLevel level, BlackHoles.Hole h, Entity actor) {
        settleImpacts(level, h);
        if (h.age % 2 == 0) {
            tear(level, h, actor);
        }
        drive(level, h);
        remember(h);
    }

    /** The ground nearest first: what the field can tear loose, and faces open air, flies. */
    static int tear(ServerLevel level, BlackHoles.Hole h, Entity actor) {
        int r = (int) Math.ceil(TEAR_RADIUS);
        BlockPos centre = BlockPos.containing(h.pos);
        List<BlockPos> loose = new ArrayList<>();
        BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
        for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-r, -r, -r), centre.offset(r, r, r))) {
            double d = Vec3.atCenterOf(pos).distanceTo(h.pos);
            if (d > TEAR_RADIUS || !level.isLoaded(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || !state.getFluidState().isEmpty() || state.hasBlockEntity() || state.getDestroySpeed(level, pos) < 0
                    || !tears(state.getBlock().getExplosionResistance(), d)) {
                continue;
            }
            boolean open = false;
            for (Direction dir : Direction.values()) {
                BlockState beside = level.getBlockState(next.setWithOffset(pos, dir));
                if (beside.isAir() || beside.canBeReplaced()) {
                    open = true;
                    break;
                }
            }
            if (open && io.github.miguellopesdel.rangi.limbo.LimboProtection.allowed(level, pos, actor)) {
                loose.add(pos.immutable());
            }
        }
        loose.sort(Comparator.comparingDouble(p -> Vec3.atCenterOf(p).distanceToSqr(h.pos)));
        int n = 0;
        for (BlockPos pos : loose) {
            if (n >= TEAR_BUDGET) {
                break;
            }
            BlockState state = level.getBlockState(pos);
            Vec3 out = Vec3.atCenterOf(pos).subtract(h.pos);
            double d = Math.max(out.length(), 0.5);
            FallingBlockEntity debris = FallingBlockEntity.fall(level, pos, state);
            debris.setDeltaMovement(out.scale(field(d) / d));
            debris.hurtMarked = true;
            h.debris.add(debris);
            n++;
        }
        if (n > 0 && h.age % 10 == 0) {
            level.playSound(null, h.pos.x, h.pos.y, h.pos.z, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 0.6F, 1.6F);
        }
        return n;
    }

    /** Everything near is driven out (the torn blocks too); a body slammed into a wall is hurt. */
    static void drive(ServerLevel level, BlackHoles.Hole h) {
        AABB area = new AABB(h.pos, h.pos).inflate(BlackHoles.PULL_RADIUS * 0.7);
        for (Entity e : level.getEntities((Entity) null, area, e -> e.isAlive() && !e.isSpectator() && !e.getUUID().equals(h.owner))) {
            if (e instanceof Player p && p.isCreative()) {
                continue;
            }
            Vec3 now = e.getDeltaMovement();
            Vec3 before = h.motion.get(e.getId());
            if (before != null && e instanceof LivingEntity living && (e.horizontalCollision || e.verticalCollision)) {
                double lost = before.length() - now.length();
                if (lost > 0.35) {
                    living.hurt(level.damageSources().flyIntoWall(), impactDamage(volume(e), lost));
                }
            }
            Vec3 away = e.getBoundingBox().getCenter().subtract(h.pos);
            double d = Math.max(away.length(), 0.5);
            Vec3 driven = now.scale(0.98).add(away.scale(field(d) / d));
            e.setDeltaMovement(driven);
            e.hurtMarked = true;
            e.fallDistance = 0.0F;
            h.motion.put(e.getId(), driven);
        }
        h.motion.keySet().removeIf(id -> level.getEntity(id) == null);
    }

    /** Flying blocks that were stopped by a block this tick, or struck a creature. */
    static void settleImpacts(ServerLevel level, BlackHoles.Hole h) {
        for (Iterator<FallingBlockEntity> it = h.debris.iterator(); it.hasNext(); ) {
            FallingBlockEntity debris = it.next();
            if (!debris.isAlive()) {
                it.remove();
                continue;
            }
            Vec3 before = h.motion.get(debris.getId());
            if (before == null) {
                continue;
            }
            strikeBodies(level, debris, before);
            if (debris.horizontalCollision || debris.verticalCollision) {
                double lost = before.length() - debris.getDeltaMovement().length();
                if (lost > 0.2 && impact(level, debris, before, lost)) {
                    it.remove();
                }
            }
        }
    }

    /** A flying block meets the creatures in its way. */
    private static void strikeBodies(ServerLevel level, FallingBlockEntity debris, Vec3 velocity) {
        double speed = velocity.length();
        if (speed < 0.3) {
            return;
        }
        double m = mass(debris.getBlockState());
        for (Entity e : level.getEntities(debris, debris.getBoundingBox().inflate(0.2), e -> e instanceof LivingEntity && e.isAlive())) {
            ((LivingEntity) e).hurt(level.damageSources().fallingBlock(debris), debrisDamage(m, speed));
        }
    }

    /**
     * A flying block stopped by a block: whichever gives way, by the impact's energy. Returns
     * true when the flying block is spent (shattered).
     */
    public static boolean impact(ServerLevel level, FallingBlockEntity debris, Vec3 velocity, double speedLost) {
        BlockState own = debris.getBlockState();
        double m = mass(own);
        double energy = kinetic(m, speedLost);
        Vec3 dir = velocity.normalize();
        BlockPos struck = BlockPos.containing(debris.getBoundingBox().getCenter().add(dir.scale(0.75)));
        BlockState target = level.getBlockState(struck);
        if (!target.isAir() && target.getFluidState().isEmpty()) {
            float hardness = target.getDestroySpeed(level, struck);
            double hold = strength(hardness);
            if (hardness >= 0 && !target.hasBlockEntity() && energy > hold
                    && io.github.miguellopesdel.rangi.limbo.LimboProtection.allowed(level, struck, debris)) {
                level.destroyBlock(struck, true, debris);
                // it goes on through, slowed by what it took to break it
                double v = velocity.length();
                double left = Math.sqrt(Math.max(0.0, v * v - 2.0 * hold / m));
                debris.setDeltaMovement(dir.scale(left));
                debris.hurtMarked = true;
                return false;
            }
        }
        if (energy > 1.5 * strength(own.getBlock().defaultDestroyTime())) {
            Vec3 c = debris.position();
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, own), c.x, c.y + 0.5, c.z, 16, 0.3, 0.3, 0.3, 0.15);
            level.playSound(null, c.x, c.y, c.z, own.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1.0F, 0.8F);
            debris.discard(); // it shatters
            return true;
        }
        return false; // it comes to rest (and lands as a block, as falling blocks do)
    }

    /** Keeps tracking the falling blocks it threw (their velocity after this tick's drive). */
    static void remember(BlackHoles.Hole h) {
        for (FallingBlockEntity debris : h.debris) {
            h.motion.put(debris.getId(), debris.getDeltaMovement());
        }
    }
}
