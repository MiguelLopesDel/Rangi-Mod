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
        int minX, maxX, minZ, maxZ, maxY;
        BlockPos origin = BlockPos.ZERO;
        final it.unimi.dsi.fastutil.longs.LongOpenHashSet blocks = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        /** When it came out of the ground; where it was when its hands let go (they fade there). */
        long tornAt = -1;
        Pose letGo;
        /** Its blocks in its own grid (a block at x,y,z fills x..x+1 and so on); how its hands take it, once worked out; whether they may hold it as it stands. */
        final it.unimi.dsi.fastutil.longs.LongOpenHashSet local = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        List<UprootHands.Plan> plans;
        Boolean holdFree;
        /** When its hands began to go over from tearing it out to holding it (once it was out far enough). */
        long holdFrom = -1;
        /** Its hands as they were last drawn (each steadied from that). */
        HandShape.Pose[] drawn;
        /** When its hands began going back round on top of it (to set it down), if they are. */
        long backFrom = -1;
        /** Its ways of being taken, being worked out. */
        java.util.concurrent.CompletableFuture<List<UprootHands.Plan>> planning;

        void close() {
            for (VertexBuffer b : meshes.values()) b.close();
            meshes.clear();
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
        if (packet.released() && packet.grow() <= 0) {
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
        if (mc.screen != null || !chosen() || !ownHolding() || delta == 0) return false;
        RangiNetwork.CHANNEL.sendToServer(new io.github.miguellopesdel.rangi.network.UprootReachPacket((float) Math.pow(1.15, delta)));
        return true;
    }

    /** R: how much is taken next (a block, a set, a structure). */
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
        piece.minX = piece.minZ = Integer.MAX_VALUE;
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
        Map<RenderType, BufferBuilder> builders = new LinkedHashMap<>();
        RandomSource random = RandomSource.create();
        PoseStack pose = new PoseStack();
        for (int i = 0; i < n; i++) {
            BlockState s = states[i];
            if (s.getRenderShape() != RenderShape.MODEL) continue;
            var model = dispatcher.getBlockModel(s);
            long seed = s.getSeed(packet.origin().offset(at[i]));
            random.setSeed(seed);
            for (RenderType type : model.getRenderTypes(s, random, ModelData.EMPTY)) {
                BufferBuilder builder = builders.computeIfAbsent(type, t -> {
                    BufferBuilder b = new BufferBuilder(Math.max(256, n * 64));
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
        for (Map.Entry<RenderType, BufferBuilder> e : builders.entrySet()) {
            BufferBuilder.RenderedBuffer built = e.getValue().end();
            VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            buffer.bind();
            buffer.upload(built);
            VertexBuffer.unbind();
            piece.meshes.put(e.getKey(), buffer);
        }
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
                Contact.Solid world = null;
                for (Piece p : PIECES.values()) {
                    if (p.last == null || p.last.grow() <= 0) continue;
                    Pose at = pose(p, now);
                    if (world == null) world = Contact.of(mc.level);
                    Contact.Solid around = p.blocks.isEmpty() ? world : without(world, p.blocks);
                    // (its hands are worked out away from the drawing: that looks at the world for itself)
                    var level = mc.level;
                    it.unimi.dsi.fastutil.longs.LongOpenHashSet ownBlocks = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(p.blocks);
                    UprootHands.lookAround = () -> {
                        Contact.Solid seen = Contact.of(level);
                        return ownBlocks.isEmpty() ? seen : without(seen, ownBlocks);
                    };
                    // its hands, about it (where it was let go of, once let go)
                    hands(FRAME, p, p.letGo != null ? p.letGo : at, p.last.grow(), mc.level.getGameTime() + partial, cam, around, now);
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
                    pose.translate(-0.5, 0, -0.5);
                    Matrix4f matrix = pose.last().pose();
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
                    pose.popPose();
                }
            }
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
        if (mc.player == null || !chosen() || PIECES.containsKey(mc.player.getId())) return;
        UprootHands.warm();
        // looked for as far as the arms reach (as the server looks), not only as far as a hand reaches
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getViewVector(1);
        BlockHitResult hit = mc.level.clip(new net.minecraft.world.level.ClipContext(eye, eye.add(look.scale(128)),
                net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK) return;
        long tick = mc.level.getGameTime();
        BlockPos looked = hit.getBlockPos();
        if (!looked.equals(outlinedAt) || outlinedScope != scope || tick - outlinedTick >= 10) {
            outline = Uproot.select(mc.level, looked, Uproot.Scope.values()[scope], 6000);
            outlinedAt = looked.immutable();
            outlinedScope = scope;
            outlinedTick = tick;
        }
        if (outline.isEmpty()) return;
        float pulse = 0.55F + 0.25F * (float) Math.sin(Util.getMillis() * 0.006);
        if (outlineEdges == null || outlineFor != outline) {
            outlineEdges = edges(outline);
            outlineFor = outline;
        }
        // drawn already turned to the eye, each edge cut where it passes behind it (a line with an end behind
        // the eye is drawn by the game's line shader as a streak right across the screen)
        Matrix4f view = pose.last().pose();
        PoseStack flat = new PoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        org.joml.Vector4f a = new org.joml.Vector4f(), b = new org.joml.Vector4f();
        float[] e = outlineEdges;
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
            lines.vertex(flat.last().pose(), a.x, a.y, a.z).color(0.62F, 0.25F, 0.95F, pulse).normal(dx, dy, dz).endVertex();
            lines.vertex(flat.last().pose(), b.x, b.y, b.z).color(0.62F, 0.25F, 0.95F, pulse).normal(dx, dy, dz).endVertex();
        }
        // (the world's own view was set aside: these are already where the eye sees them)
        PoseStack global = RenderSystem.getModelViewStack();
        global.pushPose();
        global.setIdentity();
        RenderSystem.applyModelViewMatrix();
        try {
            buffers.endBatch(RenderType.lines());
        } finally {
            global.popPose();
            RenderSystem.applyModelViewMatrix();
        }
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
