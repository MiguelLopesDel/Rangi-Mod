package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.arms.Legion;
import io.github.miguellopesdel.rangi.network.LegionClusterPacket;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.Entity;

import java.util.HashMap;
import java.util.Map;

/**
 * The legion as clients see it: the server says a few times a second where every arm's root and
 * hand are; in between, the arms are drawn where they are going. Each is a giant arm of shadow out
 * of a tear in the air behind its owner, its hand open, reaching, holding or clenched, and whatever piece of
 * the world it has wrenched up turning slowly in its grip.
 */
public final class ClientLegion {
    /** The server's snapshots come this often (ms). */
    private static final long STEP_MS = 100;
    /** How big the arms grow, as many times a resting arm. */
    private static final double GIANT = 26;
    /** Floats per arm in a snapshot. */
    private static final int S = Legion.STRIDE;

    private static final class State {
        LegionPacket prev, last;
        long at;
        /** The number of the last heavy blow shaken for (none yet: -1). */
        int impact = -1;
    }

    private record Held(BlockState[] states, Vec3[] offsets, long since) { }

    private static final Map<Integer, State> HOSTS = new HashMap<>();
    private static final Map<Long, Held> HELD = new HashMap<>();
    private static Object world;
    private static long frameTime;

    public static void beginFrame() { frameTime = Util.getMillis(); }
    private static ClientArms.Frame renderFrame;
    private static Map<Long, Vec3> heldHands;

    private ClientLegion() {
    }

    private static void sync() {
        Object current = Minecraft.getInstance().level;
        if (world != current) {
            world = current;
            HOSTS.clear();
            HELD.clear();
            GripContact.clear();
        }
    }

    /** Whether this client's own player has a legion standing. */
    public static boolean ownActive() {
        var mc = Minecraft.getInstance();
        sync();
        return mc.player != null && HOSTS.containsKey(mc.player.getId());
    }

    /** What this client's own legion is bid to do (its order's number). */
    public static int ownBehavior() {
        var mc = Minecraft.getInstance();
        State s = mc.player == null ? null : HOSTS.get(mc.player.getId());
        return s == null || s.last == null ? 0 : s.last.behavior();
    }

    public static void accept(LegionPacket packet) {
        sync();
        ClientGrasp.accept(packet);
        if (!packet.present()) {
            HOSTS.remove(packet.owner());
            HELD.keySet().removeIf(k -> (int) (k >> 8) == packet.owner());
            return;
        }
        State s = HOSTS.computeIfAbsent(packet.owner(), k -> new State());
        // after the arms, a legion tells of its last heavy blow: shake the view once for each new one
        float[] data = packet.arms();
        int tail = data.length - (data.length / S) * S;
        if (tail >= 5) {
            int at = data.length - tail;
            int serial = (int) data[at + 4];
            if (s.impact >= 0 && serial != s.impact) {
                ClientShake.kick(packet.anchor().add(data[at], data[at + 1], data[at + 2]), data[at + 3]);
            }
            s.impact = serial;
        }
        s.prev = s.last == null ? packet : s.last;
        s.last = packet;
        s.at = Util.getMillis();
    }

    public static void accept(LegionClusterPacket packet) {
        sync();
        long key = (long) packet.owner() << 8 | packet.arm();
        if (packet.states().length == 0) {
            HELD.remove(key);
            return;
        }
        int n = packet.states().length;
        BlockState[] states = new BlockState[n];
        Vec3[] offsets = new Vec3[n];
        for (int i = 0; i < n; i++) {
            states[i] = Block.stateById(packet.states()[i]);
            offsets[i] = new Vec3(packet.offsets()[i * 3], packet.offsets()[i * 3 + 1], packet.offsets()[i * 3 + 2]);
        }
        HELD.put(key, new Held(states, offsets, Util.getMillis()));
    }

    public static void render(PoseStack pose, Camera camera, float partial) {
        sync();
        var mc = Minecraft.getInstance();
        if (mc.level == null || HOSTS.isEmpty()) return;
        Vec3 cam = camera.getPosition();
        double clock = mc.level.getGameTime() + partial;
        if (renderFrame == null) renderFrame = new ClientArms.Frame();
        ClientArms.Frame frame = renderFrame; frame.reset();
        if (heldHands == null) heldHands = new HashMap<>();
        Map<Long, Vec3> hands = heldHands; hands.clear();
        for (Map.Entry<Integer, State> e : HOSTS.entrySet()) {
            State s = e.getValue();
            LegionPacket a = s.prev, b = s.last;
            if (b.anchor().distanceToSqr(cam) > 300 * 300) continue;
            float t = net.minecraft.util.Mth.clamp((frameTime - s.at) / (float) STEP_MS, 0, 1);
            Vec3 anchorA = a.anchor(), anchorB = b.anchor();
            double grow = a.grow() + (b.grow() - a.grow()) * t;
            // closed round its owner, the hands lie on a shell about them
            Vec3 shell = b.behavior() == Legion.Behavior.BARRIER.ordinal() ? anchorA.lerp(anchorB, t).add(0, 0.9, 0) : null;
            int count = Math.min(a.arms().length, b.arms().length) / S;
            for (int i = 0; i < count; i++) {
                Vec3 root = at(anchorA, a.arms(), i * S).lerp(at(anchorB, b.arms(), i * S), t);
                Vec3 tip = at(anchorA, a.arms(), i * S + 3).lerp(at(anchorB, b.arms(), i * S + 3), t);
                Legion.Grip grip = Legion.Grip.values()[Math.max(0, Math.min(3, (int) b.arms()[i * S + 6]))];
                long key = (long) e.getKey() << 8 | i;
                // what the hand holds is drawn where it is: in the hand, or in the air on its way to another
                if (HELD.containsKey(key)) hands.put(key, at(anchorA, a.arms(), i * S + 7).lerp(at(anchorB, b.arms(), i * S + 7), t));
                Entity captive = i < b.captives().length ? mc.level.getEntity(b.captives()[i]) : null;
                // Include the arch, fitted hand and haze, including oversized captives.
                double margin = captive == null ? 12 : Math.max(12, GripShape.radius(captive.getBbWidth(), captive.getBbHeight()) * 3);
                if (!mc.levelRenderer.getFrustum().isVisible(new AABB(root, tip).inflate(margin))) continue;
                // a hand's or a ward's arm breaks nothing: it goes round the world instead of through it
                arm(frame, root, tip, grip, grow, clock, i, cam, captive, shell, e.getKey() < 0 ? solid() : null);
            }
        }
        ClientArms.draw(frame, pose, camera);
        held(pose, cam, hands, mc);
    }

    /** A creature in a hand is drawn standing on its palm, upright, as it would stand on the ground. */
    public static void captivePose(Entity entity, float partial, PoseStack pose) {
        sync();
        if (HOSTS.isEmpty()) return;
        for (State state : HOSTS.values()) {
            LegionPacket a = state.prev, b = state.last;
            for (int i = 0; i < b.captives().length; i++) {
                if (b.captives()[i] != entity.getId() || i * S + 5 >= a.arms().length) continue;
                float t = net.minecraft.util.Mth.clamp((frameTime - state.at) / (float) STEP_MS, 0, 1);
                Vec3 tip = at(a.anchor(), a.arms(), i * S + 3).lerp(at(b.anchor(), b.arms(), i * S + 3), t);
                Vec3 root = at(a.anchor(), a.arms(), i * S).lerp(at(b.anchor(), b.arms(), i * S), t);
                // hanging in a fist closed round its middle
                FistGrip.of(root, tip, entity, i % 2 == 0 ? 1 : -1).pose(entity, partial, pose);
                return;
            }
        }
    }

    private static Vec3 at(Vec3 anchor, float[] data, int k) {
        return anchor.add(data[k], data[k + 1], data[k + 2]);
    }

    /**
     * One arm: out of its pool, up and over toward its hand, which points on along the way the
     * arm goes; growing from nothing as the legion rises.
     */
    /** The world's blocks for this frame (looked up once each). */
    private static io.github.miguellopesdel.rangi.arms.Contact.Solid solid() {
        var level = Minecraft.getInstance().level;
        if (level == null) return null;
        if (frameSolid == null || frameSolidAt != frameTime) {
            frameSolid = io.github.miguellopesdel.rangi.arms.Contact.of(level);
            frameSolidAt = frameTime;
        }
        return frameSolid;
    }

    private static io.github.miguellopesdel.rangi.arms.Contact.Solid frameSolid;
    private static long frameSolidAt;

    private static void arm(ClientArms.Frame frame, Vec3 root, Vec3 tip, Legion.Grip grip, double grow, double clock, int i, Vec3 cam, Entity captive,
                            Vec3 shell, io.github.miguellopesdel.rangi.arms.Contact.Solid keepClear) {
        if (shell != null && captive == null) {
            shellHand(frame, root, tip, grow, clock, i, cam, shell);
            return;
        }
        double scale = 1 + (GIANT - 1) * grow;
        double reach = Math.max(2, tip.distanceTo(root));
        // out of its tear in the air in an arch toward the hand
        Vec3 rise = root.lerp(tip, 0.3).add(0, Math.min(reach * 0.3, 8), 0);
        Vec3 dir = GripShape.direction(root, tip);
        double phase = i * 1.7;
        Vec3 c = tip.subtract(dir.scale(Math.min(reach * 0.3, 6)));

        // the back of the hand up (or, for a hand pointing straight up or down, out of the ring)
        Vec3 back = GripShape.back(dir, i);
        if (captive != null) {
            // a fist closed round its middle, the arm thinned down to it
            FistGrip.of(root, tip, captive, i % 2 == 0 ? 1 : -1).draw(frame, root, rise, clock, phase, grow, cam, keepClear);
        } else {
            if (keepClear != null) {
                Vec3[] clear = io.github.miguellopesdel.rangi.arms.Contact.clearArm(keepClear, root, rise, c, tip, 0.45, 0.85);
                root = clear[0];
                rise = clear[1];
                c = clear[2];
            }
            ClientArms.arm(frame, root, rise, c, tip, scale, clock, phase, grow, cam);
        }
        double curl, spread;
        switch (grip) {
            case HOLD, FIST -> { curl = 1.25; spread = 0.0; }
            case REACH -> { curl = 0.1; spread = 0.2; }
            default -> { curl = 0.3 + 0.12 * Math.sin(clock * 0.05 + phase); spread = 0.12; }
        }
        if (captive == null) ClientArms.hand(frame, tip, dir, back, i % 2 == 0 ? 1 : -1, 0.3 * scale, curl, spread, clock, phase, grow, root, cam);
        // the tear in the air it comes out of
        frame.puffs.add(new ClientArms.Puff(root.subtract(cam), 2.2 * grow, (float) (0.5 * grow)));
    }

    /**
     * One of the hands bearing their owner up: palm up under the feet, fingers ahead and curled a
     * little round them, its arm coming to it from behind and below.
     */
    static void carryHand(ClientArms.Frame frame, Vec3 root, Vec3 tip, double grow, double clock, int i, Vec3 cam) {
        double scale = 1 + (GIANT - 1) * grow;
        double len = 0.3 * scale * 0.55;
        Vec3 dir = new Vec3(tip.x - root.x, 0, tip.z - root.z);
        dir = dir.lengthSqr() < 1.0E-4 ? new Vec3(0, 0, 1) : dir.normalize();
        Vec3 down = new Vec3(0, -1, 0);
        // the palm's middle under the foot, a palm's thickness down
        Vec3 wrist = tip.subtract(dir.scale(len * 0.22)).subtract(0, len * 0.03, 0);
        double reach = Math.max(2, wrist.distanceTo(root));
        Vec3 rise = root.lerp(wrist, 0.3).subtract(0, Math.min(reach * 0.2, 2), 0);
        Vec3 c = wrist.subtract(dir.scale(Math.min(reach * 0.3, 3))).subtract(0, 1.2, 0);
        double phase = i * 1.7;
        ClientArms.arm(frame, root, rise, c, wrist, scale * 0.6, clock, phase, grow, cam);
        double curl = 0.38 + 0.06 * Math.sin(clock * 0.08 + phase);
        ClientArms.hand(frame, wrist, dir, down, i % 2 == 0 ? -1 : 1, len, curl, 0.14, clock, phase, grow, root, cam);
        frame.puffs.add(new ClientArms.Puff(root.subtract(cam), 1.6 * grow, (float) (0.5 * grow)));
    }

    /**
     * One hand of the closed dome: lying on the shell round its owner, palm in, fingers spread and
     * pointing up over the shell (a little turned, hand by hand) and bent to follow it, so the hands
     * close over their owner like the petals of a bud; its arm comes to it from outside.
     */
    private static void shellHand(ClientArms.Frame frame, Vec3 root, Vec3 tip, double grow, double clock, int i, Vec3 cam, Vec3 shell) {
        double scale = 1 + (GIANT - 1) * grow;
        // the one way a dome's hand lies (the server fits the same hand to the ground)
        var hand = io.github.miguellopesdel.rangi.arms.DomeHands.pose(tip, shell, i, scale, clock);
        Vec3 out = hand.back();
        double reach = Math.max(2, tip.distanceTo(root));
        Vec3 rise = root.lerp(tip, 0.3).add(0, Math.min(reach * 0.3, 8), 0);
        // the arm comes to it from outside the shell, but never up out of the ground: from the side or above
        Vec3 from = new Vec3(out.x, Math.max(out.y, 0.45), out.z).normalize();
        Vec3 c = tip.add(from.scale(Math.min(reach * 0.3, 5)));
        // and goes through nothing on its way (raised over whatever is in it)
        var level = Minecraft.getInstance().level;
        if (level != null) {
            Vec3[] clear = io.github.miguellopesdel.rangi.arms.Contact.clearArm(solid(), root, rise, c, tip, 0.45, 0.85);
            root = clear[0];
            rise = clear[1];
            c = clear[2];
        }
        ClientArms.arm(frame, root, rise, c, tip, scale, clock, i * 1.7, grow, cam);
        ClientArms.hand(frame, hand, grow, root, cam);
        frame.puffs.add(new ClientArms.Puff(root.subtract(cam), 2.2 * grow, (float) (0.5 * grow)));
    }

    /** The pieces of the world in the arms' hands, turning slowly as they are held. */
    private static void held(PoseStack pose, Vec3 cam, Map<Long, Vec3> hands, Minecraft mc) {
        if (HELD.isEmpty()) return;
        PoseStack global = RenderSystem.getModelViewStack();
        global.pushPose();
        global.setIdentity();
        RenderSystem.applyModelViewMatrix();
        try {
            MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
            var blocks = mc.getBlockRenderer();
            for (Map.Entry<Long, Held> e : HELD.entrySet()) {
                Vec3 tip = hands.get(e.getKey());
                if (tip == null) continue;
                Held h = e.getValue();
                float spin = (Util.getMillis() - h.since()) * 0.0015F;
                int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(tip));
                pose.pushPose();
                pose.translate(tip.x - cam.x, tip.y - cam.y, tip.z - cam.z);
                pose.mulPose(Axis.YP.rotation(spin));
                pose.mulPose(Axis.XP.rotation(spin * 0.6F));
                for (int i = 0; i < h.states().length; i++) {
                    Vec3 o = h.offsets()[i];
                    pose.pushPose();
                    pose.translate(o.x - 0.5, o.y - 0.5, o.z - 0.5);
                    blocks.renderSingleBlock(h.states()[i], pose, buffers, light, OverlayTexture.NO_OVERLAY);
                    pose.popPose();
                }
                pose.popPose();
            }
            buffers.endBatch();
        } finally {
            global.popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }
}
