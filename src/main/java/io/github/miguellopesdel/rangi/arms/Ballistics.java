package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.launch.TerrainBatch;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * What the arms throw, thrown as things are: in metres (a block is one), seconds (twenty ticks) and
 * kilograms. Whatever is thrown has a mass (its blocks by what they are made of; a creature by its
 * size), is thrown with the arms' strength (beyond anything natural, even one hand; and a bigger hand,
 * which a bigger load takes, stronger still, by more than the load is heavier), so it leaves as fast as
 * that strength gives it (absurdly fast, the bigger the faster); is sent where its owner
 * aims, the fall of it allowed for; falls and is held back by the air on the way; breaks through what
 * is in its way while it has the energy for it (each block taking what it costs to break it, so it
 * slows), striking whatever lives on the way (that takes its share of its momentum); and where it
 * stops, the ground bursts by what energy it has left.
 */
public final class Ballistics {
    /** Ticks a second; the fall in blocks a tick, each tick. */
    public static final double TICK = 20, G = 9.81 / (TICK * TICK);
    /** The thrown mass and speed everything else is measured against: a block of earth, at some 400 m/s (beyond the speed of sound). */
    static final double M_REF = 1600, V_REF = 400;
    /** The slowest and fastest anything leaves the hand (m/s). */
    static final double V_MIN = 150, V_MAX = 900;
    /** What it costs to break a block (J), for each tonne a cubic metre of it and each point of its hardness (and one). */
    static final double BREAK = 0.9e6;
    /** How wide a crater opens for the energy it is opened with (its radius goes as the cube root of it). */
    static final double CRATER = 0.0194;
    /**
     * How many times its own mass of what it goes through a thrown thing pushes aside before it is worn away
     * (a thing driven through ground is spent, as it goes, by about as much of it as it moves: these arms
     * drive it some times further than that).
     */
    static final double ERODE = 6;
    /** What is left of it (of what it was thrown with) when it is all spent, and stops, bursting. */
    static final double SPENT = 0.05;
    /** The share of what it spends breaking its way that stays about it as heat and shock, to burst where it stops. */
    static final double SHOCK = 0.5;

    private Ballistics() {
    }

    // ------------------------------------------------------------------ what it is

    /** How heavy a cubic metre of a block is (tonnes), by what it is made of. */
    public static double density(BlockState state) {
        if (state.isAir()) return 0;
        if (state.getBlock() instanceof LiquidBlock) return 1.0;
        if (state.is(net.minecraft.tags.BlockTags.LEAVES)) return 0.25; // (they sound like grass, and fill their block)
        SoundType sound = state.getSoundType();
        if (sound == SoundType.METAL || sound == SoundType.ANVIL || sound == SoundType.NETHERITE_BLOCK || sound == SoundType.CHAIN) return 7.8;
        if (sound == SoundType.DEEPSLATE || sound == SoundType.DEEPSLATE_BRICKS || sound == SoundType.POLISHED_DEEPSLATE
                || sound == SoundType.DEEPSLATE_TILES || sound == SoundType.BASALT) return 2.9;
        if (sound == SoundType.STONE || sound == SoundType.NETHER_BRICKS || sound == SoundType.CALCITE || sound == SoundType.TUFF
                || sound == SoundType.DRIPSTONE_BLOCK || sound == SoundType.NETHERRACK || sound == SoundType.GILDED_BLACKSTONE) return 2.6;
        if (sound == SoundType.GLASS || sound == SoundType.AMETHYST) return 2.5;
        if (sound == SoundType.GRAVEL || sound == SoundType.SAND || sound == SoundType.ROOTED_DIRT || sound == SoundType.MUD
                || sound == SoundType.SOUL_SAND || sound == SoundType.SOUL_SOIL) return 1.7;
        if (sound == SoundType.GRASS && state.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) return 1.5;
        if (sound == SoundType.WOOD || sound == SoundType.NETHER_WOOD || sound == SoundType.BAMBOO_WOOD || sound == SoundType.CHERRY_WOOD) return 0.7;
        if (sound == SoundType.SNOW || sound == SoundType.POWDER_SNOW) return 0.3;
        if (sound == SoundType.WOOL || sound == SoundType.AZALEA_LEAVES || sound == SoundType.GRASS || sound == SoundType.CROP
                || sound == SoundType.CHERRY_LEAVES || sound == SoundType.MOSS) return 0.25;
        // anything else: by how hard it is to break
        return Math.min(4, 0.8 + Math.max(0, state.getDestroySpeed(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) * 0.4);
    }

    /** How heavy blocks are, all together (kg). */
    public static double mass(List<BlockState> blocks) {
        double tonnes = 0;
        for (BlockState s : blocks) tonnes += density(s);
        return Math.max(50, tonnes * 1000);
    }

    /** How heavy a creature is (kg): its size, of about the weight of water. */
    public static double mass(Entity creature) {
        double w = creature.getBbWidth(), h = creature.getBbHeight();
        return Math.max(5, w * w * h * 900);
    }

    /**
     * How fast something so heavy leaves the arms (m/s). Their strength is not natural: one hand throws
     * a block faster than sound, and a heavier load is taken by a bigger hand, stronger by more than the
     * load is heavier (the energy it gives goes as the mass to a power above one), so a heavier thing
     * leaves faster still.
     */
    public static double launchSpeed(double mass) {
        return Math.max(V_MIN, Math.min(V_MAX, V_REF * Math.pow(mass / M_REF, 1.0 / 12)));
    }

    /**
     * How to send something from a place to land on another, leaving at a speed (blocks a tick): the
     * flatter of the two arcs that reach it; if it cannot reach it at that speed, as far toward it as
     * it can (at the angle that throws farthest, if it is up or level; straight at it if it is below).
     */
    public static Vec3 aim(Vec3 from, Vec3 to, double speed) {
        Vec3 d = to.subtract(from);
        double flat = Math.sqrt(d.x * d.x + d.z * d.z), up = d.y, v2 = speed * speed;
        if (flat < 1e-6) return new Vec3(0, Math.signum(up) * speed, 0);
        double root = v2 * v2 - G * (G * flat * flat + 2 * up * v2);
        double angle = root >= 0 ? Math.atan((v2 - Math.sqrt(root)) / (G * flat)) : up >= 0 ? Math.PI / 4 : Math.atan2(up, flat);
        Vec3 level = new Vec3(d.x / flat, 0, d.z / flat);
        return level.scale(Math.cos(angle) * speed).add(0, Math.sin(angle) * speed, 0);
    }

    /** What a player aims at (as far as 256 blocks; where nothing is, that far along the aim). */
    public static Vec3 aimedPoint(ServerPlayer player) {
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        var hit = player.serverLevel().clip(new net.minecraft.world.level.ClipContext(eye, eye.add(look.scale(256)),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? eye.add(look.scale(256)) : hit.getLocation();
    }

    /** What it costs to break a block in the way (J): nothing for air or what any step goes through; for a liquid, a little; for what is spared, more than anything has. */
    static double resistance(ServerLevel level, ServerPlayer player, BlockPos pos, BlockState state) {
        if (state.isAir() || state.canBeReplaced() && !(state.getBlock() instanceof LiquidBlock)) return 0;
        if (state.getBlock() instanceof LiquidBlock) return BREAK * 0.1;
        float hardness = state.getDestroySpeed(level, pos);
        // what cannot be broken, and what is not broken in passing (chests and the like), stops it
        if (hardness < 0 || Legion.kept(state) || !LimboProtection.allowed(level, pos, player) || !level.mayInteract(player, pos)) return Double.POSITIVE_INFINITY;
        return BREAK * density(state) * (Math.min(hardness, 60) + 1);
    }

    /** The radius of the crater so much energy opens (blocks). */
    public static double crater(double energy) {
        return CRATER * Math.cbrt(Math.max(0, energy));
    }

    // ------------------------------------------------------------------ in flight

    /** Something in flight: where its middle is, how fast it goes (blocks a tick), how heavy and how big it is. */
    public static final class Body {
        public Vec3 pos, velocity;
        /** How heavy and big it is now (worn away as it goes through things), and how heavy it was thrown. */
        public double mass, radius, area;
        public final double start;
        /**
         * Energy it has given to what it went through lately (what it wore away, and some of what breaking its
         * way cost): it bursts with it too where it stops; it fades the further back along its way it was.
         */
        public double shock;
        /** What it has already broken, and what lives it has already struck, on its way. */
        final LongOpenHashSet broken = new LongOpenHashSet();
        final Set<Entity> struck = new HashSet<>();
        public int ticks;
        public double travelled;

        public Body(Vec3 pos, Vec3 velocity, double mass, double radius) {
            this.pos = pos;
            this.velocity = velocity;
            this.mass = mass;
            this.start = mass;
            this.radius = radius;
            this.area = Math.PI * radius * radius;
        }

        /** What it strikes with where it stops: what it still has, and what it gave to the ground lately. */
        public double impact() {
            return energy() + shock;
        }

        /** Worn away by so much (kg): smaller as it is lighter (its size as the cube root of its mass). */
        void wear(double lost) {
            double was = mass;
            mass = Math.max(1, mass - lost);
            radius *= Math.cbrt(mass / was);
            area = Math.PI * radius * radius;
        }

        /** Its energy of motion (J). */
        public double energy() {
            double v = velocity.length() * TICK;
            return 0.5 * mass * v * v;
        }

        /** Its speed (m/s). */
        public double speed() {
            return velocity.length() * TICK;
        }

        void energy(double joules, Vec3 way) {
            double v = Math.sqrt(2 * Math.max(0, joules) / mass) / TICK;
            velocity = way.normalize().scale(v);
        }
    }

    /** What happened to it this tick: the blocks it broke (to be shown breaking), and where it stopped, if it did. */
    public static final class Step {
        public final List<BlockState> broke = new ArrayList<>();
        public Vec3 stopped;
    }

    /**
     * A tick of its flight: it falls and the air holds it back; it goes on, a little at a time, breaking
     * what is in its way while it has the energy for it (and stopping where it has not, or where what
     * is in its way is not to be broken), striking what lives in its way (those `spare` names apart).
     */
    public static Step step(ServerLevel level, ServerPlayer player, Body body, Predicate<Entity> spare) {
        Step out = new Step();
        body.ticks++;
        // falling, and the air against it (its pull goes as the square of its speed, its effect as against its weight)
        body.velocity = body.velocity.add(0, -G, 0);
        double v = body.speed();
        if (v > 1e-6) {
            double drag = 0.5 * 1.2 * 1.0 * body.area * v * v / body.mass; // m/s²
            double slower = Math.max(0, v - drag / TICK) / v;
            body.velocity = body.velocity.scale(slower);
        }
        Vec3 move = body.velocity;
        // a little at a time (as much as half of itself, so nothing is jumped over and a big thing is not looked over too often)
        int pieces = Math.max(1, (int) Math.ceil(move.length() / Math.max(0.5, body.radius * 0.5)));
        Vec3 bit = move.scale(1.0 / pieces);
        // what lives anywhere along this tick's way, looked for once
        List<Entity> about = level.getEntities(player, new AABB(body.pos, body.pos.add(move)).inflate(body.radius + 0.3),
                e -> e.isAlive() && !body.struck.contains(e) && !spare.test(e));
        try (TerrainBatch batch = new TerrainBatch(level)) {
            for (int k = 0; k < pieces; k++) {
                Vec3 next = body.pos.add(bit);
                BlockPos centre = BlockPos.containing(next);
                // above or below the world there is nothing to break: it flies on (thrown into the sky, it
                // comes down again; fallen out of the world, it is gone)
                if (level.isOutsideBuildHeight(centre)) {
                    body.travelled += bit.length();
                    body.pos = next;
                    continue;
                }
                // over land not loaded, what it would go into cannot be known: it stops there
                if (!level.isLoaded(centre)) {
                    out.stopped = body.pos;
                    return out;
                }
                // what it would go into, there: broken as far as it has the energy for, front first
                List<BlockPos> inWay = new ArrayList<>();
                List<BlockState> states = new ArrayList<>();
                List<Double> costs = new ArrayList<>();
                double cost = 0, r = body.radius;
                int reach = (int) Math.ceil(r);
                for (int dx = -reach; dx <= reach && cost < Double.POSITIVE_INFINITY; dx++)
                    for (int dy = -reach; dy <= reach && cost < Double.POSITIVE_INFINITY; dy++)
                        for (int dz = -reach; dz <= reach; dz++) {
                            BlockPos p = centre.offset(dx, dy, dz);
                            if (body.broken.contains(p.asLong())) continue;
                            double cx = Math.max(p.getX(), Math.min(next.x, p.getX() + 1)) - next.x;
                            double cy = Math.max(p.getY(), Math.min(next.y, p.getY() + 1)) - next.y;
                            double cz = Math.max(p.getZ(), Math.min(next.z, p.getZ() + 1)) - next.z;
                            if (cx * cx + cy * cy + cz * cz > r * r) continue;
                            BlockState s = batch.state(p);
                            double c = resistance(level, player, p, s);
                            if (c == 0) continue;
                            cost += c;
                            inWay.add(p);
                            states.add(s);
                            costs.add(c);
                        }
                // (what it gave the ground further back fades: it bursts with what it gave near where it stops)
                body.shock *= Math.exp(-bit.length() / (6 * Math.max(0.5, body.radius)));
                double energy = body.energy();
                if (cost >= energy) {
                    // it has not the energy to break through all of it: what is nearest its front, as far as it
                    // has the energy for, and it stops there
                    Integer[] order = new Integer[inWay.size()];
                    for (int i = 0; i < order.length; i++) order[i] = i;
                    Vec3 way = body.velocity.lengthSqr() > 1e-12 ? body.velocity.normalize() : new Vec3(0, -1, 0);
                    final Vec3 here = body.pos;
                    java.util.Arrays.sort(order, java.util.Comparator.comparingDouble(i -> Vec3.atCenterOf(inWay.get(i)).subtract(here).dot(way)));
                    double paid = 0;
                    for (int i : order) {
                        double c = costs.get(i);
                        if (paid + c >= energy) break;
                        paid += c;
                        if (batch.remove(inWay.get(i), states.get(i))) out.broke.add(states.get(i));
                        body.broken.add(inWay.get(i).asLong());
                    }
                    body.shock += SHOCK * paid;
                    if (paid > 0) body.energy(energy - paid, body.velocity);
                    out.stopped = body.pos;
                    return out;
                }
                double worn = 0;
                for (int i = 0; i < inWay.size(); i++) {
                    BlockPos p = inWay.get(i);
                    if (batch.remove(p, states.get(i))) out.broke.add(states.get(i));
                    body.broken.add(p.asLong());
                    worn += density(states.get(i)) * 1000 / ERODE;
                }
                if (cost > 0) {
                    // what breaking its way cost, taken from it (and some of it left in the ground about it);
                    // and it is worn away by what it pushed aside: what was worn off, at the speed it had, goes
                    // into the ground about it too
                    double left = energy - cost, speed2 = 2 * left / body.mass;
                    double lost = Math.min(worn, body.mass - 1);
                    body.shock += SHOCK * cost + 0.5 * lost * speed2;
                    body.wear(lost);
                    body.energy(0.5 * body.mass * speed2, body.velocity);
                    // all worn away: it is spent, and bursts here with what it gave
                    if (body.mass <= body.start * SPENT) {
                        body.pos = next;
                        out.stopped = body.pos;
                        return out;
                    }
                }
                // what lives in its way: struck, and given its share of its momentum
                AABB around = new AABB(next, next).inflate(r + 0.3);
                for (Entity e : about) {
                    if (body.struck.contains(e) || !e.getBoundingBox().intersects(around)) continue;
                    body.struck.add(e);
                    strike(level, player, body, e);
                }
                body.travelled += bit.length();
                body.pos = next;
            }
        }
        return out;
    }

    /**
     * Something alive struck: as two bodies meeting and going on together, it is given the speed they go
     * on with, and is hurt by the energy that took (the heavier the thrown thing, the more of it).
     */
    static void strike(ServerLevel level, ServerPlayer player, Body body, Entity e) {
        double m = mass(e), v = body.speed();
        double together = body.mass / (body.mass + m) * v; // m/s, what both go on at
        double taken = 0.5 * m * together * together; // J put into it
        Vec3 way = body.velocity.normalize();
        e.setDeltaMovement(e.getDeltaMovement().add(way.scale(Math.min(6, together / TICK))).add(0, 0.3, 0));
        e.hurtMarked = true;
        if (e instanceof LivingEntity living) {
            living.invulnerableTime = 0;
            living.hurt(level.damageSources().playerAttack(player), (float) Math.min(2000, taken / 4000));
        }
        // and it is slowed by as much as it gave
        body.energy(body.energy() - taken, body.velocity);
    }

    /**
     * Where it stops, what is about there is struck by what energy it has left: hurt and thrown off, the
     * more the nearer. Returns how wide the ground bursts open.
     */
    public static double burst(ServerLevel level, ServerPlayer player, Vec3 at, double energy, Predicate<Entity> spare) {
        double radius = Math.max(1.5, Math.min(48, crater(energy)));
        double reach = radius * 1.6, power = Math.cbrt(energy);
        for (Entity e : level.getEntities(player, new AABB(at, at).inflate(reach), e -> e.isAlive() && !spare.test(e))) {
            double d = e.position().distanceTo(at), near = 1 - Math.min(1, d / reach);
            if (near <= 0) continue;
            if (e instanceof LivingEntity living) {
                living.invulnerableTime = 0;
                living.hurt(level.damageSources().playerAttack(player), (float) (power / 10 * near));
            }
            Vec3 away = e.position().subtract(at).normalize().add(0, 0.6, 0);
            e.setDeltaMovement(e.getDeltaMovement().add(away.scale(Math.min(4, power / 300 * near))));
            e.hurtMarked = true;
        }
        return radius;
    }

    /** How hard the ground shakes for so much energy (as the clients shake their view). */
    public static float shake(double energy) {
        return (float) Math.max(0.3, Math.min(4.0, 0.3 + Math.log10(Math.max(1, energy / 1e5)) * 0.7));
    }
}
