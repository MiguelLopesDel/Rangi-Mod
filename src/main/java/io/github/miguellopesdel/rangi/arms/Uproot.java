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
    public enum Scope { BLOCK, SET, STRUCTURE }
    public enum Fate { PLACE, HURL, CRUSH, SLAM, RETURN }
    private enum Stage { REACH, TEAR, RISE, HOLD, CARRY, LOWER, WIND, FLY, SQUEEZE, RAISE, DROP, DONE }

    /** The most blocks one piece is; how far a set or a structure is followed from where it is taken. */
    public static final int MOST = 16384, SPAN = 48, HEIGHT = 64;
    private static final int GROW = 12, HOLD_MAX = 20 * 60 * 5;

    private static final class Piece {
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

    }

    private static final Map<UUID, Piece> PIECES = new HashMap<>();
    private static boolean listening;

    private Uproot() {
    }

    public static void listen() {
        if (listening) return;
        listening = true;
        MinecraftForge.EVENT_BUS.register(Uproot.class);
    }

    public static int key(int owner) {
        return -owner - 4_000_000;
    }

    public static boolean holding(ServerPlayer player) {
        Piece p = PIECES.get(player.getUUID());
        return p != null && canExecuteFate(p.stage.ordinal(), p.released);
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
        var hit = level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(128)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK) {
            player.displayClientMessage(Component.translatable("rangi.uproot.nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        Scope scope = scope(player);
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

    /** B: the next fate. */
    public static void cycle(ServerPlayer player) {
        Piece p = PIECES.get(player.getUUID());
        if (p == null || p.stage != Stage.HOLD) return;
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
        Piece p = PIECES.remove(player.getUUID());
        if (p == null) return;
        // what is still held is not lost: it is put back where it came from
        if (p.stage.ordinal() >= Stage.RISE.ordinal() && !p.states.isEmpty() && p.stage != Stage.FLY && p.stage != Stage.DONE) {
            place(player.serverLevel(), player, p, p.origin, 0);
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), UprootPiecePacket.gone(player.getId()));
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
        p.fate = fate;
        switch (fate) {
            case PLACE, RETURN -> { p.stage = Stage.CARRY; p.timer = 200; }
            case HURL -> { p.stage = Stage.WIND; p.timer = 10; }
            case CRUSH -> { p.stage = Stage.SQUEEZE; p.timer = 26; }
            case SLAM -> { p.stage = Stage.RAISE; p.timer = 16; p.target = Vec3.atBottomCenterOf(aimed(player, p)); }
        }
    }

    /** Where its owner looks, on the ground (the place its origin block would be set on). */
    private static BlockPos aimed(ServerPlayer player, Piece p) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        double far = 24 + p.radius * 2;
        var hit = level.clip(new ClipContext(eye, eye.add(look.scale(160)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        Vec3 at = hit.getType() == HitResult.Type.MISS ? eye.add(look.scale(far))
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
    }

    private static void step(ServerLevel level, ServerPlayer player, Piece p, long now) {
        double yawTo = p.turns * Math.PI / 2;
        switch (p.stage) {
            case REACH -> { // the hands come out of the air and take it by its edges; the ground cracks
                double t = 1 - p.timer / 14.0;
                crack(level, p, t);
                if (now % 3 == 0) level.playSound(null, p.origin, SoundEvents.ROOTED_DIRT_BREAK, SoundSource.PLAYERS, 1.4F, 0.5F + (float) t * 0.3F);
                if (--p.timer <= 0) p.stage = Stage.TEAR;
            }
            case TEAR -> { // torn out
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
                double t = 1 - p.timer / 24.0;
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
                    p.pos = player.getEyePosition().add(look.scale(3 + p.radius)).add(0, -(p.maxY + 1) * 0.5, 0);
                    // thrown as hard as the arms throw something so heavy, to land where its owner aims
                    double mass = Ballistics.mass(p.states);
                    Vec3 middle = middle(p);
                    Vec3 velocity = Ballistics.aim(middle, Ballistics.aimedPoint(player), Ballistics.launchSpeed(mass) / Ballistics.TICK);
                    p.body = new Ballistics.Body(middle, velocity, mass, size(p));
                    p.velocity = velocity;
                    p.spinAxis = look.cross(new Vec3(0, 1, 0));
                    if (p.spinAxis.lengthSqr() < 1e-4) p.spinAxis = new Vec3(1, 0, 0);
                    p.spinAxis = p.spinAxis.normalize();
                    p.spin = 0.45 / Math.max(1, Math.sqrt(p.radius));
                    p.travelled = 0;
                    level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 3.0F, 0.5F);
                    level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1.6F, 1.6F);
                    level.sendParticles(ParticleTypes.SONIC_BOOM, p.pos.x, p.pos.y, p.pos.z, 1, 0, 0, 0, 0);
                    p.kick = 0.6F;
                    letGoRiders(p, p.velocity);
                    release(p, now); // the hands let go and fade; the piece flies on
                    p.timer = 120;
                }
            }
            case FLY -> fly(level, player, p, now);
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
                    smash(level, player, p, b.pos, b.energy(), now);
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
                UprootPiecePacket.of(player.getId(), p.origin, p.states, p.local));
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
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), UprootPiecePacket.gone(player.getId()));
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

    private static void squeeze(ServerLevel level, ServerPlayer player, Piece p, long now) {
        double t = 1 - p.timer / 26.0;
        // the hands close in on it as it gives, shaking, smaller and smaller
        p.scale = Math.max(0.05, 1 - ease(t) * 0.95);
        p.pitch = Math.sin(now * 1.7) * 0.05 * t;
        p.roll = Math.cos(now * 2.3) * 0.05 * t;
        if (p.timer % 3 == 0 && !p.states.isEmpty()) {
            BlockState s = p.states.get(level.random.nextInt(p.states.size()));
            level.playSound(null, BlockPos.containing(p.pos), s.getSoundType().getBreakSound(), SoundSource.PLAYERS, 2.0F, 0.5F + (float) t * 0.4F);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), p.pos.x, p.pos.y + (p.maxY + 1) * 0.5 * p.scale, p.pos.z,
                    (int) (10 + t * 30), p.radius * p.scale * 0.6, p.radius * p.scale * 0.6, p.radius * p.scale * 0.6, 0.1);
        }
        for (Entity e : p.riders) if (e instanceof LivingEntity l) l.hurt(level.damageSources().playerAttack(player), 4 + (float) t * 30);
        p.kick = Math.max(p.kick, (float) (0.1 + t * 0.3));
        if (--p.timer > 0) return;
        // gone to what it drops, carried to its owner
        Vec3 at = p.pos.add(0, (p.maxY + 1) * 0.5 * p.scale, 0);
        for (int i = 0; i < Math.min(40, p.states.size()); i++) {
            BlockState s = p.states.get(level.random.nextInt(p.states.size()));
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), at.x, at.y, at.z, 12, 0.6, 0.6, 0.6, 0.45);
        }
        level.playSound(null, BlockPos.containing(at), SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 1.2F, 1.4F);
        level.playSound(null, BlockPos.containing(at), SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 1.0F, 1.6F);
        drops(level, player, p, at);
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), UprootPiecePacket.gone(player.getId()));
        p.states.clear();
        p.riders.clear();
        p.kick = 0.8F;
        release(p, now);
    }

    /** What all of it drops, broken as with its owner's tool if that is right for it (else as with the best pickaxe), and what it held. */
    private static void drops(ServerLevel level, ServerPlayer player, Piece p, Vec3 at) {
        ItemStack own = player.getMainHandItem();
        List<ItemStack> merged = new ArrayList<>();
        int experience = 0;
        BlockPos here = BlockPos.containing(at);
        for (int i = 0; i < p.states.size(); i++) {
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
            level.sendParticles(ParticleTypes.CLOUD, at.x, at.y, at.z, 4, 0.3, 0.3, 0.3, 0.02);
            level.sendParticles(ParticleTypes.SWEEP_ATTACK, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        }
        // the air torn louder the faster it goes
        if (now % 6 == 0) level.playSound(null, BlockPos.containing(at), SoundEvents.ELYTRA_FLYING, SoundSource.PLAYERS,
                (float) Math.min(3, 0.5 + p.body.speed() / 40), 1.8F);
        if (step.stopped != null) {
            smash(level, player, p, p.body.pos, p.body.energy(), now);
            return;
        }
        if (p.body.ticks > 600 || at.y < level.getMinBuildHeight() - 16) smash(level, player, p, at, p.body.energy(), now);
    }

    /** A tick of its flight as a body, the piece moved with it; what it breaks through bursting about it. */
    private static Ballistics.Step fly(ServerLevel level, ServerPlayer player, Piece p) {
        Vec3 before = p.body.pos;
        Ballistics.Step step = Ballistics.step(level, player, p.body, e -> e == player || p.riders.contains(e));
        p.pos = p.pos.add(p.body.pos.subtract(before));
        p.velocity = p.body.velocity;
        p.travelled = p.body.travelled;
        if (!step.broke.isEmpty()) {
            Vec3 at = p.body.pos;
            for (int i = 0; i < Math.min(6, step.broke.size()); i++)
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, step.broke.get(level.random.nextInt(step.broke.size()))),
                        at.x, at.y, at.z, 10, p.body.radius * 0.6, p.body.radius * 0.6, p.body.radius * 0.6, 0.3);
            level.playSound(null, BlockPos.containing(at), step.broke.get(0).getSoundType().getBreakSound(), SoundSource.PLAYERS,
                    (float) Math.min(3, 1 + step.broke.size() * 0.05), 0.6F);
        }
        return step;
    }

    /** Its middle, where it is now (as it is turned about its pivot). */
    private static Vec3 middle(Piece p) {
        Vec3 centre = new Vec3((p.minX + p.maxX) * 0.5, (p.maxY + 1) * 0.5, (p.minZ + p.maxZ) * 0.5);
        return world(p, centre, true);
    }

    /** How big it is, as a ball that strikes what it strikes: as big as its bounds, all of it. */
    private static double size(Piece p) {
        double volume = (p.maxX - p.minX + 1) * (double) (p.maxY + 1) * (p.maxZ - p.minZ + 1);
        return Math.max(0.5, 0.5 * Math.cbrt(volume)) * p.scale;
    }

    /** It strikes: the ground bursts open, what is near is thrown off, and it breaks up into the air. */
    private static void smash(ServerLevel level, ServerPlayer player, Piece p, Vec3 at, double energy, long now) {
        int size = Math.max(1, p.states.size());
        if (p.states.isEmpty()) p.states.add(net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState());
        // as wide as the energy it has left opens it; what is about it struck by that energy
        int radius = (int) Math.round(Ballistics.burst(level, player, at, energy, e -> e == player || p.riders.contains(e)));
        BlockPos centre = BlockPos.containing(at);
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
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), UprootPiecePacket.gone(player.getId()));
        p.states.clear();
        p.pos = at;
        p.kick = Ballistics.shake(energy);
        p.stage = Stage.DONE;
        if (p.handsGone < 0) p.handsGone = now;
        p.released = true;
    }

    // ------------------------------------------------------------------ what rides on it

    private static void carryRiders(Piece p) {
        if (p.riders.isEmpty()) return;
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

    private static void sync(ServerPlayer player, Piece p, long now) {
        float grow = (float) (p.handsGone >= 0 ? Mth.clamp(1 - (now - p.handsGone) / (double) GROW, 0, 1)
                : Mth.clamp((now - p.born) / (double) GROW, 0, 1));
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new UprootMovePacket(player.getId(), p.pos, (float) p.yaw, (float) p.pitch, (float) p.roll, (float) p.scale, p.kick,
                        p.stage == Stage.HOLD ? p.fate.ordinal() : -1, p.stage.ordinal(), grow, p.released));
        p.kick = 0;
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            dismiss(p);
            SCOPES.remove(p.getUUID());
        }
    }
}
