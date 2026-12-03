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
    /** A legion not heard of for this long (ms), its owner out of sight, is gone (the server tells each one every 100 ms). */
    private static final long STALE_MS = 3000;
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

    /** Whether one's own legion stands as a shut dome about one now (some of its arms wound into the seal). */
    public static boolean ownShut() {
        sync();
        var mc = Minecraft.getInstance();
        State s = mc.player == null ? null : HOSTS.get(mc.player.getId());
        if (s == null || s.last == null || !s.last.present()) return false;
        float[] data = s.last.arms();
        for (int i = 0; i * S + 6 < data.length && i < data.length / S; i++)
            if ((int) data[i * S + 6] == Legion.Grip.SEAL.ordinal()) return true;
        return false;
    }

    /** Whether the entity with this number has a legion out (as far as this client knows). */
    public static boolean active(int owner) {
        return HOSTS.containsKey(owner);
    }

    public static void accept(LegionPacket packet) {
        sync();
        ClientGrasp.accept(packet);
        ClientProspect.accept(packet);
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

    private static ArmVisibility visibility;
    public static void render(PoseStack pose, Camera camera, float partial) {
        sync();
        var mc = Minecraft.getInstance();
        if (mc.level == null || (HOSTS.isEmpty() && !ClientArmLoot.active())) return;
        // a legion whose owner this client no longer sees, and that has gone quiet, was never told gone: drop it
        long quietSince = Util.getMillis() - STALE_MS;
        HOSTS.entrySet().removeIf(e -> e.getValue().at < quietSince && mc.level.getEntity(e.getKey()) == null);
        Vec3 cam = camera.getPosition();
        double clock = mc.level.getGameTime() + partial;
        if(visibility==null) visibility=new ArmVisibility();
        visibility.prepare(RenderSystem.getProjectionMatrix(),pose.last().pose(),cam);
        if (renderFrame == null) renderFrame = new ClientArms.Frame();
        ClientArms.Frame frame = renderFrame; frame.reset();
        if (heldHands == null) heldHands = new HashMap<>();
        Map<Long, Vec3> hands = heldHands; hands.clear();
        for (Map.Entry<Integer, State> e : HOSTS.entrySet()) {
            State s = e.getValue();
            LegionPacket a = s.prev, b = s.last;
            if (b.anchor().distanceToSqr(cam) > 300 * 300 || ClientArms.hiddenHost(e.getKey())) continue;
            float t = net.minecraft.util.Mth.clamp((frameTime - s.at) / (float) STEP_MS, 0, 1);
            Vec3 anchorA = a.anchor(), anchorB = b.anchor();
            double grow = a.grow() + (b.grow() - a.grow()) * t;
            // closed round its owner, the arms wound into the dome wind round a ball about them (the rest are free)
            Vec3 dome = anchorA.lerp(anchorB, t).add(0, 0.9, 0);
            int count = Math.min(a.arms().length, b.arms().length) / S;
            // (how many arms it has in all, told after its last heavy blow; as many as are drawn, from an older server)
            int tail = b.arms().length - (b.arms().length / S) * S;
            int total = tail >= 6 ? Math.max(count, (int) b.arms()[b.arms().length - tail + 5]) : count;
            Entity owner=e.getKey()>=0?mc.level.getEntity(e.getKey()):null;
            double ox=0,oy=0,oz=0,fx=0,fz=1;
            if(owner!=null) {
                ox=owner.xo+(owner.getX()-owner.xo)*partial;oy=owner.yo+(owner.getY()-owner.yo)*partial;oz=owner.zo+(owner.getZ()-owner.zo)*partial;
                float yaw=owner instanceof net.minecraft.world.entity.LivingEntity living?net.minecraft.util.Mth.rotLerp(partial,living.yBodyRotO,living.yBodyRot):owner.getYRot();
                double angle=Math.toRadians(yaw);fx=-Math.sin(angle);fz=Math.cos(angle);
            }
            int firstTube=frame.tubes.size(), firstPalm=frame.palms.size();
            for (int i = 0; i < count; i++) {
                int offset=i*S;
                double rx=anchorA.x+a.arms()[offset]+(anchorB.x+b.arms()[offset]-anchorA.x-a.arms()[offset])*t;
                double ry=anchorA.y+a.arms()[offset+1]+(anchorB.y+b.arms()[offset+1]-anchorA.y-a.arms()[offset+1])*t;
                double rz=anchorA.z+a.arms()[offset+2]+(anchorB.z+b.arms()[offset+2]-anchorA.z-a.arms()[offset+2])*t;
                if(owner!=null) {Vec3 local=Legion.behind(i, total);rx=ox-fz*local.x+fx*local.z;ry=oy+local.y;rz=oz+fx*local.x+fz*local.z;}
                double tx=anchorA.x+a.arms()[offset+3]+(anchorB.x+b.arms()[offset+3]-anchorA.x-a.arms()[offset+3])*t;
                double ty=anchorA.y+a.arms()[offset+4]+(anchorB.y+b.arms()[offset+4]-anchorA.y-a.arms()[offset+4])*t;
                double tz=anchorA.z+a.arms()[offset+5]+(anchorB.z+b.arms()[offset+5]-anchorA.z-a.arms()[offset+5])*t;
                Entity captive = i < b.captives().length ? mc.level.getEntity(b.captives()[i]) : null;
                int wound = (int) b.arms()[i * S + 6];
                Vec3 shell = wound == Legion.Grip.SHELL.ordinal() || wound == Legion.Grip.SEAL.ordinal() ? dome : null;
                boolean ordinary=captive==null&&shell==null&&e.getKey()>=0;
                long key = (long) e.getKey() << 8 | i;
                if (HELD.containsKey(key)) hands.put(key, at(anchorA, a.arms(), i * S + 7).lerp(at(anchorB, b.arms(), i * S + 7), t));
                if(ordinary&&!visibility.visible(rx,ry,rz,tx,ty,tz,1+(GIANT-1)*grow,grow))continue;
                Vec3 root=new Vec3(rx,ry,rz),tip=new Vec3(tx,ty,tz);
                int gripId=(int)b.arms()[i*S+6];
                Legion.Grip grip=gripId>0&&gripId<Legion.Grip.values().length?Legion.Grip.values()[gripId]:Legion.Grip.OPEN;
                // Include the arch, fitted hand and haze, including oversized captives.
                double margin = captive == null ? 12 : Math.max(12, GripShape.radius(captive.getBbWidth(), captive.getBbHeight()) * 3);
                if (!ordinary&&!mc.levelRenderer.getFrustum().isVisible(new AABB(root, tip).inflate(margin))) continue;
                // a hand's or a ward's arm breaks nothing: it goes round the world instead of through it
                // (but the prospecting hand, which goes into the ground after what it seeks)
                // a parrying hand is as big as the blow it takes (told where a held thing would be)
                int kind = io.github.miguellopesdel.rangi.arms.HandKeys.kind(e.getKey());
                boolean parrying = kind == io.github.miguellopesdel.rangi.arms.HandKeys.PARRY
                        // (and the hand that breaks a fall, under one's feet, as big as it is told)
                        || kind == io.github.miguellopesdel.rangi.arms.HandKeys.LANDING
                        // (and the hands out of the ground, each as big as the feet it holds)
                        || kind == io.github.miguellopesdel.rangi.arms.HandKeys.ROOTS
                        // (and the platform under one's feet; and the small hands marking a box to tear out)
                        || kind == io.github.miguellopesdel.rangi.arms.HandKeys.PLATFORM
                        || kind == io.github.miguellopesdel.rangi.arms.HandKeys.MOUNTAIN_PICK;
                // (and a hand come to play with what the single hand holds, as big as it is told)
                boolean single = ClientArms.graspKey(e.getKey());
                sized = parrying ? b.arms()[i * S + 7] / 0.3 : single && b.arms()[i * S + 7] > 0 ? b.arms()[i * S + 7] / 0.3 : Double.NaN;
                try {
                    arm(frame, root, tip, grip, grow, clock, i, cam, captive, shell,
                            kind == io.github.miguellopesdel.rangi.arms.HandKeys.WARD || kind == io.github.miguellopesdel.rangi.arms.HandKeys.PARRY
                                    || single ? solid() : null);
                } finally {
                    sized = Double.NaN;
                }
            }
            // one's own arms, seen from one's own eyes, never stand in the way of seeing
            if(mc.player!=null&&e.getKey()==mc.player.getId()&&mc.options.getCameraType().isFirstPerson()) {
                org.joml.Vector3f look=camera.getLookVector();
                clearView(frame, firstTube, firstPalm, new Vec3(look.x(), look.y(), look.z()));
            }
            if(owner!=null&&frame.tubes.size()>firstTube) frame.puffs.add(new ClientArms.Puff(new Vec3(ox-fx*.45-cam.x,oy+1.05-cam.y,oz-fz*.45-cam.z),.45*grow,(float)(.3*grow)));
        }
        ClientArmLoot.append(frame, cam, clock);
        ClientArms.draw(frame, pose, camera);
        held(pose, cam, hands, mc);
    }

    /**
     * Whatever of the arms drawn from these parts on lies before the eye and near it fades away (all
     * but gone within two blocks, whole again from seven); what is aside, behind, or far ahead (a hand
     * at its work out there) stays as it is. The parts are camera-relative, so the eye is at zero.
     */
    static void clearView(ClientArms.Frame frame, int firstTube, int firstPalm, Vec3 look) {
        for (int t = firstTube; t < frame.tubes.size(); t++) {
            ClientArms.SurfacePath tube = frame.tubes.get(t);
            int n = tube.radius.length;
            if (n == 0) continue;
            // (where it ends: its hand, or a finger's tip)
            double ex = tube.coordinates[(n - 1) * 3], ey = tube.coordinates[(n - 1) * 3 + 1], ez = tube.coordinates[(n - 1) * 3 + 2];
            for (int k = 0; k < n; k++) {
                double x = tube.coordinates[k * 3], y = tube.coordinates[k * 3 + 1], z = tube.coordinates[k * 3 + 2];
                double fromHand = Math.sqrt((x - ex) * (x - ex) + (y - ey) * (y - ey) + (z - ez) * (z - ez));
                tube.alpha[k] *= (float) (seen(x, y, z, look) * across(x, y, z, look, fromHand));
            }
        }
        for (int p = firstPalm; p < frame.palms.size(); p++) {
            ClientArms.Palm palm = frame.palms.get(p);
            Vec3 c = palm.centre();
            frame.palms.set(p, new ClientArms.Palm(c, palm.across(), palm.thick(), palm.along(), (float) (palm.alpha() * seen(c.x, c.y, c.z, look)), palm.rounded()));
        }
    }

    /**
     * How much of an arm's length crossing the middle of the view is still to be seen, however far: many
     * arms going for one thing ahead (beating it down, say) would stand between it and the eye like bars;
     * the length of each that crosses the middle is all but gone, its last few blocks to the hand whole (the
     * blows are seen), and whatever is off the middle of the view whole too.
     */
    static double across(double x, double y, double z, Vec3 look, double fromHand) {
        double d = Math.sqrt(x * x + y * y + z * z);
        if (d < 1.0E-6) return 1;
        double ahead = (x * look.x + y * look.y + z * look.z) / d;
        double middle = net.minecraft.util.Mth.clamp((ahead - 0.8) / 0.12, 0, 1);
        double body = net.minecraft.util.Mth.clamp((fromHand - 3) / 4, 0, 1);
        return 1 - 0.85 * middle * body;
    }

    /** How much of a point before the eye is still to be seen: little, near and right ahead; all of it aside, behind or far. */
    static double seen(double x, double y, double z, Vec3 look) {
        double d = Math.sqrt(x * x + y * y + z * z);
        if (d < 1.0E-6) return 0.08;
        double ahead = (x * look.x + y * look.y + z * look.z) / d;
        if (ahead < 0.3) return 1;
        double near = net.minecraft.util.Mth.clamp((d - 2) / 5, 0, 1), aside = net.minecraft.util.Mth.clamp((0.6 - ahead) / 0.3, 0, 1);
        return Math.max(0.08, Math.max(near, aside));
    }

    /** A creature in a hand is drawn standing on its palm, upright, as it would stand on the ground. */
    public static void captivePose(Entity entity, float partial, PoseStack pose) {
        sync();
        if (HOSTS.isEmpty()) return;
        for (State state : HOSTS.values()) {
            LegionPacket a = state.prev, b = state.last;
            for (int i = 0; i < b.captives().length; i++) {
                // (both packets must hold that arm: the newer one may carry fewer arms than captives)
                if (b.captives()[i] != entity.getId() || i * S + 5 >= a.arms().length || i * S + 5 >= b.arms().length) continue;
                float t = net.minecraft.util.Mth.clamp((frameTime - state.at) / (float) STEP_MS, 0, 1);
                Vec3 tip = at(a.anchor(), a.arms(), i * S + 3).lerp(at(b.anchor(), b.arms(), i * S + 3), t);
                Vec3 root = at(a.anchor(), a.arms(), i * S).lerp(at(b.anchor(), b.arms(), i * S), t);
                if (PinchGrip.pinches(entity, 0.3 * GIANT)) {
                    // small beside the hand: hanging from the pinch (as the hand was last drawn, or as it would be)
                    PinchGrip pinch = PINCHED.get(entity);
                    if (pinch == null) pinch = PinchGrip.of(root, tip, entity, i % 2 == 0 ? 1 : -1, 0.3 * GIANT, i, partial);
                    pinch.pose(entity, partial, pose);
                    squeezed(entity, pose, a, b, t);
                    return;
                }
                // hanging in a fist closed round its middle
                FistGrip.of(root, tip, entity, i % 2 == 0 ? 1 : -1).pose(entity, partial, pose);
                squeezed(entity, pose, a, b, t);
                return;
            }
        }
    }

    /**
     * A creature being crushed in a single hand (whose packet tells, after its one arm, how tight its fist is):
     * drawn squeezed thin about its middle, and a little drawn out, the tighter the more; the fist, closing on
     * its body as it is drawn, closes with it.
     */
    private static void squeezed(Entity entity, PoseStack pose, LegionPacket a, LegionPacket b, float t) {
        if (b.arms().length % S != 1 || a.arms().length % S != 1) return;
        float q = a.arms()[a.arms().length - 1] + (b.arms()[b.arms().length - 1] - a.arms()[a.arms().length - 1]) * t;
        if (q <= 0.001F) return;
        float waist = entity.getBbHeight() * 0.5F;
        pose.translate(0, waist, 0);
        pose.scale(1 - 0.6F * q, 1 + 0.12F * q, 1 - 0.6F * q);
        pose.translate(0, -waist, 0);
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
    /** Each pinched creature's pinch as its hand was last drawn, for the creature to be drawn in it. */
    private static final java.util.Map<Entity, PinchGrip> PINCHED = new java.util.WeakHashMap<>();
    private static long frameSolidAt;

    static void arm(ClientArms.Frame frame, Vec3 root, Vec3 tip, Legion.Grip grip, double grow, double clock, int i, Vec3 cam, Entity captive,
                            Vec3 shell, io.github.miguellopesdel.rangi.arms.Contact.Solid keepClear) {
        int previous=frame.lod;
        // (as fine as the nearest of its body to the eye needs, not its hand: an arm reaching far off may pass
        // right by the eye on its way, and drawn coarse there it is a great faceted spar across the view)
        double distance=nearestBody(root,tip,i,cam);
        frame.lod=captive!=null||shell!=null||keepClear!=null?0:distance>48?2:distance>16?1:0;
        try { buildArm(frame,root,tip,grip,grow,clock,i,cam,captive,shell,keepClear); }
        finally {frame.lod=previous;}
    }
    /**
     * How near to the eye the thick of an arm comes (its body from its bend on out to its hand, as it is drawn:
     * by the line through the points its curve is drawn by; its thin start, by the body, does not count).
     */
    static double nearestBody(Vec3 root, Vec3 tip, int i, Vec3 cam) {
        Vec3 rise = Legion.rise(root, tip, i);
        double reach = Math.max(2, tip.distanceTo(root));
        Vec3 along = tip.subtract(rise);
        Vec3 dir = along.lengthSqr() < 1.0E-4 ? new Vec3(0, 1, 0) : along.normalize();
        Vec3 c = tip.subtract(dir.scale(Math.min(reach * 0.3, 6)));
        return Math.min(segment(rise, c, cam), segment(c, tip, cam));
    }

    private static double segment(Vec3 a, Vec3 b, Vec3 p) {
        Vec3 ab = b.subtract(a);
        double t = ab.lengthSqr() < 1.0E-9 ? 0 : Math.max(0, Math.min(1, p.subtract(a).dot(ab) / ab.lengthSqr()));
        return p.distanceTo(a.add(ab.scale(t)));
    }

    /** How big the arm being drawn is, if it is not as big as the legion's (NaN: it is). */
    private static double sized = Double.NaN;

    static void buildArm(ClientArms.Frame frame, Vec3 root, Vec3 tip, Legion.Grip grip, double grow, double clock, int i, Vec3 cam, Entity captive,
                            Vec3 shell, io.github.miguellopesdel.rangi.arms.Contact.Solid keepClear) {
        if (shell != null && captive == null) {
            if (grip == Legion.Grip.SEAL) ring(frame, grow, clock, i, cam, shell);
            else yarn(frame, root, grow, clock, i, cam, shell);
            return;
        }
        double scale = Double.isNaN(sized) ? 1 + (GIANT - 1) * grow : sized;
        double reach = Math.max(2, tip.distanceTo(root));
        // out of its tear in the air in an arch toward the hand, bending out its own way (as the server has it)
        Vec3 rise = Legion.rise(root, tip, i);
        Vec3 dir = GripShape.direction(root, tip);
        double phase = i * 1.7;
        Vec3 c = tip.subtract(dir.scale(Math.min(reach * 0.3, 6)));

        // the back of the hand up (or, for a hand pointing straight up or down, out of the ring)
        Vec3 back = GripShape.back(dir, i);
        if (captive != null && PinchGrip.pinches(captive, 0.3 * GIANT)) {
            // small beside the hand: the hand as big as ever, the creature pinched between thumb and finger
            PinchGrip pinch = PinchGrip.of(root, tip, captive, i % 2 == 0 ? 1 : -1, 0.3 * scale, i, Minecraft.getInstance().getFrameTime());
            PINCHED.put(captive, pinch);
            pinch.draw(frame, root, rise, clock, phase, grow, scale, cam, keepClear);
        } else if (captive != null) {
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
        if (captive == null && grip == Legion.Grip.POINT) {
            // a finger raised and wagged (no, no): the hand upright, its palm away from where it came from, the
            // forefinger straight up, the others closed, the thumb over them, turned this way and that
            Vec3 away = new Vec3(tip.x - root.x, 0, tip.z - root.z);
            away = away.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : away.normalize();
            double wag = Math.sin(clock * 0.75) * 0.45;
            Vec3 up = new Vec3(0, 1, 0), side = up.cross(away).normalize();
            Vec3 fwd = up.scale(Math.cos(wag)).add(side.scale(Math.sin(wag))).normalize();
            Vec3 palmBack = away.scale(-1);
            ClientArms.hand(frame, new io.github.miguellopesdel.rangi.arms.HandShape.Pose(tip, fwd, palmBack, i % 2 == 0 ? 1 : -1, 0.3 * scale,
                    new double[]{-0.05, 1.35, 1.35, 1.35, 0.95}, 0), grow, root, cam);
        } else if (captive == null && grip == Legion.Grip.WAVE) {
            // waving: the hand upright, its palm out the way it reaches, all the fingers open, swung from the wrist
            Vec3 away = new Vec3(tip.x - root.x, 0, tip.z - root.z);
            away = away.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : away.normalize();
            double swing = Math.sin(clock * 0.55) * 0.5;
            Vec3 up = new Vec3(0, 1, 0), side = up.cross(away).normalize();
            Vec3 fwd = up.scale(Math.cos(swing)).add(side.scale(Math.sin(swing))).normalize();
            ClientArms.hand(frame, new io.github.miguellopesdel.rangi.arms.HandShape.Pose(tip, fwd, away.scale(-1), i % 2 == 0 ? 1 : -1, 0.3 * scale,
                    new double[]{0.05, 0.0, 0.0, 0.05, 0.2}, 0.3), grow, root, cam);
        } else if (captive == null && grip == Legion.Grip.AIM) {
            // pointing at something: the forefinger straight on along the arm, the others closed, the thumb over them
            ClientArms.hand(frame, new io.github.miguellopesdel.rangi.arms.HandShape.Pose(tip, dir, back, i % 2 == 0 ? 1 : -1, 0.3 * scale,
                    new double[]{-0.05, 1.35, 1.35, 1.35, 0.95}, 0), grow, root, cam);
        } else if (captive == null) ClientArms.hand(frame, tip, dir, back, i % 2 == 0 ? 1 : -1, 0.3 * scale, curl, spread, clock, phase, grow, root, cam);
        // the tear in the air it comes out of
        if(keepClear!=null) frame.puffs.add(new ClientArms.Puff(root.subtract(cam), .12 * grow, (float) (0.18 * grow)));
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
     * An arm wound into the shut dome: a ring of its own round it, all the way and a little more, thicker
     * than the rings lie apart (so each lies over the next and nothing shows between), its hand lying over
     * where it began. Coming, it winds round as it grows.
     */
    private static void ring(ClientArms.Frame frame, double grow, double clock, int i, Vec3 cam, Vec3 centre) {
        double r = io.github.miguellopesdel.rangi.arms.DomeHands.SHUT, shown = Math.min(1, grow * 1.2);
        double thick = io.github.miguellopesdel.rangi.arms.DomeHands.ringThickness();
        int n = 56;
        ClientArms.SurfacePath tube = frame.tube(n, 10, false);
        double[] pts = tube.coordinates(), radius = tube.radius();
        float[] alpha = tube.alpha();
        float a = (float) Math.min(1, grow * 1.5);
        for (int k = 0; k < n; k++) {
            double u = k / (double) (n - 1) * shown;
            Vec3 p = centre.add(io.github.miguellopesdel.rangi.arms.DomeHands.ring(i, u, clock).scale(r));
            pts[k * 3] = p.x - cam.x;
            pts[k * 3 + 1] = p.y - cam.y;
            pts[k * 3 + 2] = p.z - cam.z;
            radius[k] = thick * Math.min(1, 0.35 + k * 0.2);
            alpha[k] = a;
        }
        Vec3 end = io.github.miguellopesdel.rangi.arms.DomeHands.ring(i, shown, clock);
        Vec3 ahead = io.github.miguellopesdel.rangi.arms.DomeHands.ring(i, shown + 0.02, clock).subtract(end);
        Vec3 along = ahead.lengthSqr() < 1e-8 ? new Vec3(0, 1, 0) : ahead.normalize();
        double[] curls = {0.2, 0.2, 0.2, 0.2, 0.1};
        Vec3 start = centre.add(io.github.miguellopesdel.rangi.arms.DomeHands.ring(i, 0, clock).scale(r));
        ClientArms.hand(frame, new io.github.miguellopesdel.rangi.arms.HandShape.Pose(centre.add(end.scale(r)), along, end, i % 2 == 0 ? 1 : -1, 1.6, curls, 0.22),
                grow, start, cam);
    }

    /**
     * An arm wound into the closed dome, as yarn is wound into a ball: out of its tear and up onto the
     * dome from outside its middle, then round it along a great circle of its own, in a layer of its own
     * (where two cross, one lies over the other), its hand lying flat on the dome where it ends, palm in.
     * Coming, it winds out along its way as it grows. One tube, end to end: nothing of it through another.
     */
    private static void yarn(ClientArms.Frame frame, Vec3 root, double grow, double clock, int i, Vec3 cam, Vec3 centre) {
        // (it comes out of the air on the dome itself, where its winding begins: nothing of it crosses the
        // inside of the dome, where its owner is and looks out from)
        double r = io.github.miguellopesdel.rangi.arms.DomeHands.radius(i), shown = Math.min(1, grow * 1.2);
        int arc = 44;
        ClientArms.SurfacePath tube = frame.tube(arc, 10, false);
        double[] pts = tube.coordinates(), radius = tube.radius();
        float[] alpha = tube.alpha();
        float a = (float) Math.min(1, grow * 1.5);
        double thick = 0.38;
        for (int k = 0; k < arc; k++) {
            double u = k / (double) (arc - 1) * shown;
            Vec3 p = centre.add(io.github.miguellopesdel.rangi.arms.DomeHands.along(i, u, clock).scale(r));
            pts[k * 3] = p.x - cam.x;
            pts[k * 3 + 1] = p.y - cam.y;
            pts[k * 3 + 2] = p.z - cam.z;
            // drawn out of the air at its start, thickest along its winding, a little thinner toward its hand
            radius[k] = thick * Math.min(1, 0.35 + k * 0.22) * (1 - 0.25 * u);
            alpha[k] = a;
        }
        Vec3 start = centre.add(io.github.miguellopesdel.rangi.arms.DomeHands.along(i, 0, clock).scale(r));
        frame.puffs.add(new ClientArms.Puff(start.subtract(cam), 0.5 * grow, (float) (0.35 * grow)));
        root = start;
        // its hand where it ends, flat on the dome, palm in, along its way
        Vec3 end = io.github.miguellopesdel.rangi.arms.DomeHands.along(i, shown, clock);
        Vec3 ahead = io.github.miguellopesdel.rangi.arms.DomeHands.along(i, Math.min(1.02, shown + 0.02), clock).subtract(end);
        Vec3 wrist = centre.add(end.scale(r));
        Vec3 along = ahead.lengthSqr() < 1e-8 ? new Vec3(0, 1, 0).cross(end).normalize() : ahead.normalize();
        double[] curls = {0.22, 0.22, 0.22, 0.22, 0.1};
        ClientArms.hand(frame, new io.github.miguellopesdel.rangi.arms.HandShape.Pose(wrist, along, end, i % 2 == 0 ? 1 : -1, 1.9, curls, 0.22), grow, root, cam);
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
        frame.puffs.add(new ClientArms.Puff(root.subtract(cam), .12 * grow, (float) (0.18 * grow)));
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
