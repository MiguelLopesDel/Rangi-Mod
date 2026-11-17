package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.launch.TerrainBatch;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.UprootMovePacket;
import io.github.miguellopesdel.rangi.network.UprootPiecePacket;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Clearable;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Tearing up a piece of the world, the eighth technique of the arms: a block, a set of them (all of
 * one kind that touch), or a whole structure (everything built or grown that hangs together, or a
 * lump of the ground where nothing is built), chosen by what its owner looks at. As many hands as
 * it takes come out of the air round it and take it by its lower edges; the ground cracks and
 * shakes, it is torn out and lifted up before its owner, the earth still falling from it, whatever
 * stood on it carried along. Then it is set down where its owner looks (turned as they turn it),
 * hurled like a ball (and where it lands the ground bursts open), crushed in the hands into what
 * it drops, driven down into the ground, or put back where it was.
 */
public final class Uproot {
    public enum Scope { BLOCK, SET, STRUCTURE, MOUNTAIN }
    public enum Fate { PLACE, HURL, CRUSH, SLAM, RETURN }
    private enum Stage { REACH, TEAR, RISE, HOLD, CARRY, LOWER, WIND, FLY, SQUEEZE, RAISE, DROP, DONE }

    /** The most blocks one piece is; how far a set or a structure is followed from where it is taken. */
    public static final int MOST = 16384, SPAN = 48, HEIGHT = 64;
    private static final int GROW = 12, HOLD_MAX = 20 * 60 * 5;

    private static final class Piece {
        /** The world it was taken from (put back there, whatever world its owner is in by then). */
        ServerLevel world;
        final List<BlockState> states = new ArrayList<>();
        final List<BlockPos> local = new ArrayList<>();
        final Map<Integer, CompoundTag> tags = new HashMap<>();
        BlockPos origin;
        int minX, minY, minZ, maxX, maxY, maxZ;
        double radius;
        /** The world point the bottom middle of its origin block is at; its turning; its size. */
        Vec3 pos, velocity = Vec3.ZERO;
        double yaw, pitch, roll, scale = 1, spin;
        Vec3 spinAxis = new Vec3(1, 0, 0);
        int turns;
        Stage stage = Stage.REACH;
        Fate fate = Fate.PLACE;
        int timer;
        /** When it was taken, and when its hands let go (they fade then; the piece may still fly on). */
        long born, handsGone = -1;
        Vec3 target, start;
        double travelled;
        float kick;
        /** Whether its hands have let go of it (they are drawn by the clients, about it, where it is). */
        boolean released;
        /** How far out along the aim it is held, once its owner has wheeled it (else by its size). */
        double ahead = Double.NaN;
        final List<Entity> riders = new ArrayList<>();
        /** In flight (thrown, or driven down): it as a body moving as bodies do. */
        Ballistics.Body body;
        final List<Vec3> riderAt = new ArrayList<>();
        /** The blocks it will be torn from, while the hands are still coming (world positions). */
        List<BlockPos> chosen;
        /**
         * A whole mountain, if that is what was taken: then `states` and `local` hold only a few of its blocks
         * (for its dust and crumbs), and it is torn out, flown and broken as a whole, never block by block.
         */
        Mountain mountain;
        /** A mountain's blocks as they are torn out, kind by kind; and whether all of it is out yet. */
        java.util.Map<BlockState, java.util.concurrent.atomic.LongAdder> tally;
        java.util.function.BooleanSupplier carved;
        /** A mountain taken as a box its owner marked: nothing above its top is taken (MAX_VALUE: up to the sky). */
        int ceiling = Integer.MAX_VALUE;
        /** Being crushed: which way ({@link Crush}), the order its blocks break in, and how many have so far. */
        int crush = -1, crushed;
        int[] order;
        /** Once its owner's hands have let go of it: the key it is told apart by (0: its owner's own, while held). */
        int key;
        /** How long its crushing takes; how long a crushed mountain has waited, about to burst, on its last blocks to be out. */
        int crushTicks = Crush.TICKS, waited;

    }

    private static final Map<UUID, Piece> PIECES = new HashMap<>();
    /** The way each owner's arms last crushed something. */
    private static final Map<UUID, Integer> LAST_CRUSH = new HashMap<>();
    private static boolean listening;

    private Uproot() {
    }

    public static void listen() {
        if (listening) return;
        listening = true;
        MinecraftForge.EVENT_BUS.register(Uproot.class);
    }

    public static int key(int owner) {
        return HandKeys.of(owner, HandKeys.UPROOT);
    }

    public static boolean holding(ServerPlayer player) {
        Piece p = PIECES.get(player.getUUID());
        return p != null && canExecuteFate(p.stage.ordinal(), p.released);
    }

    /** Whether its owner's hands are on a piece at all (taking it up, holding it, doing with it what was chosen). */
    public static boolean busy(ServerPlayer player) {
        Piece p = PIECES.get(player.getUUID());
        return p != null && !p.released;
    }

    /** How much each owner's arms take next (as their client last said; a block until it says). */
    private static final Map<UUID, Scope> SCOPES = new HashMap<>();

    public static Scope scope(ServerPlayer player) {
        return SCOPES.getOrDefault(player.getUUID(), Scope.BLOCK);
    }

    /** From the client (R): how much is taken next. */
    public static void chooseScope(ServerPlayer player, int scope) {
        if (scope < 0 || scope >= Scope.values().length) return;
        SCOPES.put(player.getUUID(), Scope.values()[scope]);
    }

    // ------------------------------------------------------------------ what is taken

    /** Whether a block could be taken at all (anything but air, a liquid, or the heart of a living tree; bedrock and the like too). */
    static boolean takeable(BlockGetter level, BlockPos pos, BlockState state) {
        return takeable(level, pos, state, true);
    }

    /** The same, unbreakable blocks only if `unbreakable` (they are taken only when aimed at, not along with something else). */
    static boolean takeable(BlockGetter level, BlockPos pos, BlockState state, boolean unbreakable) {
        if (state.isAir() || state.getBlock() instanceof LiquidBlock) return false;
        if (!unbreakable && state.getDestroySpeed(level, pos) < 0) return false;
        var heart = io.github.miguellopesdel.rangi.registry.ModFlora.ANCESTRAL_HEART;
        return !(heart.isPresent() && state.is(heart.get()));
    }

    /**
     * What is taken at a block, by how much: the block; every block of its kind that touches it; or
     * the structure it is part of (everything built or grown that hangs together), or, if it is the
     * ground itself, a lump of the ground about it. The same on the server and on its owner's client
     * (where it is outlined before it is taken). The nearest first, so many at most.
     */
    public static List<BlockPos> select(BlockGetter level, BlockPos at, Scope scope, int most) {
        List<BlockPos> out = new ArrayList<>();
        BlockState first = level.getBlockState(at);
        if (!takeable(level, at, first)) return out;
        if (scope == Scope.BLOCK) {
            out.add(at.immutable());
            return out;
        }
        // what cannot be broken goes only when it is what is aimed at (a set of bedrock is all bedrock);
        // along with a structure or a lump of ground, it is left where it is
        boolean unbreakable = first.getDestroySpeed(level, at) < 0;
        boolean lump = scope == Scope.STRUCTURE && !Legion.built(first);
        if (lump) { // a round lump of the ground, deeper than it is wide
            int r = 4;
            for (int dy = -r - 2; dy <= r; dy++)
                for (int dx = -r; dx <= r; dx++)
                    for (int dz = -r; dz <= r; dz++) {
                        if (dx * dx + dz * dz + (dy < 0 ? dy * dy * 0.6 : dy * dy * 1.6) > r * r + 1) continue;
                        BlockPos p = at.offset(dx, dy, dz);
                        if (takeable(level, p, level.getBlockState(p), unbreakable)) out.add(p);
                    }
            out.sort(java.util.Comparator.comparingDouble(p -> p.distSqr(at)));
            return out.size() > most ? new ArrayList<>(out.subList(0, most)) : out;
        }
        LongOpenHashSet seen = new LongOpenHashSet();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(at.immutable());
        seen.add(at.asLong());
        boolean structure = scope == Scope.STRUCTURE;
        while (!queue.isEmpty() && out.size() < most) {
            BlockPos p = queue.poll();
            BlockState s = level.getBlockState(p);
            boolean ok = structure ? Legion.built(s) && takeable(level, p, s, unbreakable) : s.getBlock() == first.getBlock();
            if (!ok) continue;
            out.add(p);
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        // a set goes by the faces; a structure by edges and corners too
                        if (!structure && Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != 1) continue;
                        BlockPos n = p.offset(dx, dy, dz);
                        if (Math.abs(n.getX() - at.getX()) > SPAN || Math.abs(n.getZ() - at.getZ()) > SPAN
                                || Math.abs(n.getY() - at.getY()) > HEIGHT) continue;
                        if (seen.add(n.asLong())) queue.add(n);
                    }
        }
        return out;
    }

    /** Whether its owner could break a block there themselves. */
    private static boolean mayBreak(ServerLevel level, ServerPlayer player, BlockPos pos, BlockState state) {
        if (!level.mayInteract(player, pos) || player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer())) return false;
        if (!LimboProtection.allowed(level, pos, player)) return false;
        return !MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, player));
    }

    // ------------------------------------------------------------------ bidding

    /** V: take what is looked at; holding something, do with it what was chosen. */
    public static void use(ServerPlayer player) {
        listen();
        Piece piece = PIECES.get(player.getUUID());
        if (piece != null && piece.stage != Stage.DONE) {
            if (piece.stage == Stage.HOLD) perform(player, piece, piece.fate);
            return;
        }
        if (piece != null) PIECES.remove(player.getUUID());
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        var hit = io.github.miguellopesdel.rangi.ability.Targeting.clip(level, new ClipContext(eye, eye.add(player.getLookAngle().scale(128)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK) {
            player.displayClientMessage(Component.translatable("rangi.uproot.nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        Scope scope = scope(player);
        if (scope == Scope.MOUNTAIN) {
            takeMountain(player, level, ((net.minecraft.world.phys.BlockHitResult) hit).getBlockPos());
            return;
        }
        List<BlockPos> found = select(level, hit.getBlockPos(), scope, MOST);
        // never what its owner stands in or on
        AABB body = player.getBoundingBox().expandTowards(0, -0.6, 0);
        List<BlockPos> chosen = new ArrayList<>(found.size());
        LimboProtection.push(player);
        try {
            for (BlockPos p : found) {
                if (body.intersects(new AABB(p))) continue;
                if (mayBreak(level, player, p, level.getBlockState(p))) chosen.add(p);
            }
        } finally {
            LimboProtection.pop();
        }
        if (chosen.isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.uproot.nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        piece = new Piece();
        piece.born = level.getGameTime();
        piece.chosen = chosen;
        piece.fate = Fate.PLACE;
        layOut(piece, chosen, level);
        piece.stage = Stage.REACH;
        piece.timer = 14;
        piece.world = level;
        PIECES.put(player.getUUID(), piece);
        // what it is, before it is torn out: the hands come to it there (it is drawn only once out)
        List<BlockState> states = new ArrayList<>(chosen.size());
        List<BlockPos> local = new ArrayList<>(chosen.size());
        for (BlockPos c : chosen) {
            states.add(level.getBlockState(c));
            local.add(c.subtract(piece.origin));
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), UprootPiecePacket.of(player.getId(), piece.origin, states, local));
        level.playSound(null, hit.getBlockPos(), SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 1.6F, 0.7F);
    }

    /**
     * A whole mountain taken, from just above the bedrock to its top: found as the clients will find it, laid
     * out by its bounds, a few of its blocks kept for its dust, and the clients told where it was taken.
     */
    private static void takeMountain(ServerPlayer player, ServerLevel level, BlockPos at) {
        takeMountain(player, level, Mountain.find(level, at), at, Integer.MAX_VALUE);
    }

    /** The largest a marked box may be across (as far as a mountain's columns are kept about its middle), and how far off. */
    public static final int BOX_SPAN = 2 * Mountain.REACH, BOX_REACH = 256;

    /**
     * What its owner marked with the two small hands: everything in the box between the two corners, column by
     * column from its bottom up to its top (or the ground's top, if lower), taken as a mountain is; nothing above it.
     */
    public static void takeBox(ServerPlayer player, BlockPos a, BlockPos b) {
        ServerLevel level = player.serverLevel();
        Piece old = PIECES.get(player.getUUID());
        if (old != null && old.stage != Stage.DONE) return;
        int minX = Math.min(a.getX(), b.getX()), maxX = Math.max(a.getX(), b.getX());
        int minZ = Math.min(a.getZ(), b.getZ()), maxZ = Math.max(a.getZ(), b.getZ());
        int minY = Math.max(level.getMinBuildHeight() + 1, Math.min(a.getY(), b.getY())), maxY = Math.min(level.getMaxBuildHeight() - 1, Math.max(a.getY(), b.getY()));
        Vec3 middle = new Vec3((minX + maxX) * 0.5, (minY + maxY) * 0.5, (minZ + maxZ) * 0.5);
        if (maxX - minX >= BOX_SPAN || maxZ - minZ >= BOX_SPAN || middle.distanceTo(player.position()) > BOX_REACH || minY > maxY) {
            player.displayClientMessage(Component.translatable("rangi.uproot.box_too_big").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        it.unimi.dsi.fastutil.ints.IntArrayList columns = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (int x = minX; x <= maxX; x++)
            for (int z = minZ; z <= maxZ; z++) {
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                // (from the box's bottom up to its top, or as high as the ground there goes, if less)
                int top = Math.min(maxY, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z) - 1);
                if (top < minY) continue;
                columns.add(x);
                columns.add(z);
                columns.add(minY);
                columns.add(top);
            }
        int ox = (minX + maxX) >> 1, oz = (minZ + maxZ) >> 1;
        takeMountain(player, level, Mountain.of(ox, oz, columns.toIntArray()), new BlockPos(ox, maxY, oz), maxY);
    }

    private static void takeMountain(ServerPlayer player, ServerLevel level, Mountain m, BlockPos at, int ceiling) {
        if (m.empty()) {
            player.displayClientMessage(Component.translatable("rangi.uproot.nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        Piece piece = new Piece();
        piece.mountain = m;
        piece.ceiling = ceiling;
        piece.born = level.getGameTime();
        piece.fate = Fate.HURL;
        piece.origin = m.origin();
        piece.minX = m.minX - piece.origin.getX(); piece.maxX = m.maxX - piece.origin.getX();
        piece.minY = 0; piece.maxY = m.top - m.base;
        piece.minZ = m.minZ - piece.origin.getZ(); piece.maxZ = m.maxZ - piece.origin.getZ();
        double hx = (piece.maxX - piece.minX + 1) * 0.5, hy = (piece.maxY + 1) * 0.5, hz = (piece.maxZ - piece.minZ + 1) * 0.5;
        piece.radius = Math.sqrt(hx * hx + hy * hy + hz * hz);
        piece.pos = Vec3.atBottomCenterOf(piece.origin);
        piece.start = piece.pos;
        // a few of it, all over it (its top, where it cracks as the hands take it; and some of what it is made of)
        int[] columns = m.columnList();
        int count = columns.length / 4, step = Math.max(1, count / 160);
        piece.chosen = new ArrayList<>();
        for (int i = 0; i < count; i += step) {
            int x = columns[i * 4], z = columns[i * 4 + 1], lo = columns[i * 4 + 2], hi = columns[i * 4 + 3];
            BlockPos top = new BlockPos(x, hi, z);
            piece.chosen.add(top);
            for (int y : new int[]{hi, lo + (hi - lo) / 2, lo}) {
                BlockState s = level.getBlockState(new BlockPos(x, y, z));
                if (s.isAir() || s.getBlock() instanceof LiquidBlock) continue;
                piece.states.add(s);
                piece.local.add(new BlockPos(x, y, z).subtract(piece.origin));
            }
        }
        if (piece.states.isEmpty()) piece.states.add(Blocks.STONE.defaultBlockState());
        if (piece.local.isEmpty()) piece.local.add(BlockPos.ZERO);
        piece.stage = Stage.REACH;
        // (time for the clients to copy what they will draw of it before it is torn out of their world)
        piece.timer = 40;
        piece.world = level;
        PIECES.put(player.getUUID(), piece);
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new io.github.miguellopesdel.rangi.network.UprootMountainPacket(player.getId(), at.immutable(), columns));
        level.playSound(null, at, SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 4.0F, 0.4F);
        level.playSound(null, at, SoundEvents.WITHER_SPAWN, SoundSource.PLAYERS, 2.0F, 0.5F);
    }

    /** Tearing a whole mountain out: everything above the bedrock in its columns taken out, opening from its middle. */
    private static void tearMountain(ServerLevel level, ServerPlayer player, Piece p) {
        Mountain m = p.mountain;
        BlockPos centre = new BlockPos((m.minX + m.maxX) >> 1, m.base, (m.minZ + m.maxZ) >> 1);
        int reach = (int) Math.ceil(Math.hypot((m.maxX - m.minX) * 0.5, (m.maxZ - m.minZ) * 0.5)) + 2;
        p.tally = new java.util.concurrent.ConcurrentHashMap<>();
        p.carved = io.github.miguellopesdel.rangi.firmament.CraterCarver.startColumns(level, centre, reach, 30, (x, z) -> {
            int low = m.low(x, z);
            return low == Integer.MIN_VALUE ? Integer.MIN_VALUE : low - 1;
        }, p.tally, p.ceiling);
        for (int n = 0; n < 128; n++) level.destroyBlockProgress(-1000 - n - (p.origin.hashCode() & 0xffff) * 128, p.origin, -1);
        // the ground gives all over it at once: earth and dust bursting up along it, and the shock of it
        if (p.chosen != null)
            for (BlockPos top : p.chosen) {
                BlockState s = level.getBlockState(top);
                if (s.isAir()) s = p.states.get(level.random.nextInt(p.states.size()));
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), top.getX() + 0.5, top.getY() + 1, top.getZ() + 0.5, 24, 3, 2, 3, 0.6);
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, top.getX() + 0.5, top.getY() + 1, top.getZ() + 0.5, 3, 3, 1, 3, 0.03);
            }
        ring(level, Vec3.atBottomCenterOf(centre), reach, p.states.get(0), 200);
        p.chosen = null;
        level.playSound(null, p.origin, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 6.0F, 0.3F);
        level.playSound(null, p.origin, SoundEvents.WARDEN_DIG, SoundSource.PLAYERS, 6.0F, 0.4F);
        level.playSound(null, p.origin, SoundEvents.ENDER_DRAGON_GROWL, SoundSource.PLAYERS, 4.0F, 0.4F);
        p.kick = 4.0F;
    }

    /**
     * A thrown mountain in flight: too big to break its way through anything block by block, it flies as a
     * body falls (it is far too heavy for the air to slow), turning over, until its underside meets the
     * ground under it (or it leaves the world that is loaded), and there it strikes all at once.
     */
    private static void flyMountain(ServerLevel level, ServerPlayer player, Piece p, long now) {
        p.velocity = p.velocity.add(0, -Ballistics.G, 0);
        p.pos = p.pos.add(p.velocity);
        p.travelled += p.velocity.length();
        p.pitch += p.spin;
        Vec3 middle = middle(p);
        double below = Math.min(p.radius, (p.maxY + 1) * 0.5) * 0.7, reach = Math.min(p.radius, Math.max(p.maxX - p.minX, p.maxZ - p.minZ) * 0.5) * 0.6;
        // struck only when its underside meets the ground under it (over land not loaded, the ground as the
        // world would make it there): thrown up into the sky, it comes down again before it strikes anything
        boolean struck = false;
        // (nothing struck before it is well away from the hands: as far as it is big)
        if (p.travelled > p.radius && middle.y - below <= level.getMaxBuildHeight())
            for (int i = 0; i < 9 && !struck; i++) {
                double a = i * Math.PI * 2 / 8, r = i == 8 ? 0 : reach;
                int x = (int) Math.floor(middle.x + Math.cos(a) * r), z = (int) Math.floor(middle.z + Math.sin(a) * r);
                if (middle.y - below <= groundAt(level, x, z)) struck = true;
            }
        if (now % 4 == 0) level.playSound(null, BlockPos.containing(middle), SoundEvents.ELYTRA_FLYING, SoundSource.PLAYERS, 6.0F, 0.5F);
        // its wake: dust and earth streaming off it, the air behind it torn into cloud
        Vec3 back = p.velocity.lengthSqr() > 1e-6 ? p.velocity.normalize().scale(-p.radius * 0.5) : Vec3.ZERO;
        for (int i = 0; i < 6; i++) {
            Vec3 w = middle.add(back.scale(0.5 + i * 0.3));
            double spread = p.radius * 0.35;
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, w.x, w.y, w.z, 6, spread, spread, spread, 0.02);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, p.states.get(level.random.nextInt(p.states.size()))), w.x, w.y, w.z, 10, spread, spread, spread, 0.3);
        }
        if (struck) smashMountain(level, player, p, middle, now);
        // (fallen out of the world, or flying on and on for twenty minutes: gone, and nothing struck)
        else if (++p.timer > 24000 || middle.y < level.getMinBuildHeight() - 64) vanish(player, p, now);
    }

    /**
     * Where its owner aims a mountain: what they look at, but not what is left of the mountain itself where it
     * stood (its blocks go out of the world a few at a time, after it is taken): looked past, on to what is beyond.
     */
    private static Vec3 aimedPast(ServerPlayer player, Mountain m) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle(), end = eye.add(look.scale(256));
        Vec3 from = eye;
        for (int i = 0; i < 16; i++) {
            var hit = io.github.miguellopesdel.rangi.ability.Targeting.clip(level, new net.minecraft.world.level.ClipContext(from, end,
                    net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, player));
            // (a miss stops at the end of the aim, or where the loaded world ends)
            if (hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS) return hit.getLocation();
            Vec3 at = hit.getLocation();
            boolean own = at.x >= m.minX - 1 && at.x <= m.maxX + 2 && at.z >= m.minZ - 1 && at.z <= m.maxZ + 2 && at.y >= m.base;
            if (!own) return at;
            from = at.add(look.scale(1.0));
        }
        return end;
    }

    /** How high the ground is at a column: as it is, where it is loaded; as the world would make it, where it is not. */
    private static int groundAt(ServerLevel level, int x, int z) {
        if (level.hasChunk(x >> 4, z >> 4)) return level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
        return level.getChunkSource().getGenerator().getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG,
                level, level.getChunkSource().randomState());
    }

    /** It is gone without striking anything (out of the world, or never come down): its blocks no longer drawn. */
    private static void vanish(ServerPlayer player, Piece p, long now) {
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), UprootPiecePacket.gone(key(player, p)));
        p.stage = Stage.DONE;
        if (p.handsGone < 0) p.handsGone = now;
        p.released = true;
    }

    /**
     * A mountain strikes: with all it was thrown with (tens of millions of tonnes at the arms' speed: megatons),
     * the ground opens far about (as wide as the cube root of that energy has it, a crater some hundreds of
     * blocks across, dug as the falling stars' are, a few chunks a tick), whatever lives within reach of the
     * blast is struck and flung, and it is gone.
     */
    private static void smashMountain(ServerLevel level, ServerPlayer player, Piece p, Vec3 at, long now) {
        double v = p.velocity.length() * Ballistics.TICK, energy = 0.5 * p.mountain.mass * v * v;
        // as wide as a crater is for a striker so big arriving so fast (its volume: its weight at two tonnes a cubic metre)
        int radius = (int) Mth.clamp(io.github.miguellopesdel.rangi.impact.ImpactPhysics.craterRadius(p.mountain.mass / 2000.0, v), 16, 4096);
        // the bowl laid from the level of the land about where it struck, not from where it struck (striking
        // a hillside, a crater from there would only shave what stands above it, and leave the rest standing)
        int struck = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(at.x), (int) Math.floor(at.z));
        it.unimi.dsi.fastutil.ints.IntArrayList land = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (int dx = -radius; dx <= radius; dx += 16)
            for (int dz = -radius; dz <= radius; dz += 16) {
                if (dx * dx + dz * dz > radius * radius) continue;
                int x = (int) Math.floor(at.x) + dx, z = (int) Math.floor(at.z) + dz;
                if (level.hasChunk(x >> 4, z >> 4)) land.add(level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z));
            }
        int level0 = struck;
        if (!land.isEmpty()) {
            int[] heights = land.toIntArray();
            java.util.Arrays.sort(heights);
            level0 = Math.min(struck, heights[heights.length / 5]);
        }
        BlockPos centre = BlockPos.containing(at.x, level0, at.z);
        shock(level, new Vec3(at.x, struck, at.z), radius, p.states);
        // (opening as fast as a crater that wide forms: seconds, not at once)
        io.github.miguellopesdel.rangi.firmament.CraterCarver.startImpact(level, centre, radius, io.github.miguellopesdel.rangi.impact.ImpactPhysics.formationTicks(radius));
        // the blast: out at the speed of sound, striking, throwing and breaking what is frail as it goes; what is
        // seen, felt and heard of it each client works out (the boom heard only when the air gets there)
        io.github.miguellopesdel.rangi.impact.Impacts.begin(level, new Vec3(at.x, struck, at.z), energy, radius, p.states, player);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y, at.z, 24, radius * 0.3, 8, radius * 0.3, 0);
        for (int i = 0; i < 60; i++) {
            BlockState s = p.states.get(level.random.nextInt(p.states.size()));
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), at.x, at.y + 2, at.z, 40, radius * 0.3, 10, radius * 0.3, 1.5);
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), UprootPiecePacket.gone(key(player, p)));
        p.pos = at;
        p.kick = 4.0F;
        p.stage = Stage.DONE;
        if (p.handsGone < 0) p.handsGone = now;
        p.released = true;
    }

    /**
     * The sight of a thrown mass striking the ground, made by the clients themselves: earth thrown up, a wave
     * of dust racing out as wide as the blast, a column of dust over it (rock striking: no fire).
     */
    private static void shock(ServerLevel level, Vec3 at, float radius, List<BlockState> made) {
        int[] states = new int[Math.min(16, made.size())];
        for (int i = 0; i < states.length; i++) states[i] = Block.getId(made.get(level.random.nextInt(made.size())));
        RangiNetwork.CHANNEL.send(PacketDistributor.DIMENSION.with(level::dimension),
                new io.github.miguellopesdel.rangi.network.UprootImpactPacket(at, radius, states));
    }

    /** A burst of air and dust thrown out in a ring about a point, as wide as so much. */
    private static void ring(ServerLevel level, Vec3 at, double wide, BlockState dust, int count) {
        for (int i = 0; i < count; i++) {
            double a = i * Math.PI * 2 / count, r = wide * (0.6 + level.random.nextDouble() * 0.5);
            double x = at.x + Math.cos(a) * r, z = at.z + Math.sin(a) * r;
            level.sendParticles(ParticleTypes.CLOUD, x, at.y, z, 3, 0.5, 0.5, 0.5, 0.15);
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, at.y, z, 2, 1.0, 0.5, 1.0, 0.02);
            if (dust != null) level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, dust), x, at.y, z, 6, 1.0, 0.5, 1.0, 0.4);
        }
    }

    /** B: the next fate. */
    public static void cycle(ServerPlayer player) {
        Piece p = PIECES.get(player.getUUID());
        // (chosen ahead while it is still being taken up, as well as once it is held)
        if (p == null || !canChooseFate(p.stage.ordinal(), p.released)) return;
        p.fate = Fate.values()[(p.fate.ordinal() + 1) % Fate.values().length];
        player.displayClientMessage(Component.translatable("rangi.uproot.chosen", name(p.fate)).withStyle(ChatFormatting.DARK_PURPLE), true);
    }

    /** A fate may be prepared during extraction, but execution still requires HOLD. */
    public static boolean canChooseFate(int stage, boolean released) {
        return !released && stage >= Stage.REACH.ordinal() && stage <= Stage.HOLD.ordinal();
    }
    public static boolean canExecuteFate(int stage, boolean released) {
        return !released && stage == Stage.HOLD.ordinal();
    }
    public static boolean selectable(ServerPlayer player) {
        Piece p = PIECES.get(player.getUUID());
        return p != null && canChooseFate(p.stage.ordinal(), p.released);
    }

    /** Stable identity for rejecting commands recorded for a different piece. */
    public static Object voiceContext(ServerPlayer player) { return PIECES.get(player.getUUID()); }

    /** Select without executing, unlike the wheel's immediate action. */
    public static boolean selectFate(ServerPlayer player, int fate) {
        Piece p = PIECES.get(player.getUUID());
        if (p == null || !canChooseFate(p.stage.ordinal(), p.released) || fate < 0 || fate >= Fate.values().length) return false;
        p.fate = Fate.values()[fate];
        return true;
    }

    /** From the wheel: that fate, at once. */
    public static void choose(ServerPlayer player, int fate) {
        Piece p = PIECES.get(player.getUUID());
        if (p == null || fate < 0 || fate >= Fate.values().length) return;
        p.fate = Fate.values()[fate];
        if (p.stage == Stage.HOLD) perform(player, p, p.fate);
    }

    /** R, holding something: turned a quarter round (how it will be set down). */
    public static void turn(ServerPlayer player) {
        Piece p = PIECES.get(player.getUUID());
        if (p == null || p.stage == Stage.DONE) return;
        p.turns = (p.turns + 1) & 3;
        player.serverLevel().playSound(null, BlockPos.containing(p.pos), SoundEvents.GRINDSTONE_USE, SoundSource.PLAYERS, 0.7F, 0.6F);
    }

    private static Component name(Fate fate) {
        return Component.translatable("rangi.uproot." + fate.name().toLowerCase(Locale.ROOT));
    }

    public static void dismiss(ServerPlayer player) {
        dropLoose(player);
        Piece p = PIECES.remove(player.getUUID());
        if (p == null) return;
        // (in the world it was taken from, not the one its owner may have gone on to)
        ServerLevel from = p.world != null ? p.world : player.serverLevel();
        // a mountain torn out and not yet thrown (held, being squeezed, drawn back) gives all it was, straight into its
        // owner's inventory (they are going); half crushed, the rest of a piece goes to what it drops (what broke
        // already is not made whole again)
        if (p.mountain != null && p.tally != null && p.stage != Stage.FLY && p.stage != Stage.DONE) {
            yieldMountain(from, player, p.tally, player.position(), p.carved, true);
            p.tally = null;
        } else if (p.stage == Stage.SQUEEZE) {
            if (p.mountain == null && p.order != null) crumble(from, player, p, p.order.length);
        }
        // what is still held is not lost: it is put back where it came from
        else if (p.mountain == null && p.stage.ordinal() >= Stage.RISE.ordinal() && !p.states.isEmpty() && p.stage != Stage.FLY && p.stage != Stage.DONE) {
            place(from, player, p, p.origin, 0);
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), UprootPiecePacket.gone(key(player, p)));
        p.released = true;
        p.handsGone = player.level().getGameTime() - GROW - 1;
        sync(player, p, player.level().getGameTime());
    }

    // ------------------------------------------------------------------ the piece and its hands

    /** Its blocks about its origin (the middle of its bottom), its bounds, and where hands take it. */
    private static void layOut(Piece piece, List<BlockPos> blocks, ServerLevel level) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos p : blocks) {
            minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
            minY = Math.min(minY, p.getY()); maxY = Math.max(maxY, p.getY());
            minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
        }
        piece.origin = new BlockPos((minX + maxX) >> 1, minY, (minZ + maxZ) >> 1);
        piece.minX = minX - piece.origin.getX(); piece.maxX = maxX - piece.origin.getX();
        piece.minY = 0; piece.maxY = maxY - minY;
        piece.minZ = minZ - piece.origin.getZ(); piece.maxZ = maxZ - piece.origin.getZ();
        double hx = (maxX - minX + 1) * 0.5, hy = (maxY - minY + 1) * 0.5, hz = (maxZ - minZ + 1) * 0.5;
        piece.radius = Math.sqrt(hx * hx + hy * hy + hz * hz);
        piece.pos = Vec3.atBottomCenterOf(piece.origin);
        piece.start = piece.pos;
    }

    private static Vec3 rotX(Vec3 v, double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new Vec3(v.x, v.y * c - v.z * s, v.y * s + v.z * c);
    }

    private static Vec3 rotY(Vec3 v, double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new Vec3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c);
    }

    private static Vec3 rotZ(Vec3 v, double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new Vec3(v.x * c - v.y * s, v.x * s + v.y * c, v.z);
    }

    /** A point given about the piece's pivot, where it is in the world now (turned with it, and scaled, if asked). */
    private static Vec3 world(Piece p, Vec3 local, boolean turned) {
        Vec3 v = local.scale(p.scale);
        if (turned) v = rotY(rotX(rotZ(v, p.roll), p.pitch), p.yaw);
        else v = rotY(v, p.yaw);
        return p.pos.add(v);
    }

    /** The block a local block lands on, set down at a place turned so many quarters. */
    static BlockPos landing(BlockPos target, BlockPos local, int turns) {
        int x = local.getX(), z = local.getZ();
        for (int i = 0; i < turns; i++) { int t = x; x = z; z = -t; }
        return target.offset(x, local.getY(), z);
    }

    // ------------------------------------------------------------------ doing it

    private static void perform(ServerPlayer player, Piece p, Fate fate) {
        // a mountain is thrown, or crushed whole by hands as great as it (see squeezeMountain): nothing else
        if (p.mountain != null && fate != Fate.CRUSH) fate = Fate.HURL;
        p.fate = fate;
        if (p.mountain != null && fate == Fate.CRUSH) {
            p.stage = Stage.SQUEEZE;
            p.timer = p.crushTicks = MOUNTAIN_CRUSH;
            p.crush = Crush.packFor(Crush.CLAP, p.yaw, player.getYRot());
            p.crushed = 0;
            return;
        }
        switch (fate) {
            case PLACE, RETURN -> { p.stage = Stage.CARRY; p.timer = 200; }
            case HURL -> { p.stage = Stage.WIND; p.timer = 10; }
            case CRUSH -> {
                p.stage = Stage.SQUEEZE;
                p.timer = Crush.TICKS;
                p.scale = 1;
                // a different way each time (never the same twice running)
                int last = LAST_CRUSH.getOrDefault(player.getUUID(), -1);
                int style = player.getRandom().nextInt(Crush.STYLES - (last < 0 ? 0 : 1));
                if (last >= 0 && style >= last) style++;
                LAST_CRUSH.put(player.getUUID(), style);
                // across the way its owner sees it, and breaking from where the hands bear on it (as the clients draw it)
                p.crush = Crush.packFor(style, p.yaw, player.getYRot());
                p.crushed = 0;
                int n = p.local.size();
                int[] xs = new int[n], ys = new int[n], zs = new int[n];
                for (int i = 0; i < n; i++) {
                    xs[i] = p.local.get(i).getX();
                    ys[i] = p.local.get(i).getY();
                    zs[i] = p.local.get(i).getZ();
                }
                p.order = Crush.order(p.crush, xs, ys, zs);
            }
            case SLAM -> { p.stage = Stage.RAISE; p.timer = 16; p.target = Vec3.atBottomCenterOf(aimed(player, p)); }
        }
    }

    /** Where its owner looks, on the ground (the place its origin block would be set on). */
    private static BlockPos aimed(ServerPlayer player, Piece p) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        double far = 24 + p.radius * 2;
        var hit = io.github.miguellopesdel.rangi.ability.Targeting.clip(level, new ClipContext(eye, eye.add(look.scale(160)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        Vec3 at = hit.getType() == HitResult.Type.MISS ? eye.add(look.scale(Math.min(far, eye.distanceTo(hit.getLocation()))))
                : hit.getLocation().add(Vec3.atLowerCornerOf(((net.minecraft.world.phys.BlockHitResult) hit).getDirection().getNormal()).scale(0.5));
        double y = at.y;
        for (int i = 0; i < 96 && y > level.getMinBuildHeight(); i++) {
            BlockPos below = BlockPos.containing(at.x, y - 1, at.z);
            if (!level.isLoaded(below)) break;
            BlockState s = level.getBlockState(below);
            if (!s.getCollisionShape(level, below).isEmpty() && !s.canBeReplaced()) { y = Math.floor(y); break; }
            y -= 1;
        }
        return BlockPos.containing(at.x, y, at.z);
    }

    /** Where it is held, up before its owner, far enough for its size. */
    private static Vec3 heldAt(ServerPlayer player, Piece p, long now) {
        Vec3 centre = new Vec3((p.minX+p.maxX)*.5, (p.maxY+1)*.5, (p.minZ+p.maxZ)*.5);
        return heldPosition(player.getEyePosition(), player.getLookAngle(), p.radius, centre,
                p.yaw,p.pitch,p.roll,p.scale,now, ahead(p));

    }

    /** The piece's actual centre follows the aim, including asymmetrical even-width selections. */
    static Vec3 heldPosition(Vec3 eye, Vec3 look, double radius, Vec3 centre,
                             double yaw,double pitch,double roll,double scale,double time) {
        return heldPosition(eye, look, radius, centre, yaw, pitch, roll, scale, time, 5 + radius * 1.3);
    }

    /** The same, held so far out along the aim. */
    static Vec3 heldPosition(Vec3 eye, Vec3 look, double radius, Vec3 centre,
                             double yaw,double pitch,double roll,double scale,double time,double ahead) {
        Vec3 offset=rotY(rotX(rotZ(centre.scale(scale),roll),pitch),yaw);
        return eye.add(look.scale(ahead)).subtract(offset).add(0,Math.sin(time*.07)*.25,0);
    }

    /** The nearest a piece is held (never in its owner), and the farthest (out over the land, to be seen from above). */
    static double nearest(double radius) {
        return 2.5 + radius * 0.8;
    }

    static final double FARTHEST = 96;

    /** How far out along the aim a piece is held: as far as its owner last wheeled it, or else by its size. */
    private static double ahead(Piece p) {
        double ahead = Double.isNaN(p.ahead) ? 5 + p.radius * 1.3 : p.ahead;
        return Mth.clamp(ahead, nearest(p.radius), Math.max(nearest(p.radius), FARTHEST));
    }

    /** The mouse wheel, holding something: held farther out (above one) or nearer (below one), by so much. */
    public static void reach(ServerPlayer player, float times) {
        Piece p = PIECES.get(player.getUUID());
        if (p == null || p.stage != Stage.HOLD || !(times > 0.2F && times < 5F)) return;
        p.ahead = Mth.clamp(ahead(p) * times, nearest(p.radius), Math.max(nearest(p.radius), FARTHEST));
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        if (LOOSE.containsKey(player.getUUID())) {
            if (!player.isAlive() || player.isSpectator()) dropLoose(player);
            else tickLoose(player.serverLevel(), player, player.level().getGameTime());
        }
        Piece p = PIECES.get(player.getUUID());
        if (p == null) return;
        if (!player.isAlive() || player.isSpectator() || !RangiPowers.can(player, RangiAbility.ARMS)) {
            dismiss(player);
            return;
        }
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        if (p.stage == Stage.DONE && p.handsGone >= 0 && now - p.handsGone > GROW) {
            PIECES.remove(player.getUUID());
            sync(player, p, now); // (its hands grown to nothing: the clients let it go)
            return;
        }
        LimboProtection.push(player);
        try {
            step(level, player, p, now);
        } finally {
            LimboProtection.pop();
        }
        carryRiders(p);
        sync(player, p, now);
        // let go of: on its way by itself, its owner free to take another
        if (p.released && PIECES.get(player.getUUID()) == p) loosen(player, p);
    }

    private static void step(ServerLevel level, ServerPlayer player, Piece p, long now) {
        double yawTo = p.turns * Math.PI / 2;
        switch (p.stage) {
            case REACH -> { // the hands come out of the air and take it by its edges; the ground cracks
                double t = 1 - p.timer / (p.mountain != null ? 40.0 : 14.0);
                crack(level, p, t);
                if (now % 3 == 0) level.playSound(null, p.origin, SoundEvents.ROOTED_DIRT_BREAK, SoundSource.PLAYERS, 1.4F, 0.5F + (float) t * 0.3F);
                if (--p.timer <= 0) p.stage = Stage.TEAR;
            }
            case TEAR -> { // torn out
                if (p.mountain != null) {
                    tearMountain(level, player, p);
                    p.stage = Stage.RISE;
                    p.timer = 50;
                    p.start = p.pos;
                    return;
                }
                tear(level, player, p);
                if (p.states.isEmpty()) {
                    release(p, now);
                    return;
                }
                p.stage = Stage.RISE;
                p.timer = 24;
                p.start = p.pos;
            }
            case RISE -> { // lifted up out of its hole and brought before its owner, the earth falling from it
                double t = 1 - p.timer / (p.mountain != null ? 50.0 : 24.0);
                Vec3 to = heldAt(player, p, now);
                Vec3 up = p.start.add(0, Math.max(3, (p.maxY + 1) * 0.6), 0);
                p.pos = t < 0.45 ? p.start.lerp(up, ease(t / 0.45)) : up.lerp(to, ease((t - 0.45) / 0.55));
                p.pitch = Math.sin(t * Math.PI) * 0.06;
                p.roll = Math.sin(t * Math.PI * 1.5) * 0.04;
                p.yaw += (yawTo - p.yaw) * 0.2;
                shed(level, p, 1 - t);
                if (--p.timer <= 0) {
                    p.stage = Stage.HOLD;
                    p.timer = HOLD_MAX;
                    player.displayClientMessage(Component.translatable("rangi.uproot.held", name(p.fate)).withStyle(ChatFormatting.DARK_PURPLE), true);
                }
                follow(p);
            }
            case HOLD -> { // held up before its owner, swaying a little, turned as it is told
                p.pos = p.pos.lerp(heldAt(player, p, now), 0.25);
                p.yaw += (yawTo - p.yaw) * 0.25;
                p.pitch = Math.sin(now * 0.05) * 0.025;
                p.roll = Math.sin(now * 0.037 + 1) * 0.02;
                shed(level, p, 0.08);
                follow(p);
                if (--p.timer <= 0) perform(player, p, Fate.RETURN);
            }
            case CARRY -> { // carried over where it goes
                BlockPos target = p.fate == Fate.RETURN ? p.origin : aimed(player, p);
                p.target = Vec3.atBottomCenterOf(target);
                if (p.fate == Fate.RETURN) p.turns = 0;
                Vec3 over = p.target.add(0, 3 + (p.maxY + 1) * 0.2, 0);
                Vec3 to = over.subtract(p.pos);
                double d = to.length(), speed = Math.min(3.0, 0.4 + d * 0.12);
                p.pos = d <= speed ? over : p.pos.add(to.scale(speed / d));
                p.yaw += ((p.fate == Fate.RETURN ? 0 : yawTo) - p.yaw) * 0.2;
                p.pitch *= 0.8;
                p.roll *= 0.8;
                follow(p);
                if (d < 0.3 || --p.timer <= 0) {
                    p.stage = Stage.LOWER;
                    p.timer = 120;
                }
            }
            case LOWER -> { // let down, slowly, square on
                double yaw = p.fate == Fate.RETURN ? 0 : yawTo;
                p.yaw += (yaw - p.yaw) * 0.3;
                p.pitch = 0;
                p.roll = 0;
                Vec3 to = p.target.subtract(p.pos);
                double d = to.length(), speed = Math.max(0.06, Math.min(0.5, d * 0.18));
                p.pos = d <= speed ? p.target : p.pos.add(to.scale(speed / d));
                follow(p);
                if (d <= 0.02 || --p.timer <= 0) {
                    BlockPos at = p.fate == Fate.RETURN ? p.origin : BlockPos.containing(p.target);
                    place(level, player, p, at, p.fate == Fate.RETURN ? 0 : p.turns);
                    release(p, now);
                }
            }
            case WIND -> { // drawn far back and up over the shoulder
                Vec3 look = player.getLookAngle();
                Vec3 back = player.getEyePosition().subtract(look.scale(4 + p.radius)).add(0, 3 + p.radius, 0);
                p.pos = p.pos.lerp(back, 0.3);
                p.pitch += (-0.35 - p.pitch) * 0.3;
                follow(p);
                if (--p.timer <= 0) { // and let go of at full swing
                    p.stage = Stage.FLY;
                    // (a mountain is let go of from up over the shoulder, where it was drawn back to: brought down
                    // before its owner's eyes first, so big a thing would be half under the ground, and strike it at once)
                    if (p.mountain == null) p.pos = player.getEyePosition().add(look.scale(3 + p.radius)).add(0, -(p.maxY + 1) * 0.5, 0);
                    // thrown as hard as the arms throw something so heavy, to land where its owner aims
                    double mass = p.mountain != null ? p.mountain.mass : Ballistics.mass(p.states);
                    Vec3 middle = middle(p);
                    Vec3 aimed = p.mountain != null ? aimedPast(player, p.mountain) : Ballistics.aimedPoint(player);
                    Vec3 velocity = Ballistics.aim(middle, aimed, Ballistics.launchSpeed(mass) / Ballistics.TICK);
                    p.body = p.mountain != null ? null : new Ballistics.Body(middle, velocity, mass, size(p));
                    p.velocity = velocity;
                    p.spinAxis = look.cross(new Vec3(0, 1, 0));
                    if (p.spinAxis.lengthSqr() < 1e-4) p.spinAxis = new Vec3(1, 0, 0);
                    p.spinAxis = p.spinAxis.normalize();
                    p.spin = 0.45 / Math.max(1, Math.sqrt(p.radius));
                    p.travelled = 0;
                    level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 3.0F, 0.5F);
                    level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.6F, 1.6F);
                    level.sendParticles(ParticleTypes.SONIC_BOOM, p.pos.x, p.pos.y, p.pos.z, 1, 0, 0, 0, 0);
                    // the air torn apart where it leaves the hand: a ring of it, and dust off it, as wide as it is big
                    ring(level, middle, Math.max(2, p.radius * 0.8), p.states.get(0), (int) Mth.clamp(p.radius * 6, 24, 240));
                    level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, middle.x, middle.y, middle.z, (int) Mth.clamp(p.radius / 20, 1, 8),
                            p.radius * 0.3, p.radius * 0.3, p.radius * 0.3, 0);
                    p.kick = (float) Mth.clamp(0.6 + p.radius * 0.03, 0.6, 4.0);
                    letGoRiders(p, p.velocity);
                    release(p, now); // the hands let go and fade; the piece flies on
                    p.timer = 120;
                }
            }
            case FLY -> {
                if (p.mountain != null) flyMountain(level, player, p, now);
                else fly(level, player, p, now);
            }
            case SQUEEZE -> squeeze(level, player, p, now);
            case RAISE -> { // lifted high over where it is to be driven down
                Vec3 over = Vec3.atBottomCenterOf(BlockPos.containing(p.target)).add(0, 14 + p.radius, 0);
                p.pos = p.pos.lerp(over, 0.22);
                p.pitch *= 0.8;
                p.roll *= 0.8;
                follow(p);
                if (--p.timer <= 0) {
                    p.stage = Stage.DROP;
                    p.velocity = new Vec3(0, -0.8, 0);
                    p.body = new Ballistics.Body(middle(p), p.velocity, Ballistics.mass(p.states), size(p));
                    p.timer = 80;
                }
            }
            case DROP -> { // driven straight down by the hands, faster and faster, on into the ground while it has the force for it
                Ballistics.Body b = p.body;
                if (b.velocity.y > -6) b.velocity = b.velocity.add(0, -0.45, 0);
                Ballistics.Step step = fly(level, player, p);
                follow(p);
                if (step.stopped != null || --p.timer <= 0) {
                    smash(level, player, p, b.pos, b.impact(), now);
                    release(p, now);
                }
            }
            case DONE -> { }
        }
    }

    private static double ease(double t) {
        t = Mth.clamp(t, 0, 1);
        return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
    }

    /** The hands kept on the piece where they took it (turned and moved with it). */
    private static void follow(Piece p) {
        // (the hands are drawn by the clients where the piece is: nothing to keep here)
    }

    /** The hands let go and fade. */
    private static void release(Piece p, long now) {
        p.released = true;
        if (p.stage != Stage.FLY) p.stage = Stage.DONE;
        if (p.handsGone < 0) p.handsGone = now;
    }

    // ------------------------------------------------------------------ the tearing

    /** The ground cracking about it as the hands take hold, ever more. */
    private static void crack(ServerLevel level, Piece p, double t) {
        int stage = Mth.clamp((int) (t * 10), 0, 9);
        List<BlockPos> all = p.chosen;
        int step = Math.max(1, all.size() / 96);
        for (int i = 0, n = 0; i < all.size() && n < 96; i += step, n++) {
            BlockPos b = all.get(i);
            level.destroyBlockProgress(-1000 - n - (p.origin.hashCode() & 0xffff) * 128, b, stage);
        }
        if (level.random.nextFloat() < 0.6F) {
            BlockPos b = all.get(level.random.nextInt(all.size()));
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, level.getBlockState(b)), b.getX() + .5, b.getY() + .2, b.getZ() + .5, 6, 0.6, 0.1, 0.6, 0.05);
        }
        p.kick = Math.max(p.kick, (float) (0.05 + t * 0.12 * Math.min(3, 1 + p.radius / 6)));
    }

    private static void tear(ServerLevel level, ServerPlayer player, Piece p) {
        List<BlockPos> chosen = p.chosen;
        // what stands on it goes with it
        AABB over = new AABB(p.origin.getX() + p.minX, p.origin.getY(), p.origin.getZ() + p.minZ,
                p.origin.getX() + p.maxX + 1, p.origin.getY() + p.maxY + 3, p.origin.getZ() + p.maxZ + 1);
        for (Entity e : level.getEntities(player, over, e -> e instanceof LivingEntity && e.isAlive() && !e.isPassenger())) {
            p.riders.add(e);
            p.riderAt.add(e.position().subtract(p.pos));
        }
        try (TerrainBatch batch = new TerrainBatch(level)) {
            for (int i = 0; i < chosen.size(); i++) {
                BlockPos b = chosen.get(i);
                BlockState s = level.getBlockState(b);
                if (!takeable(level, b, s)) continue;
                CompoundTag tag = null;
                BlockEntity be = level.getBlockEntity(b);
                if (be != null) {
                    tag = be.saveWithFullMetadata();
                    Clearable.tryClear(be); // its contents go with it, not out on the ground
                    level.setBlock(b, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
                } else if (!batch.remove(b, s)) continue;
                if (tag != null) p.tags.put(p.states.size(), tag);
                p.states.add(s);
                p.local.add(b.subtract(p.origin));
            }
        }
        for (int n = 0; n < 128; n++) level.destroyBlockProgress(-1000 - n - (p.origin.hashCode() & 0xffff) * 128, p.origin, -1);
        p.chosen = null;
        if (p.states.isEmpty()) return;
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                UprootPiecePacket.of(key(player, p), p.origin, p.states, p.local));
        // the ground gives: a burst of it about the edges, a deep crack and a groan
        float size = (float) Math.min(4, 1 + p.radius / 5);
        level.playSound(null, p.origin, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 1.5F + size * 0.5F, 0.45F);
        level.playSound(null, p.origin, SoundEvents.WARDEN_DIG, SoundSource.PLAYERS, 2.5F, 0.6F);
        level.playSound(null, p.origin, SoundEvents.ROOTED_DIRT_BREAK, SoundSource.PLAYERS, 2.0F, 0.4F);
        int bursts = Math.min(60, 8 + p.states.size() / 20);
        for (int i = 0; i < bursts; i++) {
            int k = level.random.nextInt(p.states.size());
            BlockPos l = p.local.get(k);
            if (l.getY() > 1) continue;
            Vec3 at = Vec3.atCenterOf(p.origin.offset(l));
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, p.states.get(k)), at.x, at.y, at.z, 10, 0.5, 0.3, 0.5, 0.25);
        }
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, p.pos.x, p.pos.y + 0.5, p.pos.z, Math.min(40, 6 + p.states.size() / 50),
                (p.maxX - p.minX + 1) * 0.4, 0.4, (p.maxZ - p.minZ + 1) * 0.4, 0.02);
        p.kick = Math.max(p.kick, Math.min(2.5F, 0.4F + (float) p.radius * 0.08F));
    }

    /** Earth and bits falling from under it as it rises. */
    private static void shed(ServerLevel level, Piece p, double much) {
        int n = (int) Math.round(much * Math.min(12, 2 + p.states.size() / 40.0));
        for (int i = 0; i < n; i++) {
            int k = level.random.nextInt(p.states.size());
            BlockPos l = p.local.get(k);
            if (l.getY() > 1) continue;
            Vec3 at = world(p, new Vec3(l.getX(), l.getY(), l.getZ()), true);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, p.states.get(k)), at.x, at.y, at.z, 3, 0.35, 0.1, 0.35, 0.0);
        }
    }

    // ------------------------------------------------------------------ setting it down

    /** Every block of it set down with its origin at a block, turned so many quarters (overwriting what is there). */
    private static void place(ServerLevel level, ServerPlayer player, Piece p, BlockPos at, int turns) {
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), UprootPiecePacket.gone(key(player, p)));
        if (p.states.isEmpty()) return;
        Rotation rotation = switch (turns & 3) {
            case 1 -> Rotation.COUNTERCLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.CLOCKWISE_90;
            default -> Rotation.NONE;
        };
        List<Integer> withTags = new ArrayList<>();
        LimboProtection.push(player);
        try (TerrainBatch batch = new TerrainBatch(level)) {
            for (int i = 0; i < p.states.size(); i++) {
                BlockPos to = landing(at, p.local.get(i), turns);
                if (level.isOutsideBuildHeight(to)) continue;
                BlockState old = level.getBlockState(to);
                if (old.getDestroySpeed(level, to) < 0) continue; // set down, it does not overwrite what cannot be broken
                BlockState s = p.states.get(i).rotate(rotation);
                if (p.tags.containsKey(i)) {
                    BlockEntity there = level.getBlockEntity(to);
                    // (what the block set down on held is spilt where it stood, as when any block is broken: not lost)
                    if (there instanceof net.minecraft.world.Container held) net.minecraft.world.Containers.dropContents(level, to, held);
                    if (there != null) Clearable.tryClear(there);
                    level.setBlock(to, s, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
                    withTags.add(i);
                } else batch.set(to, s);
            }
        } finally {
            LimboProtection.pop();
        }
        for (int i : withTags) {
            BlockPos to = landing(at, p.local.get(i), turns);
            BlockEntity be = level.getBlockEntity(to);
            if (be == null) continue;
            CompoundTag tag = p.tags.get(i).copy();
            tag.putInt("x", to.getX());
            tag.putInt("y", to.getY());
            tag.putInt("z", to.getZ());
            be.load(tag);
            be.setChanged();
        }
        // set down: a thud, a ring of dust
        level.playSound(null, at, SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.8F, 0.35F);
        level.playSound(null, at, SoundEvents.ROOTED_DIRT_PLACE, SoundSource.PLAYERS, 2.0F, 0.5F);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, at.getX() + .5, at.getY() + .2, at.getZ() + .5, Math.min(40, 6 + p.states.size() / 50),
                (p.maxX - p.minX + 1) * 0.5, 0.1, (p.maxZ - p.minZ + 1) * 0.5, 0.01);
        p.kick = Math.max(p.kick, Math.min(1.5F, 0.2F + (float) p.radius * 0.05F));
        for (Entity e : p.riders) e.fallDistance = 0;
        p.riders.clear();
        p.states.clear();
    }

    // ------------------------------------------------------------------ crushing it

    /**
     * Crushed in its hands, one of the four ways ({@link Crush}): it gives as it is pressed, its blocks breaking a
     * share at a time (the most as each blow lands) and what they drop sent off to its owner as they break,
     * whatever rode on it crushed with it; at {@link Crush#GONE} of the way nothing is left of it, and when the
     * hands have opened (or risen) they let go and fade.
     */
    private static void squeeze(ServerLevel level, ServerPlayer player, Piece p, long now) {
        if (p.mountain != null) {
            squeezeMountain(level, player, p, now);
            return;
        }
        double before = 1 - p.timer / (double) Crush.TICKS;
        p.timer--;
        double t = 1 - p.timer / (double) Crush.TICKS;
        int style = Crush.style(p.crush);
        Vec3 middle = middle(p);
        double broken = Crush.broken(style, t), press = Crush.pressing(style, t);
        // shaking in the hands, the harder the more it is borne on (a blow held against it, about to give)
        double shake = t < Crush.GONE && t > .1 ? 0.01 + 0.015 * broken + (press >= 0 ? 0.02 + 0.035 * press : 0) : 0;
        p.pitch = Math.sin(now * 2.9) * shake;
        p.roll = Math.cos(now * 3.7) * shake;
        // a blow landing on it, and (once it has borne on it) what it bore on giving
        boolean lands = false, blow = false;
        for (double at : Crush.blows(style)) {
            lands |= at < Crush.GONE && before < at && t >= at;
            double gives = at < Crush.GONE ? at + Crush.PRESS : Crush.GONE;
            blow |= before < gives && t >= gives;
        }
        boolean gone = before < Crush.GONE && t >= Crush.GONE;
        if (lands && !p.states.isEmpty()) {
            // the hand striking it: a heavy dull blow, the ground shaking with it
            BlockPos here = BlockPos.containing(middle);
            BlockState state = p.states.get(level.random.nextInt(p.states.size()));
            level.playSound(null, here, SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 2.2F, 0.4F);
            level.playSound(null, here, state.getSoundType().getHitSound(), SoundSource.PLAYERS, 2.5F, 0.5F);
            p.kick = Math.max(p.kick, (float) Math.min(0.9, 0.25 + p.radius * 0.02));
        }
        if (press >= 0 && !p.states.isEmpty() && p.timer % 2 == 0) {
            // borne on, before it gives: knocking at it as a block mined is knocked at, faster and higher as it nears giving
            BlockState state = p.states.get(level.random.nextInt(p.states.size()));
            level.playSound(null, BlockPos.containing(middle), state.getSoundType().getHitSound(), SoundSource.PLAYERS, 1.6F, 0.5F + (float) press * 0.4F);
            p.kick = Math.max(p.kick, (float) (0.06 + 0.12 * press));
        }
        // crushed with it: whatever rode on it, held where it gives, hurt by every blow
        if (t < Crush.GONE) {
            double k = 1 - 0.7 * broken;
            for (int i = 0; i < p.riders.size(); i++) {
                Entity e = p.riders.get(i);
                if (!e.isAlive()) continue;
                Vec3 at = middle.add(world(p, p.riderAt.get(i), true).subtract(middle).scale(k));
                e.teleportTo(at.x, at.y, at.z);
                e.setDeltaMovement(Vec3.ZERO);
                e.fallDistance = 0;
                e.hurtMarked = true;
                if (blow && e instanceof LivingEntity l) {
                    l.invulnerableTime = 0;
                    ArmLoot.hurt(player, l, Math.max(12.0F, l.getMaxHealth() * 0.3F));
                }
            }
        }
        // as much as has given has broken: what it drops sent off at once, a share at a time
        if (!p.states.isEmpty() && p.order != null && p.crushed < p.order.length) {
            int due = (int) Math.ceil(broken * p.order.length);
            if (gone || blow || due - p.crushed >= Math.max(1, p.order.length / 12)) crumble(level, player, p, due);
        }
        if (blow && !p.states.isEmpty()) {
            float pitch = 0.5F + (float) t * 0.5F;
            BlockState state = p.states.get(level.random.nextInt(p.states.size()));
            // what it is made of cracking and giving way (each of a few of its blocks, low: big and heavy), under a dull blow
            BlockPos here = BlockPos.containing(middle);
            for (int i = 0; i < 3; i++) {
                BlockState some = i == 0 ? state : p.states.get(level.random.nextInt(p.states.size()));
                level.playSound(null, here, some.getSoundType().getBreakSound(), SoundSource.PLAYERS, 2.5F, pitch * (0.85F + level.random.nextFloat() * 0.3F));
            }
            level.playSound(null, here, SoundEvents.GRAVEL_BREAK, SoundSource.PLAYERS, 2.0F, 0.5F);
            level.playSound(null, here, SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 1.8F, 0.45F);
            level.playSound(null, here, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.PLAYERS, 0.5F + (float) Math.min(1, p.radius * 0.05), 0.5F);
            p.kick = Math.max(p.kick, (float) Math.min(1.6, 0.55 + p.radius * 0.04));
        } else if (style == Crush.GRIND && t > .15 && t < Crush.GONE && p.timer % 4 == 0) {
            level.playSound(null, BlockPos.containing(middle), SoundEvents.GRINDSTONE_USE, SoundSource.PLAYERS, 1.4F, 0.5F);
            p.kick = Math.max(p.kick, 0.12F);
        }
        if (gone) {
            // nothing left of it but what it dropped (its last blocks break on the clients, each where it was)
            for (Entity e : p.riders) if (e instanceof LivingEntity l && l.isAlive()) {
                l.invulnerableTime = 0;
                ArmLoot.hurt(player, l, Math.max(200.0F, l.getMaxHealth() * 2));
            }
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), UprootPiecePacket.gone(key(player, p)));
            p.riders.clear();
            p.riderAt.clear();
            p.kick = Math.max(p.kick, 0.8F);
        }
        if (p.timer > 0) return;
        p.states.clear();
        release(p, now);
    }

    /** How long hands as great as a mountain take to crush it; how far through, it bursts. */
    static final int MOUNTAIN_CRUSH = 80, MOUNTAIN_WAIT = 40;
    public static final double MOUNTAIN_GONE = 0.78;

    /**
     * A mountain crushed: two hands as great as it pressing in on it from its two sides, it groaning and
     * shedding as it gives, until it bursts into dust and rubble; and all it was made of, every block of it as
     * counted when it was torn out, given its owner (see yieldMountain). It does not burst before it is all out.
     */
    private static void squeezeMountain(ServerLevel level, ServerPlayer player, Piece p, long now) {
        double before = 1 - p.timer / (double) p.crushTicks;
        // (it waits a little on its last blocks to be out and counted, no longer: what is not yet comes after it)
        boolean ready = p.carved == null || p.carved.getAsBoolean() || p.waited >= MOUNTAIN_WAIT;
        double next = 1 - (p.timer - 1) / (double) p.crushTicks;
        if (ready || next < MOUNTAIN_GONE) p.timer--;
        else p.waited++;
        double t = 1 - p.timer / (double) p.crushTicks;
        Vec3 middle = middle(p);
        BlockPos here = BlockPos.containing(middle);
        double shake = t < MOUNTAIN_GONE ? 0.003 + 0.01 * t : 0;
        p.pitch = Math.sin(now * 1.7) * shake;
        p.roll = Math.cos(now * 2.3) * shake;
        if (t < MOUNTAIN_GONE && !p.states.isEmpty()) {
            if (p.timer % 10 == 0) {
                // groaning as it gives, deeper and the ground shaking harder the further it is pressed
                BlockState state = p.states.get(level.random.nextInt(p.states.size()));
                level.playSound(null, here, state.getSoundType().getBreakSound(), SoundSource.PLAYERS, 6.0F, 0.3F);
                level.playSound(null, here, SoundEvents.WARDEN_DIG, SoundSource.PLAYERS, 5.0F, 0.4F + (float) t * 0.3F);
                level.playSound(null, here, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 2.0F + (float) t * 3, 0.3F);
                p.kick = Math.max(p.kick, (float) (0.4 + 1.6 * t));
            }
            if (p.timer % 3 == 0) {
                // shedding: rock and earth breaking off it, all over
                double r = Math.max(4, p.radius * 0.6);
                for (int i = 0; i < 4; i++) {
                    BlockState state = p.states.get(level.random.nextInt(p.states.size()));
                    Vec3 at = middle.add((level.random.nextDouble() - .5) * r * 2, (level.random.nextDouble() - .3) * r, (level.random.nextDouble() - .5) * r * 2);
                    level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), at.x, at.y, at.z, 40, r * 0.15, r * 0.1, r * 0.15, 0.4);
                }
            }
        }
        if (before < MOUNTAIN_GONE && t >= MOUNTAIN_GONE) {
            // it bursts: dust and rubble everywhere, the shock of it
            double r = Math.max(6, p.radius * 0.7);
            for (int i = 0; i < 24 && !p.states.isEmpty(); i++) {
                BlockState state = p.states.get(level.random.nextInt(p.states.size()));
                Vec3 at = middle.add((level.random.nextDouble() - .5) * r, (level.random.nextDouble() - .5) * r, (level.random.nextDouble() - .5) * r);
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), at.x, at.y, at.z, 200, r * 0.3, r * 0.3, r * 0.3, 1.2);
            }
            for (int i = 0; i < 12; i++) {
                Vec3 at = middle.add((level.random.nextDouble() - .5) * r, (level.random.nextDouble() - .5) * r, (level.random.nextDouble() - .5) * r);
                level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y, at.z, 1, 0, 0, 0, 0);
                level.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, at.x, at.y, at.z, 30, r * 0.3, r * 0.2, r * 0.3, 0.05);
            }
            level.playSound(null, here, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 10.0F, 0.25F);
            level.playSound(null, here, SoundEvents.DRAGON_FIREBALL_EXPLODE, SoundSource.PLAYERS, 8.0F, 0.3F);
            level.playSound(null, here, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 6.0F, 0.4F);
            p.kick = 5.0F;
            for (Entity e : p.riders) if (e instanceof LivingEntity l && l.isAlive()) {
                l.invulnerableTime = 0;
                ArmLoot.hurt(player, l, Math.max(200.0F, l.getMaxHealth() * 2));
            }
            p.riders.clear();
            p.riderAt.clear();
            yieldMountain(level, player, p.tally, middle, p.carved, false);
            p.tally = null;
        }
        if (p.timer > 0) return;
        p.states.clear();
        release(p, now);
    }

    /**
     * All a crushed mountain gives: each kind of block in it, as counted when it was torn out, broken as with
     * its owner's tool if that is right for it (else as with the best pickaxe) a few times over, and what
     * that gives scaled up to how many of it there were. However much it is, each kind of thing comes in one
     * bundle (see CrushedBundle), the hands bringing the bundles to its owner.
     */
    static void yieldMountain(ServerLevel level, ServerPlayer player, java.util.Map<BlockState, java.util.concurrent.atomic.LongAdder> tally,
                              Vec3 at, java.util.function.BooleanSupplier carved, boolean direct) {
        if (tally == null) return;
        // what is counted so far is given now; what is still being torn out, once it is (see LATE)
        java.util.Map<BlockState, Long> now = new java.util.HashMap<>();
        for (var e : tally.entrySet()) now.put(e.getKey(), e.getValue().sum());
        if (carved != null && !carved.getAsBoolean())
            LATE.add(new Late(player.getUUID(), level, tally, now, carved, at, level.getGameTime() + 20 * 60 * 20));
        give(level, player, now, at, false, direct);
    }

    /** What a crushed mountain gave before all of it was out, and what of it is still to come. */
    private record Late(UUID owner, ServerLevel level, java.util.Map<BlockState, java.util.concurrent.atomic.LongAdder> tally,
                        java.util.Map<BlockState, Long> given, java.util.function.BooleanSupplier carved, Vec3 at, long until) { }
    private static final List<Late> LATE = new ArrayList<>();

    /**
     * The rest of each crushed mountain, once all of it is out: a great one reaches past what is loaded about its
     * owner, and its far parts are torn out only once they load (or, if they never do in a while, what was).
     */
    @SubscribeEvent
    public static void lateYield(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || LATE.isEmpty()) return;
        for (var it = LATE.iterator(); it.hasNext(); ) {
            Late l = it.next();
            boolean late = l.level().getGameTime() >= l.until();
            if (!l.carved().getAsBoolean() && !late) continue;
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(l.owner());
            // (its owner away: it waits for them, while there is time)
            if (player == null) {
                if (late) it.remove();
                continue;
            }
            it.remove();
            java.util.Map<BlockState, Long> rest = new java.util.HashMap<>();
            for (var e : l.tally().entrySet()) {
                long n = e.getValue().sum() - l.given().getOrDefault(e.getKey(), 0L);
                if (n > 0) rest.put(e.getKey(), n);
            }
            // (brought by the hands where they are; into their inventory if they are in another world now)
            if (!rest.isEmpty()) give(player.serverLevel(), player, rest, player.position().add(0, 6, 0), true, player.serverLevel() != l.level());
        }
    }

    private static void give(ServerLevel level, ServerPlayer player, java.util.Map<BlockState, Long> counts, Vec3 at, boolean rest, boolean direct) {
        ItemStack own = player.getMainHandItem();
        BlockPos here = BlockPos.containing(at);
        java.util.Map<CompoundTag, ItemStack> kinds = new java.util.LinkedHashMap<>();
        java.util.Map<CompoundTag, double[]> amounts = new java.util.HashMap<>();
        double experience = 0;
        for (var entry : counts.entrySet()) {
            BlockState s = entry.getKey();
            long n = entry.getValue();
            if (n <= 0 || s.isAir() || s.getBlock() instanceof LiquidBlock) continue;
            ItemStack tool = !own.isEmpty() && own.isCorrectToolForDrops(s) ? own : new ItemStack(Items.NETHERITE_PICKAXE);
            int samples = (int) Math.min(n, 4);
            for (int i = 0; i < samples; i++) {
                for (ItemStack stack : Block.getDrops(s, level, here, null, player, tool)) {
                    if (stack.isEmpty()) continue;
                    CompoundTag key = stack.copyWithCount(1).save(new CompoundTag());
                    key.remove("Count");
                    kinds.putIfAbsent(key, stack.copyWithCount(1));
                    amounts.computeIfAbsent(key, k -> new double[1])[0] += stack.getCount() * (double) n / samples;
                }
                experience += s.getExpDrop(level, level.random, here, 0, 0) * (double) n / samples;
            }
        }
        long total = 0;
        int index = 0;
        for (var e : kinds.entrySet()) {
            long amount = Math.round(amounts.get(e.getKey())[0]);
            if (amount <= 0) continue;
            total += amount;
            double angle = index++ * 2.399963;
            ItemStack bundle = CrushedBundle.of(e.getValue(), amount);
            if (direct) {
                if (!player.getInventory().add(bundle)) player.drop(bundle, false);
                continue;
            }
            Vec3 from = at.add(Math.cos(angle) * 3, 1 + (index % 3), Math.sin(angle) * 3);
            ItemEntity item = new ItemEntity(level, from.x, from.y, from.z, bundle);
            item.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(item);
            ArmLoot.deliver(player, item);
        }
        if (experience > 0) player.giveExperiencePoints((int) Math.min(Integer.MAX_VALUE / 2, experience));
        if (total <= 0) return;
        player.displayClientMessage(Component.translatable(rest ? "rangi.uproot.mountain_rest" : "rangi.uproot.mountain_crushed",
                CrushedBundle.number(total), index).withStyle(ChatFormatting.GOLD), false);
    }

    /**
     * Its blocks broken up to so many (in the order they break in: from where the hands bear on it inward,
     * as the clients break them too), and what they drop (and what they held) sent off to its owner from just
     * before it on its owner's side, level with where they broke: where the hands are not, in sight, for the
     * hand that comes for them to be seen taking them.
     */
    private static void crumble(ServerLevel level, ServerPlayer player, Piece p, int upTo) {
        if (p.order == null) return;
        upTo = Math.min(upTo, p.order.length);
        if (upTo <= p.crushed) return;
        int[] some = java.util.Arrays.copyOfRange(p.order, p.crushed, upTo);
        p.crushed = upTo;
        double y = 0, along = 0;
        boolean alongX = Crush.axis(p.crush) == 0;
        for (int i : some) {
            BlockPos l = p.local.get(i);
            y += l.getY();
            along += alongX ? l.getX() : l.getZ();
        }
        y = y / some.length + 0.5;
        along /= some.length;
        int away = Crush.away(p.crush);
        // (the near face of it, on its owner's side, and a little out from it)
        double near = away > 0 ? (alongX ? p.minZ : p.minX) - 1.4 : (alongX ? p.maxZ : p.maxX) + 1.4;
        Vec3 local = alongX ? new Vec3(along, y, near) : new Vec3(near, y, along);
        drops(level, player, p, world(p, local, true), some);
    }

    /** What some of its blocks drop, broken as with its owner's tool if that is right for it (else as with the best pickaxe), and what they held. */
    private static void drops(ServerLevel level, ServerPlayer player, Piece p, Vec3 at, int[] which) {
        ItemStack own = player.getMainHandItem();
        List<ItemStack> merged = new ArrayList<>();
        int experience = 0;
        BlockPos here = BlockPos.containing(at);
        for (int i : which) {
            BlockState s = p.states.get(i);
            ItemStack tool = !own.isEmpty() && own.isCorrectToolForDrops(s) ? own : new ItemStack(Items.NETHERITE_PICKAXE);
            for (ItemStack stack : Block.getDrops(s, level, here, null, player, tool)) merge(merged, stack);
            CompoundTag tag = p.tags.get(i);
            if (tag != null && tag.contains("Items")) {
                NonNullList<ItemStack> items = NonNullList.withSize(256, ItemStack.EMPTY);
                ContainerHelper.loadAllItems(tag, items);
                for (ItemStack stack : items) merge(merged, stack);
            }
            experience += s.getExpDrop(level, level.random, here, 0, 0);
        }
        for (ItemStack stack : merged) {
            ItemEntity item = new ItemEntity(level, at.x, at.y, at.z, stack);
            item.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(item);
            ArmLoot.deliver(player, item);
        }
        if (experience > 0) player.giveExperiencePoints(experience);
    }

    private static void merge(List<ItemStack> merged, ItemStack stack) {
        if (stack.isEmpty()) return;
        stack = stack.copy();
        for (ItemStack into : merged) {
            if (stack.isEmpty()) return;
            if (!ItemStack.isSameItemSameTags(into, stack) || into.getCount() >= into.getMaxStackSize()) continue;
            int moved = Math.min(stack.getCount(), into.getMaxStackSize() - into.getCount());
            into.grow(moved);
            stack.shrink(moved);
        }
        if (!stack.isEmpty()) merged.add(stack);
    }

    // ------------------------------------------------------------------ hurling it

    /** Thrown, in flight: falling, held back by the air, breaking through what it has the force for, spinning end over end. */
    private static void fly(ServerLevel level, ServerPlayer player, Piece p, long now) {
        Ballistics.Step step = fly(level, player, p);
        p.pitch += p.spin; // end over end
        Vec3 at = p.body.pos;
        if (now % 2 == 0) {
            double spread = Math.max(0.3, p.body.radius * 0.5);
            level.sendParticles(ParticleTypes.CLOUD, at.x, at.y, at.z, (int) Mth.clamp(4 + p.body.radius * 2, 4, 40), spread, spread, spread, 0.02);
            level.sendParticles(ParticleTypes.SWEEP_ATTACK, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        }
        // the air torn louder the faster it goes
        if (now % 6 == 0) level.playSound(null, BlockPos.containing(at), SoundEvents.ELYTRA_FLYING, SoundSource.PLAYERS,
                (float) Math.min(3, 0.5 + p.body.speed() / 40), 1.8F);
        if (step.stopped != null) {
            smash(level, player, p, p.body.pos, p.body.impact(), now);
            return;
        }
        // (fallen out of the world, or flying on and on: gone, and nothing struck)
        if (p.body.ticks > 24000 || at.y < level.getMinBuildHeight() - 64) vanish(player, p, now);
    }

    /** A tick of its flight as a body, the piece moved with it; what it breaks through bursting about it. */
    private static Ballistics.Step fly(ServerLevel level, ServerPlayer player, Piece p) {
        Vec3 before = p.body.pos;
        double was = p.body.radius;
        Ballistics.Step step = Ballistics.step(level, player, p.body, e -> e == player || p.riders.contains(e));
        p.pos = p.pos.add(p.body.pos.subtract(before));
        // worn away as it goes through things: seen smaller as it is
        if (p.body.radius < was) p.scale *= p.body.radius / was;
        p.velocity = p.body.velocity;
        p.travelled = p.body.travelled;
        if (!step.broke.isEmpty()) {
            Vec3 at = p.body.pos;
            for (int i = 0; i < Math.min(6, step.broke.size()); i++)
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, step.broke.get(level.random.nextInt(step.broke.size()))),
                        at.x, at.y, at.z, 10, p.body.radius * 0.6, p.body.radius * 0.6, p.body.radius * 0.6, 0.3);
            level.playSound(null, BlockPos.containing(at), step.broke.get(0).getSoundType().getBreakSound(), SoundSource.PLAYERS,
                    (float) Math.min(3, 1 + step.broke.size() * 0.05), 0.6F);
            // a few of what it broke thrown out of its way as rubble (a few a tick, and no more about at once
            // than the server is spared: the rest is dust)
            Grasp.spew(level, at, step.broke, Math.min(3, 1 + step.broke.size() / 8),
                    p.body.velocity.scale(0.12).add(0, 0.5, 0), 0.6 + Math.min(1.5, p.body.radius * 0.1));
        }
        return step;
    }

    /** Its middle, where it is now (as it is turned about its pivot). */
    private static Vec3 middle(Piece p) {
        Vec3 centre = new Vec3((p.minX + p.maxX) * 0.5, (p.maxY + 1) * 0.5, (p.minZ + p.maxZ) * 0.5);
        return world(p, centre, true);
    }

    /**
     * How big it is, as a ball that strikes what it strikes: of as much as there is of it (its blocks, not its
     * bounds: a thin slab strikes as the ball its blocks would make, not one as wide as it is).
     */
    private static double size(Piece p) {
        double volume = Math.max(1, p.states.size());
        return Math.max(0.5, Math.cbrt(3 * volume / (4 * Math.PI))) * p.scale;
    }

    /** It strikes: the ground bursts open, what is near is thrown off, and it breaks up into the air. */
    private static void smash(ServerLevel level, ServerPlayer player, Piece p, Vec3 at, double energy, long now) {
        int size = Math.max(1, p.states.size());
        if (p.states.isEmpty()) p.states.add(net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState());
        // as wide as the energy it has left opens it; what is about it struck by that energy
        int radius = (int) Math.round(Ballistics.burst(level, player, at, energy, e -> e == player || p.riders.contains(e)));
        BlockPos centre = BlockPos.containing(at);
        // (a blast big enough to be seen from afar: its shock races out over the ground)
        if (radius >= 6) shock(level, at, radius * 1.5F, p.states);
        io.github.miguellopesdel.rangi.firmament.CraterCarver.startImpact(level, centre, radius);
        level.playSound(null, centre, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 4.0F + radius * 0.1F, 0.5F);
        level.playSound(null, centre, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 3.0F, 0.6F);
        level.playSound(null, centre, SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 2.0F, 0.3F);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y, at.z, Math.min(6, 1 + radius / 8), radius * 0.3, 1, radius * 0.3, 0);
        for (int i = 0; i < Math.min(60, 6 + size / 10); i++) {
            BlockState s = p.states.get(level.random.nextInt(size));
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), at.x, at.y + 1, at.z, 14, radius * 0.25, 1.5, radius * 0.25, 0.6);
        }
        // its pieces thrown up and out, falling about the crater
        int thrown = (int) Math.min(Math.min(64, size), 4 + Math.cbrt(energy) / 20);
        for (int i = 0; i < thrown; i++) {
            BlockState s = p.states.get(level.random.nextInt(size));
            if (s.hasBlockEntity() || s.isAir()) continue;
            var block = net.minecraft.world.entity.item.FallingBlockEntity.fall(level, centre.above(2), s);
            block.dropItem = false;
            double a = level.random.nextDouble() * Math.PI * 2, out = 0.6 + level.random.nextDouble() * (0.8 + radius * 0.05);
            block.setDeltaMovement(Math.cos(a) * out, 0.6 + level.random.nextDouble() * 1.0, Math.sin(a) * out);
            block.hurtMarked = true;
        }
        for (Entity e : p.riders) e.setDeltaMovement(e.getDeltaMovement().add(0, 1.2, 0));
        p.riders.clear();
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), UprootPiecePacket.gone(key(player, p)));
        p.states.clear();
        p.pos = at;
        p.kick = Ballistics.shake(energy);
        p.stage = Stage.DONE;
        if (p.handsGone < 0) p.handsGone = now;
        p.released = true;
    }

    // ------------------------------------------------------------------ what rides on it

    private static void carryRiders(Piece p) {
        if (p.riders.isEmpty() || p.stage == Stage.SQUEEZE) return; // (crushed with it: held where it gives)
        for (int i = 0; i < p.riders.size(); i++) {
            Entity e = p.riders.get(i);
            if (!e.isAlive()) continue;
            Vec3 at = world(p, p.riderAt.get(i), true);
            e.teleportTo(at.x, at.y, at.z);
            e.setDeltaMovement(Vec3.ZERO);
            e.fallDistance = 0;
            e.hurtMarked = true;
        }
    }

    private static void letGoRiders(Piece p, Vec3 velocity) {
        for (Entity e : p.riders) {
            e.setDeltaMovement(velocity.scale(0.8));
            e.hurtMarked = true;
        }
    }

    // ------------------------------------------------------------------ telling the clients

    /** What a piece is told apart by on the clients: its owner, while their hands hold it; its own key once let go. */
    private static int key(ServerPlayer player, Piece p) {
        return p.key != 0 ? p.key : player.getId();
    }

    /**
     * Pieces their owners' hands have let go of, going their own way (flying on, landing, the hands fading
     * off them): its owner is free to take another meanwhile.
     */
    private static final Map<UUID, List<Piece>> LOOSE = new HashMap<>();
    private static int nextKey = Integer.MIN_VALUE / 2;

    /** Let go of: told apart from its owner's hands from now on, and on its way by itself. */
    private static void loosen(ServerPlayer player, Piece p) {
        PIECES.remove(player.getUUID(), p);
        p.key = nextKey++;
        if (nextKey > -1_000_000) nextKey = Integer.MIN_VALUE / 2;
        LOOSE.computeIfAbsent(player.getUUID(), k -> new ArrayList<>()).add(p);
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new io.github.miguellopesdel.rangi.network.UprootLoosePacket(player.getId(), p.key));
    }

    /** A tick of each piece let go of: on its way, and once its hands are gone and it has landed, gone. */
    private static void tickLoose(ServerLevel level, ServerPlayer player, long now) {
        List<Piece> loose = LOOSE.get(player.getUUID());
        if (loose == null) return;
        for (var it = loose.iterator(); it.hasNext(); ) {
            Piece q = it.next();
            if (q.stage == Stage.DONE && q.handsGone >= 0 && now - q.handsGone > GROW) {
                it.remove();
                sync(player, q, now);
                continue;
            }
            LimboProtection.push(player);
            try {
                step(level, player, q, now);
            } finally {
                LimboProtection.pop();
            }
            carryRiders(q);
            sync(player, q, now);
        }
        if (loose.isEmpty()) LOOSE.remove(player.getUUID());
    }

    /** Pieces let go of, gone at once (their owner gone, or out of this world). */
    private static void dropLoose(ServerPlayer player) {
        List<Piece> loose = LOOSE.remove(player.getUUID());
        if (loose == null) return;
        long now = player.level().getGameTime();
        for (Piece q : loose) {
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), UprootPiecePacket.gone(q.key));
            q.released = true;
            q.stage = Stage.DONE;
            q.handsGone = now - GROW - 1;
            sync(player, q, now);
        }
    }

    private static void sync(ServerPlayer player, Piece p, long now) {
        float grow = (float) (p.handsGone >= 0 ? Mth.clamp(1 - (now - p.handsGone) / (double) GROW, 0, 1)
                : Mth.clamp((now - p.born) / (double) GROW, 0, 1));
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new UprootMovePacket(key(player, p), p.pos, (float) p.yaw, (float) p.pitch, (float) p.roll, (float) p.scale, p.kick,
                        p.stage == Stage.HOLD ? p.fate.ordinal() : -1, p.stage.ordinal(), grow, p.released,
                        p.crush, (float) Mth.clamp(1 - p.timer / (double) p.crushTicks, 0, 1)));
        p.kick = 0;
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            dismiss(p);
            SCOPES.remove(p.getUUID());
        }
    }

    /** The world closing: nothing of it kept for the next (pieces, crushings' rests, ways of crushing). */
    @SubscribeEvent
    public static void stopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        PIECES.clear();
        LOOSE.clear();
        LATE.clear();
        LAST_CRUSH.clear();
        SCOPES.clear();
    }
}
