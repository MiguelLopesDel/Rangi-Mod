package io.github.miguellopesdel.rangi.launch;

import io.github.miguellopesdel.rangi.ability.LaunchMode;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.LaunchAirPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.registry.ModDamageTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Frozen air (Launch): from the moment the mode is chosen the user keeps moving air and holding
 * it frozen out of the flow of time, so it builds up on its own; V releases it as a blade down the
 * crosshair. Holding V first pulls in more air and pushes it harder (no limit), and letting go
 * releases it all. Out of time, nothing alters it: it does not slow, spread or bend, and no
 * defence or invulnerability stops it. It cuts every creature it passes and carves into whatever
 * stands in its way.
 * <pre>
 *   c = ticks in the mode since the last cut, h = ticks V was held for this one
 *   volume    V = 1 + GATHER_RATE * c + HOLD_GATHER * h      (blocks^3)
 *   mass      m = AIR_DENSITY * V                             (a block of water has mass 1)
 *   momentum  p = FORCE * c + HOLD_FORCE * h
 *   energy    E = p^2 / (2 m)                     (kept whole: nothing slows it)
 *   damage    2 + E, to every creature it passes
 *   width     w = 1.5 + 2 * cbrt(V)                (the mass sets how wide the edge is)
 *   thickness t = 0.5 + 0.5 * cbrt(E / SLICE_ENERGY) (the energy sets how thick a slice it takes)
 * </pre>
 * The blade is a crescent of frozen air: w wide, its tips trailing CURVE * w behind its middle,
 * and t thick across its flat at the middle, thinning toward the tips like an edge (see
 * {@link #halfThickness}). Nothing slows it, so it perforates: every block whose centre the
 * blade's volume sweeps over, all along its flight, is cut, hard or soft, with no friction and
 * no loss. What it leaves is a clean slit (a plane, slanted for a slanted slash), as wide and
 * as thick as the air it carries; the client draws the blade with these same measures. Only
 * unbreakable blocks such as bedrock stay, and protected Limbo regions; containers are broken
 * open, their contents spilled.
 */
public final class AirCuts {
    /** Air is about 800 times lighter than water. */
    public static final double AIR_DENSITY = 1.0 / 800.0;
    /** Air moved and held frozen per tick in the mode (blocks^3), and its push per tick. */
    public static final double GATHER_RATE = 0.5, FORCE = 0.4;
    /** Holding V works harder: more air pulled in, and pushed harder, per tick held. */
    public static final double HOLD_GATHER = 2.0, HOLD_FORCE = 1.6;
    /** Energy per block^3 of slice: sets how thick the slice grows with the energy. */
    public static final double SLICE_ENERGY = 32.0;
    /** Simulated flight speed (blocks/tick). */
    public static final double SPEED = 2.5;
    /** It stays out of time as long as anything the Launch takes: ten minutes, then it is just air. */
    public static final int LIFETIME = LaunchedObjectEntity.EFFECT_TICKS;

    /** Who is holding V to pull in more, since which game tick. */
    private static final Map<UUID, Long> GATHERING = new HashMap<>();
    /**
     * The most air that builds up in the mode (five minutes of it) and that V can pull in (a minute): past that it
     * is as full as it gets (left on for hours, a blade would grow hundreds of blocks wide and its sweep stall the server).
     */
    public static final int MAX_CHARGE = 20 * 60 * 5, MAX_HOLD = 20 * 60;
    /** Ticks each player's frozen air has been building up in the mode (see {@link #charges()}). */
    private static Map<UUID, Integer> charges;
    private static final List<Cut> CUTS = new ArrayList<>();

    /** Everything in flight or gathering dropped (the world closing). */
    public static void reset() {
        CUTS.clear();
        GATHERING.clear();
    }
    private static int fired;

    private AirCuts() {
    }

    // ------------------------------------------------------------------ physics

    public static double volume(int charge, int hold) {
        return 1.0 + GATHER_RATE * Math.max(charge, 0) + HOLD_GATHER * Math.max(hold, 0);
    }

    public static double mass(int charge, int hold) {
        return AIR_DENSITY * volume(charge, hold);
    }

    /** The push it carries (a bare minimum even released at once). */
    public static double momentum(int charge, int hold) {
        return Math.max(FORCE, FORCE * Math.max(charge, 0) + HOLD_FORCE * Math.max(hold, 0));
    }

    public static double energy(int charge, int hold) {
        double p = momentum(charge, hold);
        return p * p / (2.0 * mass(charge, hold));
    }

    /** Width of the blade (blocks). */
    public static double width(int charge, int hold) {
        return 1.5 + 2.0 * Math.cbrt(volume(charge, hold));
    }

    /** How far the crescent's tips trail behind its middle, per block of width. */
    public static final double CURVE = 0.25;

    /**
     * Half the blade's thickness at {@code u} across its edge (-1 tip, 0 middle, 1 tip): full at
     * the middle, thinning toward the tips like an edge, never under half a block (a slit).
     */
    public static double halfThickness(double u, double thickness) {
        return Math.max(0.5, thickness / 2 * Math.sqrt(Math.max(0.0, 1.0 - u * u)));
    }

    /**
     * Whether a point (relative to where the blade's middle is now: {@code d}) lies inside the
     * blade's cross-section, within {@code margin}. Returns the point's place across the edge
     * (u, -1..1), or NaN when outside. The blade cuts, and is drawn, by this.
     */
    public static double across(Vec3 d, Vec3 right, Vec3 normal, double width, double thickness, double margin) {
        double a = d.dot(right);
        if (Math.abs(a) > width / 2 + margin) {
            return Double.NaN;
        }
        double u = Mth.clamp(a / (width / 2), -1.0, 1.0);
        return Math.abs(d.dot(normal)) > halfThickness(u, thickness) + margin ? Double.NaN : u;
    }

    /** The edge's right and the normal to its flat for a slash down {@code dir}, turned {@code tilt}. */
    public static Vec3[] frame(Vec3 dir, double tilt) {
        Vec3 flat = dir.cross(new Vec3(0, 1, 0));
        flat = flat.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : flat.normalize();
        Vec3 lift = flat.cross(dir).normalize();
        Vec3 right = flat.scale(Math.cos(tilt)).add(lift.scale(Math.sin(tilt))).normalize();
        return new Vec3[]{right, dir.cross(right).normalize()};
    }

    /** How thick a slice the edge takes (blocks, across the blade's flat). */
    public static double thickness(int charge, int hold) {
        return 0.5 + 0.5 * Math.cbrt(energy(charge, hold) / SLICE_ENERGY);
    }

    /**
     * Cuts a block it meets: anything breakable goes, whatever its hardness (containers spill what
     * they hold). Returns whether it was cut. Unbreakable blocks and protected Limbo regions stay.
     */
    static boolean perforate(ServerLevel level, BlockPos pos, Entity actor, TerrainBatch batch) {
        BlockState state = batch.state(pos);
        if (state.isAir() || !state.getFluidState().isEmpty() || state.getDestroySpeed(level, pos) < 0
                || !io.github.miguellopesdel.rangi.limbo.LimboProtection.allowed(level, pos, actor)) {
            return false;
        }
        if (state.hasBlockEntity()) {
            level.destroyBlock(pos, true, actor); // a chest's contents are not lost
        } else if (!batch.remove(pos, state, actor)) {
            return false;
        }
        if (batch.particle()) {
            level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, state),
                    pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 4, 0.3, 0.3, 0.3, 0.1);
        }
        return true;
    }

    // ------------------------------------------------------------------ gathering

    /**
     * Created on first use rather than in the static initializer, so a hotswap that adds it to an
     * already-loaded class (which never re-runs static initializers) does not leave it null.
     */
    private static Map<UUID, Integer> charges() {
        if (charges == null) {
            charges = new HashMap<>();
        }
        return charges;
    }

    private static boolean inMode(ServerPlayer player) {
        return RangiPowers.can(player, RangiAbility.LAUNCH) && RangiPowers.selected(player) == RangiAbility.LAUNCH
                && RangiPowers.launchMode(player) == LaunchMode.FROZEN_AIR && player.isAlive();
    }

    /** V pressed: pull in more and push harder until it is let go. */
    public static void begin(ServerPlayer player) {
        if (GATHERING.putIfAbsent(player.getUUID(), player.level().getGameTime()) == null) {
            player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PHANTOM_FLAP,
                    SoundSource.PLAYERS, 0.8F, 0.5F);
        }
    }

    public static boolean gathering(ServerPlayer player) {
        return GATHERING.containsKey(player.getUUID());
    }

    /** Ticks the frozen air has been building up in the mode. */
    public static int charge(ServerPlayer player) {
        return charges().getOrDefault(player.getUUID(), 0);
    }

    /** Sets how long the air has been building up (tests, commands). */
    public static void setCharge(ServerPlayer player, int ticks) {
        charges().put(player.getUUID(), Math.max(0, ticks));
    }

    /** V let go: everything gathered is released as a cut. */
    public static void release(ServerPlayer player) {
        Long since = GATHERING.remove(player.getUUID());
        if (since != null && inMode(player)) {
            int hold = (int) Math.min(MAX_HOLD, player.level().getGameTime() - since);
            fire(player, charge(player), hold);
            charges().put(player.getUUID(), 0);
        }
    }

    /** Player tick: in the mode the frozen air builds up; held, more swirls in toward the hand. */
    public static void tickGatherer(ServerPlayer player) {
        if (!inMode(player)) {
            charges().remove(player.getUUID());
            GATHERING.remove(player.getUUID());
            return;
        }
        int c = charges().merge(player.getUUID(), 1, (a, b) -> Math.min(MAX_CHARGE, a + b));
        Long since = GATHERING.get(player.getUUID());
        int h = since == null ? 0 : (int) Math.min(MAX_HOLD, player.level().getGameTime() - since);
        ServerLevel level = player.serverLevel();
        Vec3 hand = hand(player);
        if (since != null || c % 6 == 0) {
            // drawn in from farther the more there is: count 0 makes the offsets a velocity
            double reach = 1.0 + Math.cbrt(volume(c, h)) * 0.5;
            int n = since != null ? 4 : 1;
            for (int i = 0; i < n; i++) {
                Vec3 off = new Vec3(level.random.nextGaussian(), level.random.nextGaussian() * 0.6, level.random.nextGaussian())
                        .normalize().scale(reach);
                Vec3 at = hand.add(off);
                Vec3 v = off.scale(since != null ? -0.12 : -0.05);
                level.sendParticles(ParticleTypes.CLOUD, at.x, at.y, at.z, 0, v.x, v.y, v.z, 1.0);
            }
        }
        if (since != null && h % 16 == 0) {
            level.playSound(null, hand.x, hand.y, hand.z, SoundEvents.PHANTOM_FLAP, SoundSource.PLAYERS, 0.5F,
                    (float) Math.min(2.0, 0.5 + h / 200.0));
        }
    }

    /** Where the blade leaves from: the user's hand. */
    public static Vec3 hand(ServerPlayer player) {
        return player.getEyePosition().add(player.getLookAngle().scale(0.7)).add(0, -0.3, 0);
    }

    public static void forget(ServerPlayer player) {
        GATHERING.remove(player.getUUID());
        charges().remove(player.getUUID());
    }

    // ------------------------------------------------------------------ the cut

    /** Releases air built up for {@code charge} ticks plus {@code hold} ticks of V, down the crosshair. */
    public static void fire(ServerPlayer player, int charge, int hold) {
        // slashes alternate: level, rising, falling
        double tilt = switch (fired++ % 3) {
            case 1 -> Math.toRadians(35);
            case 2 -> Math.toRadians(-35);
            default -> 0;
        };
        fire(player, charge, hold, tilt);
    }

    /** As above, with the slash turned {@code tilt} radians about its line (0: level). */
    public static void fire(ServerPlayer player, int charge, int hold, double tilt) {
        ServerLevel level = player.serverLevel();
        Vec3 dir = player.getLookAngle().normalize();
        Vec3 right = frame(dir, tilt)[0];
        Cut cut = new Cut(level.dimension(), player, hand(player), dir, right, charge, hold);
        CUTS.add(cut);
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LaunchAirPacket(cut.origin, dir, right, (float) cut.width, (float) cut.thickness, (float) cut.energy));
        level.playSound(null, cut.origin.x, cut.origin.y, cut.origin.z, SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.5F, 0.6F);
        level.playSound(null, cut.origin.x, cut.origin.y, cut.origin.z, SoundEvents.ENDER_DRAGON_FLAP, SoundSource.PLAYERS, 1.2F, 1.5F);
        level.playSound(null, cut.origin.x, cut.origin.y, cut.origin.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.0F, 1.8F);
    }

    /** Server tick: every blade in flight moves on, cutting. */
    public static void tick(MinecraftServer server) {
        for (Iterator<Cut> it = CUTS.iterator(); it.hasNext(); ) {
            Cut cut = it.next();
            ServerLevel level = server.getLevel(cut.dimension);
            if (level == null || cut.advance(level)) {
                it.remove();
            }
        }
    }

    /** For tests: blades still flying. */
    public static int inFlight() {
        return CUTS.size();
    }

    /** Ends every blade a player sent (tests: a blade flies for ten minutes). */
    public static void endCutsOf(ServerPlayer player) {
        CUTS.removeIf(c -> c.owner == player);
    }

    private static final class Cut {
        final ResourceKey<Level> dimension;
        final ServerPlayer owner;
        final Vec3 origin, dir, right;
        final double width, thickness, energy, momentum;
        /** Across the blade's flat (perpendicular to its edge and its flight). */
        final Vec3 normal;
        final Set<Integer> struck = new HashSet<>();
        double travelled;
        int age;

        Cut(ResourceKey<Level> dimension, ServerPlayer owner, Vec3 origin, Vec3 dir, Vec3 right, int charge, int hold) {
            this.dimension = dimension;
            this.owner = owner;
            this.origin = origin;
            this.dir = dir;
            this.right = right;
            this.width = width(charge, hold);
            this.energy = energy(charge, hold);
            this.momentum = momentum(charge, hold);
            this.thickness = thickness(charge, hold);
            this.normal = dir.cross(right).normalize();
        }

        /** Moves one tick on, cutting what it sweeps. True when it is done (its ten minutes are up). */
        boolean advance(ServerLevel level) {
            if (++age > LIFETIME) {
                Vec3 end = origin.add(dir.scale(travelled));
                level.sendParticles(ParticleTypes.CLOUD, end.x, end.y, end.z, 6, width * 0.2, 0.2, width * 0.2, 0.05);
                return true; // back into time: a gust, nothing more
            }
            double from = travelled, to = travelled + SPEED;
            if (!level.isLoaded(BlockPos.containing(origin.add(dir.scale(to))))) {
                return false; // at the edge of the loaded world: it waits there, still out of time
            }
            travelled = to;
            AABB swept = sweptBox(from, to);
            cutBlocks(level, swept, from, to);
            DamageSource source = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                    .getHolderOrThrow(ModDamageTypes.LAUNCH_STRIKE), owner, owner);
            cutCreatures(level, swept, source, from, to);
            return false;
        }

        /** The box around everything the blade sweeps this tick (its tips trail behind). */
        private AABB sweptBox(double from, double to) {
            double half = Math.max(0.5, thickness / 2);
            AABB box = null;
            for (double sAt : new double[]{from - CURVE * width, to}) {
                for (int su = -1; su <= 1; su += 2) {
                    for (int sv = -1; sv <= 1; sv += 2) {
                        Vec3 p = origin.add(dir.scale(sAt)).add(right.scale(su * width / 2)).add(normal.scale(sv * half));
                        AABB point = new AABB(p, p);
                        box = box == null ? point : box.minmax(point);
                    }
                }
            }
            return box.inflate(0.5);
        }

        /**
         * Where a point sits in the blade's frame: whether it lies inside the blade's cross-section
         * (within {@code margin}), and if so how far along the flight the blade's edge reaches it.
         * NaN when outside.
         */
        private double reach(Vec3 p, double margin) {
            Vec3 d = p.subtract(origin);
            double u = across(d, right, normal, width, thickness, margin);
            return Double.isNaN(u) ? Double.NaN : d.dot(dir) + CURVE * width * u * u; // the tips reach it later
        }

        /** Every block whose centre the blade sweeps over between {@code from} and {@code to} is cut. */
        private void cutBlocks(ServerLevel level, AABB swept, double from, double to) {
            Entity actor = owner;
            io.github.miguellopesdel.rangi.limbo.LimboProtection.push(actor);
            try (TerrainBatch batch = new TerrainBatch(level)) {
                for (BlockPos pos : BlockPos.betweenClosed(Mth.floor(swept.minX), Mth.floor(swept.minY), Mth.floor(swept.minZ),
                        Mth.floor(swept.maxX), Mth.floor(swept.maxY), Mth.floor(swept.maxZ))) {
                    double s = reach(Vec3.atCenterOf(pos), 0.0);
                    if (s > from && s <= to) {
                        perforate(level, pos, actor, batch);
                    }
                }
            } finally {
                io.github.miguellopesdel.rangi.limbo.LimboProtection.pop();
            }
        }

        /** Every creature the blade passes through this tick takes the blow, once. */
        private void cutCreatures(ServerLevel level, AABB swept, DamageSource source, double from, double to) {
            for (Entity e : level.getEntities(owner, swept.inflate(2.0), OutOfTime::strikable)) {
                Entity target = OutOfTime.owner(e);
                if (target == owner || struck.contains(target.getId())) {
                    continue;
                }
                double r = Math.max(e.getBbWidth(), e.getBbHeight()) / 2;
                double s = reach(e.getBoundingBox().getCenter(), r);
                if (Double.isNaN(s) || s + r <= from || s - r > to) {
                    continue;
                }
                struck.add(target.getId());
                OutOfTime.strike(e, source, (float) Math.min(Float.MAX_VALUE, 2.0 + energy));
                double mass = Math.max(0.3, e.getBbWidth() * e.getBbWidth() * e.getBbHeight());
                double dv = Math.min(6.0, momentum / mass);
                e.push(dir.x * dv, dir.y * dv + 0.15, dir.z * dv);
                e.hurtMarked = true;
                Vec3 c = e.getBoundingBox().getCenter();
                level.sendParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 1, 0, 0, 0, 0);
                level.playSound(null, c.x, c.y, c.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.8F, 1.6F);
            }
        }
    }
}
