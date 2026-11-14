package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.arms.Contact;
import io.github.miguellopesdel.rangi.arms.HandShape;
import io.github.miguellopesdel.rangi.arms.ManifestArms;
import io.github.miguellopesdel.rangi.arms.Uproot;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.SelectVariantPacket;
import io.github.miguellopesdel.rangi.network.UprootMovePacket;
import io.github.miguellopesdel.rangi.network.UprootPiecePacket;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The pieces of the world torn up by arms, as their owners' clients see them: built once into a
 * mesh of their own (faces inside them left out) and drawn where they are, turned and sized, eased
 * from one tick to the next; the ground shaking where they are torn out and where they strike. And,
 * for one's own arms, the outline of what would be torn up, and how much (R changes it).
 */
public final class ClientUproot {
    static final class Piece {
        final Map<RenderType, VertexBuffer> meshes = new LinkedHashMap<>();
        UprootMovePacket prev, last;
        long at;
        /** Its bounds about its pivot (in blocks), where it came from, and (while it is still in the ground) its blocks there. */
        int minX, maxX, minZ, maxZ, maxY, minY;
        /** Being crushed: which of its own level ways it is crushed across (0 x, 2 z; -1 not yet worked out), which way along it is its owner's right, and which way the other is away from them. */
        int crushAxis = -1, crushSide = 1, crushAway = 1;
        /** Its blocks as they came (states, and where each is in its own grid), kept for breaking it up block by block. */
        BlockState[] states = new BlockState[0];
        BlockPos[] cells = new BlockPos[0];
        /** Being crushed: the order its blocks break in, which have, how many are shown broken, and what its hands bear on (see {@link CrushHands}). */
        int[] crushOrder;
        java.util.BitSet crushGone;
        int crushShown, crushMeasured = -1;
        double[] crushTarget, crushContact;
        long crushContactAt;
        /** Its blocks being made into a mesh again (without those broken), away from the drawing; and whether again once that is done. */
        java.util.concurrent.CompletableFuture<Map<RenderType, BufferBuilder.RenderedBuffer>> remeshing;
        boolean remeshAgain;
        BlockPos origin = BlockPos.ZERO;
        final it.unimi.dsi.fastutil.longs.LongOpenHashSet blocks = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        /** When it came out of the ground; where it was when its hands let go (they fade there). */
        long tornAt = -1;
        Pose letGo;
        /** Its blocks in its own grid (a block at x,y,z fills x..x+1 and so on); how its hands take it, once worked out; whether they may hold it as it stands. */
        final it.unimi.dsi.fastutil.longs.LongOpenHashSet local = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        private it.unimi.dsi.fastutil.longs.LongOpenHashSet columns;
        private int columnsOf = -1;
        /**
         * A whole mountain: its hands take a coarse copy of it (its `local` blocks are cells this many blocks
         * a side), and its own blocks are drawn from a mesh of its surface made away from the drawing.
         */
        io.github.miguellopesdel.rangi.arms.Mountain mountain;
        int cell = 1;
        java.util.concurrent.CompletableFuture<Map<RenderType, BufferBuilder.RenderedBuffer>> meshing;
        /** Its sections still to be copied (a few each frame, so taking it never stops the game), and those copied. */
        it.unimi.dsi.fastutil.longs.LongArrayList toCopy;
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<net.minecraft.world.level.chunk.PalettedContainer<BlockState>> copies;
        private Contact.Voxels voxels;
        private int voxelsOf = -1;
        /** The last fitting of each hand to the world: what went in, against what, and what came out. */
        HandShape.Pose[] fitIn, fitOut;
        Object fitWorld;
        long fitSeen;

        /** Its blocks as a dense grid (in its grid space), made once for as many blocks as it has. */
        Contact.Voxels voxels() {
            if (voxels == null || voxelsOf != local.size()) {
                voxels = new Contact.Voxels(local);
                voxelsOf = local.size();
            }
            return voxels;
        }

        /** Its columns, seen from above (x and z of its blocks, y 0), worked out once for as many blocks as it has. */
        it.unimi.dsi.fastutil.longs.LongOpenHashSet columns() {
            if (columns == null || columnsOf != local.size()) {
                columns = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
                for (long packed : local) columns.add(net.minecraft.core.BlockPos.asLong(net.minecraft.core.BlockPos.getX(packed), 0, net.minecraft.core.BlockPos.getZ(packed)));
                columnsOf = local.size();
            }
            return columns;
        }
        List<UprootHands.Plan> plans;
        Boolean holdFree;
        /** When its hands began to go over from tearing it out to holding it (once it was out far enough). */
        long holdFrom = -1;
        /** How far round (from above it to under it) a hand bearing it in its palm has gone. */
        double round;
        long roundAt;
        /** Its hands as they were last drawn (each steadied from that). */
        HandShape.Pose[] drawn;
        /** When its hands began going back round on top of it (to set it down), if they are. */
        long backFrom = -1;
        /** Its ways of being taken, being worked out. */
        java.util.concurrent.CompletableFuture<List<UprootHands.Plan>> planning;

        void close() {
            for (VertexBuffer b : meshes.values()) b.close();
            meshes.clear();
            remeshAgain = false;
            if (remeshing != null) {
                var pending = remeshing;
                remeshing = null;
                pending.whenComplete((made, failed) -> {
                    if (made != null) Minecraft.getInstance().execute(() -> {
                        for (BufferBuilder.RenderedBuffer b : made.values()) b.release();
                        CRUSH_MESHING.release();
                    });
                });
            }
            // a mesh still being made: let go of once made (and its builders freed for the next)
            if (meshing != null) {
                var pending = meshing;
                meshing = null;
                pending.whenComplete((made, failed) -> {
                    // (a making that failed has let its builders go already)
                    if (made != null) Minecraft.getInstance().execute(() -> {
                        for (BufferBuilder.RenderedBuffer b : made.values()) b.release();
                        MOUNTAIN_MESHING.release();
                    });
                });
            }
        }
    }

    /** Where a piece is and how it is turned and sized. */
    record Pose(Vec3 pos, float yaw, float pitch, float roll, float scale) {
        Vec3 turn(Vec3 v) {
            v = rot(v, 2, roll);
            v = rot(v, 0, pitch);
            return rot(v, 1, yaw);
        }

        Vec3 world(Vec3 local) {
            return pos.add(turn(local.scale(scale)));
        }

        /** The way back: a direction in the world as it lies in the piece. */
        Vec3 unturn(Vec3 v) {
            v = rot(v, 1, -yaw);
            v = rot(v, 0, -pitch);
            return rot(v, 2, -roll);
        }

        /** The way back: a point in the world, where it is about the piece's pivot. */
        Vec3 local(Vec3 world) {
            return unturn(world.subtract(pos)).scale(1 / scale);
        }

        private static Vec3 rot(Vec3 v, int axis, double a) {
            double c = Math.cos(a), s = Math.sin(a);
            return switch (axis) {
                case 0 -> new Vec3(v.x, v.y * c - v.z * s, v.y * s + v.z * c);
                case 1 -> new Vec3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c);
                default -> new Vec3(v.x * c - v.y * s, v.x * s + v.y * c, v.z);
            };
        }
    }

    private static final Map<Integer, Piece> PIECES = new HashMap<>();
    /**
     * Where meshes are made, kept and used again: a builder's memory lies outside what is collected, so a new
     * one for every piece taken would be lost each time. One set for pieces (made on the spot), one for
     * mountains (made away from the drawing, one at a time, held until what was made is handed over).
     */
    private static final Map<RenderType, BufferBuilder> BUILDERS = new HashMap<>(), MOUNTAIN_BUILDERS = new HashMap<>();
    private static final java.util.concurrent.Semaphore MOUNTAIN_MESHING = new java.util.concurrent.Semaphore(1);
    /** Where pieces being broken up are meshed again (away from the drawing, one at a time). */
    private static final Map<RenderType, BufferBuilder> CRUSH_BUILDERS = new HashMap<>();
    private static final java.util.concurrent.Semaphore CRUSH_MESHING = new java.util.concurrent.Semaphore(1);
    private static final ClientArms.Frame FRAME = new ClientArms.Frame();
    /** How much one's own arms take next (the server is told whenever it changes). */
    private static int scope;
    private static List<BlockPos> outline = List.of();
    private static BlockPos outlinedAt;
    private static int outlinedScope = -1;
    private static long outlinedTick;

    private ClientUproot() {
    }

    // ------------------------------------------------------------------ from the server

    public static void accept(UprootPiecePacket packet) {
        Piece piece = PIECES.get(packet.owner());
        if (packet.states().length == 0) { // its blocks are gone (set down, crushed, broken up): its hands may still be fading
            if (piece != null) {
                piece.close();
                piece.blocks.clear();
            }
            return;
        }
        if (piece == null || piece.last!=null && piece.last.released()) {
            if(piece!=null)piece.close();
            piece = new Piece();
            PIECES.put(packet.owner(), piece);
        }
        piece.close();
        build(piece, packet);
    }

    /**
     * A whole mountain taken: found again here, in the world as this client has it; its hands given a coarse
     * copy of it to hold; its surface made into a mesh away from the drawing, from a copy of its sections.
     */
    public static void acceptMountain(io.github.miguellopesdel.rangi.network.UprootMountainPacket packet) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        // the very mountain the server found (not found again here: this world may be loaded farther out)
        var m = io.github.miguellopesdel.rangi.arms.Mountain.of(packet.at().getX(), packet.at().getZ(), packet.columns());
        if (m.empty()) return;
        Piece old = PIECES.remove(packet.owner());
        if (old != null) old.close();
        Piece piece = new Piece();
        piece.mountain = m;
        piece.cell = m.cell();
        piece.origin = m.origin();
        piece.minX = piece.minZ = Integer.MAX_VALUE;
        piece.maxX = piece.maxZ = piece.maxY = Integer.MIN_VALUE;
        for (long cell : m.proxy()) {
            piece.local.add(cell);
            piece.minX = Math.min(piece.minX, BlockPos.getX(cell));
            piece.maxX = Math.max(piece.maxX, BlockPos.getX(cell));
            piece.minZ = Math.min(piece.minZ, BlockPos.getZ(cell));
            piece.maxZ = Math.max(piece.maxZ, BlockPos.getZ(cell));
            piece.maxY = Math.max(piece.maxY, BlockPos.getY(cell));
        }
        if (piece.local.isEmpty()) return;
        PIECES.put(packet.owner(), piece);
        // its sections copied as they are now (it is torn out of the world soon: the server waits for that),
        // a few each frame, then meshed elsewhere
        piece.toCopy = new it.unimi.dsi.fastutil.longs.LongArrayList();
        piece.copies = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        for (int cx = m.minX >> 4; cx <= m.maxX >> 4; cx++)
            for (int cz = m.minZ >> 4; cz <= m.maxZ >> 4; cz++)
                for (int sy = m.base >> 4; sy <= m.top >> 4; sy++) piece.toCopy.add(net.minecraft.core.SectionPos.asLong(cx, sy, cz));
    }

    /** Copies so many of a mountain's sections as fit in a few milliseconds; once all are, sets its mesh making. */
    private static void copySome(Piece piece, net.minecraft.client.multiplayer.ClientLevel level) {
        long until = System.nanoTime() + 6_000_000L;
        var m = piece.mountain;
        while (!piece.toCopy.isEmpty() && System.nanoTime() < until) {
            long key = piece.toCopy.removeLong(piece.toCopy.size() - 1);
            int cx = net.minecraft.core.SectionPos.x(key), sy = net.minecraft.core.SectionPos.y(key), cz = net.minecraft.core.SectionPos.z(key);
            var chunk = level.getChunkSource().getChunk(cx, cz, false);
            if (chunk == null) continue;
            int index = level.getSectionIndexFromSectionY(sy);
            if (index < 0 || index >= chunk.getSections().length) continue;
            var section = chunk.getSection(index);
            if (section.hasOnlyAir()) continue;
            piece.copies.put(key, section.getStates().copy());
        }
        if (!piece.toCopy.isEmpty()) return;
        var copies = piece.copies;
        BlockPos origin = piece.origin;
        piece.toCopy = null;
        piece.copies = null;
        piece.meshing = java.util.concurrent.CompletableFuture.supplyAsync(() -> meshMountain(m, origin, copies), Util.backgroundExecutor());
    }

    /** A mountain's blocks, from copies of its sections: air outside it (so its whole outside shows). */
    private static final class MountainBlocks implements BlockAndTintGetter {
        final io.github.miguellopesdel.rangi.arms.Mountain mountain;
        final BlockPos origin;
        final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<net.minecraft.world.level.chunk.PalettedContainer<BlockState>> copies;
        static final BlockState AIR = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();

        MountainBlocks(io.github.miguellopesdel.rangi.arms.Mountain mountain, BlockPos origin,
                       it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<net.minecraft.world.level.chunk.PalettedContainer<BlockState>> copies) {
            this.mountain = mountain;
            this.origin = origin;
            this.copies = copies;
        }

        /** The block at a world position, if it is part of the mountain. */
        BlockState at(int x, int y, int z) {
            if (!mountain.has(x, y, z)) return AIR;
            var c = copies.get(net.minecraft.core.SectionPos.asLong(x >> 4, y >> 4, z >> 4));
            return c == null ? AIR : c.get(x & 15, y & 15, z & 15);
        }

        @Override public BlockState getBlockState(BlockPos pos) {
            return at(origin.getX() + pos.getX(), origin.getY() + pos.getY(), origin.getZ() + pos.getZ());
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public int getHeight() { return 4096; }
        @Override public int getMinBuildHeight() { return -2048; }
        @Override public float getShade(Direction direction, boolean shade) {
            var level = Minecraft.getInstance().level;
            return level == null ? 1 : level.getShade(direction, shade);
        }
        @Override public LevelLightEngine getLightEngine() { return Minecraft.getInstance().level.getLightEngine(); }
        @Override public int getBrightness(LightLayer layer, BlockPos pos) { return layer == LightLayer.SKY ? 15 : 0; }
        @Override public int getRawBrightness(BlockPos pos, int dark) { return 15 - dark; }
        @Override public int getBlockTint(BlockPos pos, ColorResolver resolver) {
            var level = Minecraft.getInstance().level;
            return level == null ? -1 : level.getBlockTint(origin.offset(pos), resolver);
        }
    }

    /**
     * The mesh of a mountain: only its blocks that show (some side of them open to air, or to what does not
     * hide it), each with only the sides that show; millions of blocks inside it are passed over unseen.
     */
    private static Map<RenderType, BufferBuilder.RenderedBuffer> meshMountain(io.github.miguellopesdel.rangi.arms.Mountain m, BlockPos origin,
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<net.minecraft.world.level.chunk.PalettedContainer<BlockState>> copies) {
        MOUNTAIN_MESHING.acquireUninterruptibly();
        try {
            return meshMountainHeld(m, origin, copies);
        } catch (RuntimeException | Error failed) {
            MOUNTAIN_MESHING.release();
            throw failed;
        }
    }

    private static Map<RenderType, BufferBuilder.RenderedBuffer> meshMountainHeld(io.github.miguellopesdel.rangi.arms.Mountain m, BlockPos origin,
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<net.minecraft.world.level.chunk.PalettedContainer<BlockState>> copies) {
        var dispatcher = Minecraft.getInstance().getBlockRenderer();
        MountainBlocks blocks = new MountainBlocks(m, origin, copies);
        Map<RenderType, BufferBuilder> builders = new LinkedHashMap<>();
        RandomSource random = RandomSource.create();
        PoseStack pose = new PoseStack();
        BlockPos.MutableBlockPos local = new BlockPos.MutableBlockPos();
        int[] cols = m.columnList();
        int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int c = 0; c < cols.length; c += 4) {
            int x = cols[c], z = cols[c + 1];
            for (int y = cols[c + 2]; y <= cols[c + 3]; y++) {
                BlockState s = blocks.at(x, y, z);
                if (s.isAir() || s.getRenderShape() != RenderShape.MODEL) continue;
                boolean shows = false;
                for (int[] d : sides) {
                    BlockState n = blocks.at(x + d[0], y + d[1], z + d[2]);
                    if (n.isAir() || !n.canOcclude()) {
                        shows = true;
                        break;
                    }
                }
                if (!shows) continue;
                local.set(x - origin.getX(), y - origin.getY(), z - origin.getZ());
                var model = dispatcher.getBlockModel(s);
                long seed = s.getSeed(new BlockPos(x, y, z));
                random.setSeed(seed);
                for (RenderType type : model.getRenderTypes(s, random, ModelData.EMPTY)) {
                    BufferBuilder builder = builders.computeIfAbsent(type, t -> {
                        BufferBuilder b = MOUNTAIN_BUILDERS.computeIfAbsent(t, u -> new BufferBuilder(1 << 20));
                        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
                        return b;
                    });
                    pose.pushPose();
                    pose.translate(local.getX(), local.getY(), local.getZ());
                    random.setSeed(seed);
                    dispatcher.renderBatched(s, local.immutable(), blocks, pose, builder, true, random, ModelData.EMPTY, type);
                    pose.popPose();
                }
            }
        }
        Map<RenderType, BufferBuilder.RenderedBuffer> out = new LinkedHashMap<>();
        for (Map.Entry<RenderType, BufferBuilder> e : builders.entrySet()) out.put(e.getKey(), e.getValue().end());
        return out;
    }

    /** A pose seen in the coarse copy of a mountain its hands hold (cells `cell` blocks a side), where it is now. */
    static Pose coarse(Pose at, int cell) {
        if (cell <= 1) return at;
        return new Pose(at.world(new Vec3((cell - 1) * 0.5, 0, (cell - 1) * 0.5)), at.yaw(), at.pitch(), at.roll(), at.scale() * cell);
    }

    /** A piece let go of by its owner's hands: told apart by its own key from now on (see Uproot.loosen). */
    public static void loose(io.github.miguellopesdel.rangi.network.UprootLoosePacket packet) {
        Piece piece = PIECES.remove(packet.owner());
        if (piece == null) return;
        Piece old = PIECES.put(packet.key(), piece);
        if (old != null && old != piece) old.close();
    }

    public static void move(UprootMovePacket packet) {
        if (packet.kick() > 0) ClientShake.kick(packet.pos(), packet.kick());
        Piece piece = PIECES.get(packet.owner());
        if (piece == null) return;
        long now = Util.getMillis();
        if (packet.stage() >= 2 && piece.tornAt < 0) {
            piece.tornAt = now;
            piece.blocks.clear();
        }
        if (packet.released() && piece.letGo == null) piece.letGo = pose(piece, now);
        piece.prev = piece.last == null ? packet : piece.last;
        piece.last = packet;
        piece.at = now;
        // its hands are gone: so is it (whether or not its blocks were ever torn out)
        if (packet.released() && packet.grow() <= 0 && packet.stage() != 7) {
            piece.close();
            PIECES.remove(packet.owner());
        }
    }

    private static Pose pose(Piece p, long now) {
        float t = Math.min(1, (now - p.at) / 50F);
        UprootMovePacket a = p.prev, b = p.last;
        return new Pose(a.pos().lerp(b.pos(), t), a.yaw() + (b.yaw() - a.yaw()) * t, a.pitch() + (b.pitch() - a.pitch()) * t,
                a.roll() + (b.roll() - a.roll()) * t, a.scale() + (b.scale() - a.scale()) * t);
    }

    /** Identity stays stable as the same piece is extracted and lifted. */
    public static Object voiceContext() {
        var player = Minecraft.getInstance().player;
        return player == null ? null : PIECES.get(player.getId());
    }
    public static boolean voiceSelectable() {
        Object value = voiceContext();
        if (!(value instanceof Piece p)) return false;
        return p.last == null || Uproot.canChooseFate(p.last.stage(), p.last.released());
    }

    /** Acknowledged scope chosen through the voice input. */
    public static void voiceScope(int value) { if (value >= 0 && value < Uproot.Scope.values().length) scope = value; }

    /** Whether one's own arms hold a piece and wait to be told what to do with it. */
    public static boolean ownHolding() {
        var mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        Piece p = PIECES.get(mc.player.getId());
        return p != null && p.last != null && p.last.fate() >= 0;
    }

    /** Whether one's own arms are on a piece at all (taking it up, holding it, doing with it what was chosen). */
    public static boolean ownBusy() {
        var mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        Piece p = PIECES.get(mc.player.getId());
        return p != null && (p.last == null || !p.last.released());
    }

    public static int fate() {
        var mc = Minecraft.getInstance();
        Piece p = mc.player == null ? null : PIECES.get(mc.player.getId());
        return p == null || p.last == null ? 0 : Math.max(0, p.last.fate());
    }

    /**
     * The mouse wheel (or a touchpad's scrolling), while one's own arms hold a piece: up sends it
     * farther out along the aim, down brings it nearer (each step a share of how far it is, so it
     * moves alike near and far). Returns whether the wheel was taken for it (and not for the hotbar).
     */
    public static boolean scroll(double delta) {
        var mc = Minecraft.getInstance();
        // (a piece of the world held, or a creature held by the single hand)
        if (mc.screen != null || delta == 0 || !(chosen() && ownHolding() || ClientGrasp.ownHolding())) return false;
        RangiNetwork.CHANNEL.sendToServer(new io.github.miguellopesdel.rangi.network.UprootReachPacket((float) Math.pow(1.15, delta)));
        return true;
    }

    /** R: how much is taken next (a block, a set, a structure). */
    /** How much tearing up takes (a block, a set, a structure, a mountain). */
    public static int scope() {
        return scope;
    }

    /** Whether one's own arms are set to tear up a whole mountain (taken as a box marked with two small hands). */
    public static boolean mountainChosen() {
        return chosen() && scope == Uproot.Scope.MOUNTAIN.ordinal();
    }

    public static void cycleScope() {
        scope = (scope + 1) % Uproot.Scope.values().length;
        RangiNetwork.CHANNEL.sendToServer(new SelectVariantPacket(RangiAbility.ARMS.ordinal(), 500 + scope));
        var mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(Component.translatable("rangi.uproot.scope",
                Component.translatable("rangi.uproot.scope." + Uproot.Scope.values()[scope].name().toLowerCase(Locale.ROOT)))
                .withStyle(ChatFormatting.DARK_PURPLE), true);
        outlinedScope = -1;
    }

    /** Whether one's own arms are set to tear up the world (and so R chooses how much). */
    public static boolean chosen() {
        return ClientAbilityState.selected() == RangiAbility.ARMS
                && Math.floorMod(ClientAbilityState.mode(RangiAbility.ARMS), ManifestArms.MODES) == 7;
    }

    // ------------------------------------------------------------------ the mesh

    /** Its blocks as they stand together (for which faces show), lit as by the open sky, tinted as where they came from. */
    private static final class Blocks implements BlockAndTintGetter {
        final Map<Long, BlockState> states = new HashMap<>();
        final BlockPos origin;

        Blocks(BlockPos origin) {
            this.origin = origin;
        }

        @Override public BlockState getBlockState(BlockPos pos) {
            BlockState s = states.get(pos.asLong());
            return s == null ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState() : s;
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public int getHeight() { return 4096; }
        @Override public int getMinBuildHeight() { return -2048; }
        @Override public float getShade(Direction direction, boolean shade) {
            var level = Minecraft.getInstance().level;
            return level == null ? 1 : level.getShade(direction, shade);
        }
        @Override public LevelLightEngine getLightEngine() { return Minecraft.getInstance().level.getLightEngine(); }
        @Override public int getBrightness(LightLayer layer, BlockPos pos) { return layer == LightLayer.SKY ? 15 : 0; }
        @Override public int getRawBrightness(BlockPos pos, int dark) { return 15 - dark; }
        @Override public int getBlockTint(BlockPos pos, ColorResolver resolver) {
            var level = Minecraft.getInstance().level;
            return level == null ? -1 : level.getBlockTint(origin.offset(pos), resolver);
        }
    }

    private static void build(Piece piece, UprootPiecePacket packet) {
        var mc = Minecraft.getInstance();
        var dispatcher = mc.getBlockRenderer();
        int n = packet.states().length;
        Blocks blocks = new Blocks(packet.origin());
        BlockState[] states = new BlockState[n];
        BlockPos[] at = new BlockPos[n];
        piece.origin = packet.origin();
        piece.minX = piece.minZ = piece.minY = Integer.MAX_VALUE;
        piece.maxX = piece.maxZ = piece.maxY = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            states[i] = Block.stateById(packet.states()[i]);
            at[i] = new BlockPos(packet.local()[i * 3], packet.local()[i * 3 + 1], packet.local()[i * 3 + 2]);
            blocks.states.put(at[i].asLong(), states[i]);
            piece.minX = Math.min(piece.minX, at[i].getX());
            piece.maxX = Math.max(piece.maxX, at[i].getX());
            piece.minZ = Math.min(piece.minZ, at[i].getZ());
            piece.maxZ = Math.max(piece.maxZ, at[i].getZ());
            piece.maxY = Math.max(piece.maxY, at[i].getY());
            piece.minY = Math.min(piece.minY, at[i].getY());
            if (piece.tornAt < 0) piece.blocks.add(packet.origin().offset(at[i]).asLong());
        }
        // its own blocks, for its hands (worked out again only if they are not the same blocks)
        it.unimi.dsi.fastutil.longs.LongOpenHashSet own = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (int i = 0; i < n; i++) own.add(at[i].asLong());
        if (!own.equals(piece.local)) {
            piece.local.clear();
            piece.local.addAll(own);
            piece.plans = null;
            piece.holdFree = null;
            piece.holdFrom = -1;
            piece.planning = null;
            piece.drawn = null;
        }
        piece.states = states;
        piece.cells = at;
        piece.crushOrder = null;
        piece.crushGone = null;
        piece.crushShown = 0;
        upload(piece, meshOf(packet.origin(), states, at, null, BUILDERS));
    }

    /** Something for a block of a piece to stand in alone (every side of it shows): for drawing over it. */
    static BlockAndTintGetter alone(BlockPos origin) {
        return new Blocks(origin);
    }

    /** A mesh made handed to the card, in place of the one before. */
    private static void upload(Piece piece, Map<RenderType, BufferBuilder.RenderedBuffer> made) {
        for (VertexBuffer b : piece.meshes.values()) b.close();
        piece.meshes.clear();
        for (Map.Entry<RenderType, BufferBuilder.RenderedBuffer> e : made.entrySet()) {
            VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            buffer.bind();
            buffer.upload(e.getValue());
            VertexBuffer.unbind();
            piece.meshes.put(e.getKey(), buffer);
        }
    }

    /** The mesh of so many blocks (but those gone), with only the sides of each that show among the rest. */
    private static Map<RenderType, BufferBuilder.RenderedBuffer> meshOf(BlockPos origin, BlockState[] states, BlockPos[] at, java.util.BitSet gone,
                                                                         Map<RenderType, BufferBuilder> pool) {
        var dispatcher = Minecraft.getInstance().getBlockRenderer();
        int n = states.length;
        Blocks blocks = new Blocks(origin);
        for (int i = 0; i < n; i++) if (gone == null || !gone.get(i)) blocks.states.put(at[i].asLong(), states[i]);
        Map<RenderType, BufferBuilder> builders = new LinkedHashMap<>();
        RandomSource random = RandomSource.create();
        PoseStack pose = new PoseStack();
        for (int i = 0; i < n; i++) {
            if (gone != null && gone.get(i)) continue;
            BlockState s = states[i];
            if (s.getRenderShape() != RenderShape.MODEL) continue;
            var model = dispatcher.getBlockModel(s);
            long seed = s.getSeed(origin.offset(at[i]));
            random.setSeed(seed);
            for (RenderType type : model.getRenderTypes(s, random, ModelData.EMPTY)) {
                BufferBuilder builder = builders.computeIfAbsent(type, t -> {
                    BufferBuilder b = pool.computeIfAbsent(t, u -> new BufferBuilder(Math.max(256, n * 64)));
                    b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
                    return b;
                });
                pose.pushPose();
                pose.translate(at[i].getX(), at[i].getY(), at[i].getZ());
                random.setSeed(seed);
                dispatcher.renderBatched(s, at[i], blocks, pose, builder, true, random, ModelData.EMPTY, type);
                pose.popPose();
            }
        }
        Map<RenderType, BufferBuilder.RenderedBuffer> out = new LinkedHashMap<>();
        for (Map.Entry<RenderType, BufferBuilder> e : builders.entrySet()) out.put(e.getKey(), e.getValue().end());
        return out;
    }

    /**
     * Made into a mesh again, without the blocks broken off it: at once if it is small (no frame waits on a
     * few hundred blocks), else away from the drawing (one piece at a time; asked again meanwhile, again
     * once that is done, with what is gone by then).
     */
    static void remesh(Piece piece) {
        if (piece.states.length <= 400) {
            if (piece.remeshing == null) {
                upload(piece, meshOf(piece.origin, piece.states, piece.cells, piece.crushGone, BUILDERS));
                return;
            }
        }
        if (piece.remeshing != null || !CRUSH_MESHING.tryAcquire()) {
            piece.remeshAgain = true;
            return;
        }
        piece.remeshAgain = false;
        BlockPos origin = piece.origin;
        BlockState[] states = piece.states;
        BlockPos[] at = piece.cells;
        java.util.BitSet gone = (java.util.BitSet) piece.crushGone.clone();
        piece.remeshing = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                return meshOf(origin, states, at, gone, CRUSH_BUILDERS);
            } catch (RuntimeException | Error failed) {
                CRUSH_MESHING.release();
                throw failed;
            }
        }, Util.backgroundExecutor());
    }

    /** A mesh made away from the drawing, once made: handed to the card (and the builders freed for the next). */
    private static void remeshed(Piece piece) {
        if (piece.remeshing == null || !piece.remeshing.isDone()) {
            if (piece.remeshing == null && piece.remeshAgain && piece.crushGone != null) remesh(piece);
            return;
        }
        try {
            upload(piece, piece.remeshing.getNow(Map.of()));
            CRUSH_MESHING.release();
        } catch (RuntimeException failed) {
            // (made with an error: its builders already let go; the mesh before stays)
        }
        piece.remeshing = null;
        if (piece.remeshAgain && piece.crushGone != null) remesh(piece);
    }

    // ------------------------------------------------------------------ drawing

    public static void render(PoseStack pose, Camera camera, float partial) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Vec3 cam = camera.getPosition();
        // what this stage of the drawing was drawing into, and how: put back as it was at the end (the
        // blocks' and the outline's own ways of being drawn change it, and what comes after must not
        // find it changed: arms drawn into the wrong picture showed through the world)
        int target = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING);
        boolean depth = org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_DEPTH_TEST);
        try {
            if (!PIECES.isEmpty()) {
                long now = Util.getMillis();
                // the hands first, as the legion's arms are drawn (into the picture as this stage has it)
                FRAME.reset();
                boolean anyHands = false;
                for (Piece p : PIECES.values()) {
                    if (p.toCopy != null) copySome(p, mc.level);
                    // a mountain's mesh, once made away from the drawing, handed to the card here
                    if (p.meshing != null && p.meshing.isDone()) {
                        boolean made = false;
                        try {
                            for (Map.Entry<RenderType, BufferBuilder.RenderedBuffer> e : p.meshing.getNow(Map.of()).entrySet()) {
                                VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                                buffer.bind();
                                buffer.upload(e.getValue());
                                VertexBuffer.unbind();
                                p.meshes.put(e.getKey(), buffer);
                            }
                            made = true;
                        } catch (RuntimeException failed) {
                            // (its blocks are not drawn; its hands still are)
                        }
                        p.meshing = null;
                        // (the builders are free for the next mountain; a failed making let them go already)
                        if (made) MOUNTAIN_MESHING.release();
                    }
                    if (p.last == null || p.last.grow() <= 0) continue;
                    Pose at = pose(p, now);
                    // hidden arms: what they hold is seen, and breaks as it is crushed, the hands are not
                    if (ClientArms.hidden(p.last.owner())) {
                        if (MountainCrush.crushing(p)) continue;
                        if (CrushHands.crushing(p)) {
                            remeshed(p);
                            CrushHands.crumble(p, at, CrushHands.progress(p, now), mc.level);
                        }
                        continue;
                    }
                    Contact.Solid around=UprootContacts.world(mc.level,p);
                    if(p.planning==null&&p.plans==null) {
                        var level=mc.level;
                        it.unimi.dsi.fastutil.longs.LongOpenHashSet ownBlocks = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(p.blocks);
                        UprootHands.lookAround = () -> {
                            Contact.Solid seen = Contact.of(level);
                            return ownBlocks.isEmpty() ? seen : without(seen, ownBlocks);
                        };
                    }
                    // being crushed: broken up block by block as it is, its own hands (each of its own size) bearing
                    // on what is left of it; the hands that held it letting go as they come
                    if (MountainCrush.crushing(p)) {
                        // a mountain: crushed whole by hands as great as it, the hands that held it letting go as they come
                        double handover = Math.min(1, CrushHands.progress(p, now) / 0.12);
                        if (handover < 1)
                            hands(FRAME, p, coarse(at, p.cell), p.last.grow() * (1 - handover * handover * (3 - 2 * handover)), mc.level.getGameTime() + partial, cam, around, now);
                        MountainCrush.hands(FRAME, p, at, p.last.grow(), mc.level.getGameTime() + partial, cam, now);
                        anyHands = true;
                        continue;
                    }
                    if (CrushHands.crushing(p)) {
                        remeshed(p);
                        double t = CrushHands.progress(p, now);
                        CrushHands.crumble(p, at, t, mc.level);
                        double handover = t / CrushHands.HANDOVER;
                        if (handover < 1)
                            hands(FRAME, p, coarse(at, p.cell), p.last.grow() * (1 - handover * handover * (3 - 2 * handover)), mc.level.getGameTime() + partial, cam, around, now);
                        CrushHands.append(FRAME, p, at, p.last.grow(), mc.level.getGameTime() + partial, cam, around, now);
                        anyHands = true;
                        continue;
                    }
                    // its hands, about it (where it was let go of, once let go)
                    hands(FRAME, p, coarse(p.letGo != null ? p.letGo : at, p.cell), p.last.grow(), mc.level.getGameTime() + partial, cam, around, now);
                    anyHands = true;
                }
                if (anyHands) ClientArms.draw(FRAME, pose, camera);
                // then the pieces' blocks, once they are out of the ground
                Matrix4f projection = RenderSystem.getProjectionMatrix();
                for (Piece p : PIECES.values()) {
                    if (p.last == null || p.meshes.isEmpty() || p.last.stage() < 2) continue;
                    Pose at = pose(p, now);
                    pose.pushPose();
                    pose.translate(at.pos().x - cam.x, at.pos().y - cam.y, at.pos().z - cam.z);
                    pose.mulPose(Axis.YP.rotation(at.yaw()));
                    pose.mulPose(Axis.XP.rotation(at.pitch()));
                    pose.mulPose(Axis.ZP.rotation(at.roll()));
                    pose.scale(at.scale(), at.scale(), at.scale());
                    boolean mountainCrush = MountainCrush.crushing(p);
                    if (mountainCrush) {
                        double t = CrushHands.progress(p, now);
                        // (burst: nothing left of it to draw)
                        if (MountainCrush.gone(t)) {
                            pose.popPose();
                            continue;
                        }
                        MountainCrush.squash(pose, p, t);
                    } else if (CrushHands.crushing(p)) CrushHands.twist(pose, p, CrushHands.progress(p, now));
                    pose.translate(-0.5, 0, -0.5);
                    Matrix4f matrix = pose.last().pose();
                    boolean crushing = CrushHands.crushing(p) && !mountainCrush;
                    for (Map.Entry<RenderType, VertexBuffer> e : p.meshes.entrySet()) {
                        RenderType type = e.getKey();
                        type.setupRenderState();
                        ShaderInstance shader = RenderSystem.getShader();
                        if (shader != null) {
                            if (shader.CHUNK_OFFSET != null) shader.CHUNK_OFFSET.set(0F, 0F, 0F);
                            e.getValue().bind();
                            e.getValue().drawWithShader(matrix, projection, shader);
                            VertexBuffer.unbind();
                        }
                        type.clearRenderState();
                        restore(target, depth);
                    }
                    if (crushing) {
                        CrushHands.cracks(pose, p, CrushHands.progress(p, now));
                        restore(target, depth);
                    }
                    pose.popPose();
                }
            }
            // what crushed pieces threw off, flying and falling
            CrushDebris.render(pose, camera);
            restore(target, depth);
            outline(pose, cam, mc);
        } finally {
            restore(target, depth);
        }
    }

    private static void restore(int target, boolean depth) {
        com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, target);
        if (depth) RenderSystem.enableDepthTest();
        else RenderSystem.disableDepthTest();
        RenderSystem.depthFunc(org.lwjgl.opengl.GL11.GL_LEQUAL);
    }

    /**
     * The world with the piece's own blocks (while it is still in the ground) drawn in a little: its
     * hands may lie on it and press it, but go into it no more than they go into anything.
     */
    static Contact.Solid without(Contact.Solid world, it.unimi.dsi.fastutil.longs.LongOpenHashSet blocks) {
        return (x, y, z) -> blocks.contains(BlockPos.asLong(x, y, z))
                ? List.of(new AABB(x + UprootHands.PRESS, y + UprootHands.PRESS, z + UprootHands.PRESS,
                x + 1 - UprootHands.PRESS, y + 1 - UprootHands.PRESS, z + 1 - UprootHands.PRESS))
                : world.boxes(x, y, z);
    }

    // ------------------------------------------------------------------ its hands

    /** The full length of a hand of the arms (the legion's, grown). */
    private static final double HAND = 0.3 * 26;

    /**
     * The hands holding a piece, as a giant's would, going into nothing about it: one hand pinching
     * anything thin enough between thumb and finger (waiting just over it, pinch open, while it is
     * still in the ground, closing on it as it comes up); bigger things taken by pairs of hands
     * against its two long sides, palms flat to it and fingers hooked over its top, a pair to every
     * hand's breadth of its length.
     */
    static void hands(ClientArms.Frame frame, Piece p, Pose at, double grow, double clock, Vec3 cam, Contact.Solid world, long now) {
        UprootHands.append(frame,p,at,grow,clock,cam,world,now);
    }

    private static float lerpAngle(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** What one's own arms would tear up, outlined while it is looked at. */
    private static void outline(PoseStack pose, Vec3 cam, Minecraft mc) {
        if (mc.player != null && ClientMountainPick.active()) {
            ClientMountainPick.outline(pose, cam, mc);
            return;
        }
        if (mc.player != null && ClientExcavate.chosen()) {
            ClientExcavate.outline(pose, cam, mc);
            return;
        }
        if (mc.player != null && ClientBuild.chosen()) {
            ClientBuild.outline(pose, cam, mc);
            return;
        }
        if (mc.player == null || !chosen() || PIECES.containsKey(mc.player.getId())) return;
        UprootHands.warm();
        // looked for as far as the arms reach (as the server looks), not only as far as a hand reaches
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getViewVector(1);
        BlockHitResult hit = mc.level.clip(new net.minecraft.world.level.ClipContext(eye, eye.add(look.scale(128)),
                net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK) return;
        long tick = mc.level.getGameTime();
        BlockPos looked = hit.getBlockPos();
        boolean mountain = Uproot.Scope.values()[scope] == Uproot.Scope.MOUNTAIN;
        if (mountain) {
            // a whole mountain (or wood, or place) is found away from the drawing; until it is, the last one shows
            if (outlinedScope != scope) {
                outlineEdges = null;
                outlinedAt = null;
            }
            outlinedScope = scope;
            if (finding != null && finding.isDone()) {
                try {
                    outlineEdges = finding.getNow(null);
                } catch (RuntimeException failed) {
                    // (the world changed under it as it looked: looked again next time)
                }
                finding = null;
            }
            boolean moved = outlinedAt == null || looked.getX() != outlinedAt.getX() || looked.getZ() != outlinedAt.getZ()
                    || Math.abs(looked.getY() - outlinedAt.getY()) > 2;
            if (finding == null && moved && tick - outlinedTick >= 10) {
                BlockPos at = looked.immutable();
                var level = mc.level;
                finding = java.util.concurrent.CompletableFuture.supplyAsync(
                        () -> contour(io.github.miguellopesdel.rangi.arms.Mountain.find(level, at, false)), Util.backgroundExecutor());
                outlinedAt = at;
                outlinedTick = tick;
            }
            if (outlineEdges == null || outlineEdges.length == 0) return;
        } else {
            if (!looked.equals(outlinedAt) || outlinedScope != scope || tick - outlinedTick >= 10) {
                outline = Uproot.select(mc.level, looked, Uproot.Scope.values()[scope], 6000);
                outlinedAt = looked.immutable();
                outlinedScope = scope;
                outlinedTick = tick;
            }
            if (outline.isEmpty()) return;
            if (outlineEdges == null || outlineFor != outline) {
                outlineEdges = edges(outline);
                outlineFor = outline;
            }
        }
        drawEdges(pose, cam, mc, outlineEdges, 0.62F, 0.25F, 0.95F);
    }

    /** Edges (pairs of points, in the world) drawn as lines, pulsing, in a colour. */
    static void drawEdges(PoseStack pose, Vec3 cam, Minecraft mc, float[] edges, float red, float green, float blue) {
        drawEdges(pose, cam, mc, edges, red, green, blue, RenderType.lines(), 1F);
    }

    /** As above, drawn as `type` draws lines (seen through the world, say), so much fainter. */
    static void drawEdges(PoseStack pose, Vec3 cam, Minecraft mc, float[] edges, float red, float green, float blue, RenderType type, float alpha) {
        float pulse = (0.55F + 0.25F * (float) Math.sin(Util.getMillis() * 0.006)) * alpha;
        // drawn already turned to the eye, each edge cut where it passes behind it (a line with an end behind
        // the eye is drawn by the game's line shader as a streak right across the screen)
        Matrix4f view = pose.last().pose();
        PoseStack flat = new PoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(type);
        org.joml.Vector4f a = new org.joml.Vector4f(), b = new org.joml.Vector4f();
        float[] e = edges;
        for (int i = 0; i < e.length; i += 6) {
            view.transform(a.set((float) (e[i] - cam.x), (float) (e[i + 1] - cam.y), (float) (e[i + 2] - cam.z), 1));
            view.transform(b.set((float) (e[i + 3] - cam.x), (float) (e[i + 4] - cam.y), (float) (e[i + 5] - cam.z), 1));
            // in front of the eye is toward -z; keep what is in front of a plane just before it
            float near = -0.06F;
            if (a.z > near && b.z > near) continue;
            if (a.z > near) a.lerp(b, (a.z - near) / (a.z - b.z));
            else if (b.z > near) b.lerp(a, (b.z - near) / (b.z - a.z));
            float dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z, len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1e-5F) continue;
            dx /= len;
            dy /= len;
            dz /= len;
            lines.vertex(flat.last().pose(), a.x, a.y, a.z).color(red, green, blue, pulse).normal(dx, dy, dz).endVertex();
            lines.vertex(flat.last().pose(), b.x, b.y, b.z).color(red, green, blue, pulse).normal(dx, dy, dz).endVertex();
        }
        // (the world's own view was set aside: these are already where the eye sees them)
        PoseStack global = RenderSystem.getModelViewStack();
        global.pushPose();
        global.setIdentity();
        RenderSystem.applyModelViewMatrix();
        try {
            buffers.endBatch(type);
        } finally {
            global.popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** A mountain being found for its outline, away from the drawing. */
    private static java.util.concurrent.CompletableFuture<float[]> finding;

    /**
     * A mountain's outline: along every edge of it where it meets what it does not take, a line over the
     * top of its column there (so the line runs round it, up and down with the land), and where two such
     * lines meet at different heights, the step between them; as pairs of points.
     */
    static float[] contour(io.github.miguellopesdel.rangi.arms.Mountain m) {
        if (m.empty()) return new float[0];
        it.unimi.dsi.fastutil.floats.FloatArrayList out = new it.unimi.dsi.fastutil.floats.FloatArrayList();
        int[] cols = m.columnList();
        for (int c = 0; c < cols.length; c += 4) {
            int x = cols[c], z = cols[c + 1];
            float y = cols[c + 3] + 1.02F;
            // each side of the column open to what is not taken: the edge along its top
            if (m.high(x + 1, z) == Integer.MIN_VALUE) out.addElements(out.size(), new float[]{x + 1, y, z, x + 1, y, z + 1});
            if (m.high(x - 1, z) == Integer.MIN_VALUE) out.addElements(out.size(), new float[]{x, y, z, x, y, z + 1});
            if (m.high(x, z + 1) == Integer.MIN_VALUE) out.addElements(out.size(), new float[]{x, y, z + 1, x + 1, y, z + 1});
            if (m.high(x, z - 1) == Integer.MIN_VALUE) out.addElements(out.size(), new float[]{x, y, z, x + 1, y, z});
            // the step up or down to the next column along the edge, where both are at the edge
            boolean edge = m.high(x + 1, z) == Integer.MIN_VALUE || m.high(x - 1, z) == Integer.MIN_VALUE
                    || m.high(x, z + 1) == Integer.MIN_VALUE || m.high(x, z - 1) == Integer.MIN_VALUE;
            if (!edge) continue;
            int[][] along = {{1, 0}, {0, 1}};
            for (int[] d : along) {
                int nx = x + d[0], nz = z + d[1], other = m.high(nx, nz);
                if (other == Integer.MIN_VALUE || other == cols[c + 3]) continue;
                boolean nextEdge = m.high(nx + 1, nz) == Integer.MIN_VALUE || m.high(nx - 1, nz) == Integer.MIN_VALUE
                        || m.high(nx, nz + 1) == Integer.MIN_VALUE || m.high(nx, nz - 1) == Integer.MIN_VALUE;
                if (!nextEdge) continue;
                float px = d[0] == 1 ? x + 1 : x + 0.5F, pz = d[1] == 1 ? z + 1 : z + 0.5F;
                out.addElements(out.size(), new float[]{px, y, pz, px, other + 1.02F, pz});
            }
        }
        return out.toFloatArray();
    }

    private static float[] outlineEdges;
    private static List<BlockPos> outlineFor;

    /**
     * The edges of what is outlined, in the world: only those on its outside (an edge between two of its
     * blocks lying side by side, or inside it, is not drawn), each once.
     */
    static float[] edges(List<BlockPos> blocks) {
        it.unimi.dsi.fastutil.longs.LongOpenHashSet in = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (BlockPos p : blocks) in.add(p.asLong());
        it.unimi.dsi.fastutil.floats.FloatArrayList out = new it.unimi.dsi.fastutil.floats.FloatArrayList();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        int[][] axes = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        for (BlockPos p : blocks) {
            for (int axis = 0; axis < 3; axis++) {
                int[] d = axes[axis], u = axes[(axis + 1) % 3], v = axes[(axis + 2) % 3];
                // the four edges of this block along this axis
                for (int su = 0; su <= 1; su++)
                    for (int sv = 0; sv <= 1; sv++) {
                        int x = p.getX() + u[0] * su + v[0] * sv, y = p.getY() + u[1] * su + v[1] * sv, z = p.getZ() + u[2] * su + v[2] * sv;
                        // the four blocks about this edge: drawn if it is a corner or a crease of the whole (not flat, not inside)
                        int count = 0;
                        boolean[] there = new boolean[4];
                        for (int k = 0; k < 4; k++) {
                            int du = (k & 1) - 1, dv = (k >> 1) - 1;
                            BlockPos q = new BlockPos(x + u[0] * du + v[0] * dv, y + u[1] * du + v[1] * dv, z + u[2] * du + v[2] * dv);
                            there[k] = in.contains(q.asLong());
                            if (there[k]) count++;
                        }
                        boolean flat = count == 2 && (there[0] == there[1] || there[0] == there[2]);
                        if (count == 4 || flat) continue;
                        String key = axis + ":" + x + "," + y + "," + z;
                        if (!seen.add(key)) continue;
                        out.add(x); out.add(y); out.add(z);
                        out.add(x + d[0]); out.add(y + d[1]); out.add(z + d[2]);
                    }
            }
        }
        return out.toFloatArray();
    }

    public static void clear() {
        for (Piece p : PIECES.values()) p.close();
        PIECES.clear();
        outline = new ArrayList<>();
    }
}
