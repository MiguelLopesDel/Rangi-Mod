package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.miguellopesdel.rangi.arms.ArmShape;
import io.github.miguellopesdel.rangi.network.ArmsPacket;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Arms of shadow: their state, and the arm that reaches out to strike. They are drawn as the
 * absence of light: flat black, a faint dark haze around them, the barest violet sheen where
 * they turn away. At rest they hold their owner, drawn as part of the player itself
 * ({@link ShadowEmbrace}); to strike, one lets go and reaches out into the world, growing as it
 * goes: a fist, a sweeping hand, or a hand like a blade wide enough to cut the land.
 */
public final class ClientArms {
    private static final Map<Integer, ArmsPacket> ARMS = new HashMap<>();
    /** When each owner's arms were first seen (they grow out of nothing). */
    private static final Map<Integer, Long> BORN = new HashMap<>();
    /** Arms let go of: they sink back into nothing. */
    private static final Map<Integer, Fading> FADING = new HashMap<>();
    private static Object world;

    private static final int GROW_TICKS = 16, FADE_TICKS = 10;
    /** A hand at rest, from wrist to fingertip. */
    private static final double HAND = 0.3;

    private record Fading(ArmsPacket last, long since) { }

    private ClientArms() {
    }

    private static void sync() {
        Object current = Minecraft.getInstance().level;
        if (world != current) {
            world = current;
            ARMS.clear();
            BORN.clear();
            FADING.clear();
            HIDDEN.clear();
        }
    }

    /** The players whose arms are hidden: none of their arms or hands drawn, whatever they are doing. */
    private static final it.unimi.dsi.fastutil.ints.IntOpenHashSet HIDDEN = new it.unimi.dsi.fastutil.ints.IntOpenHashSet();

    public static void hidden(io.github.miguellopesdel.rangi.network.ArmsHiddenPacket packet) {
        sync();
        if (packet.hidden()) HIDDEN.add(packet.owner());
        else HIDDEN.remove(packet.owner());
    }

    /** Whether a player's arms are hidden. */
    public static boolean hidden(int owner) {
        sync();
        return !HIDDEN.isEmpty() && HIDDEN.contains(owner);
    }

    /**
     * Whether the arms a legion packet tells of are hidden: their owner's, whichever of their techniques
     * they are (each goes by a number of its own made from its owner's).
     */
    public static boolean hiddenHost(int key) {
        return hidden(ownerOf(key));
    }

    static int ownerOf(int key) {
        if (key >= 0) return key;
        if (key > -1_000_000) return -key - 1;          // the hand
        if (key > -2_000_000) return -key - 1_000_000;  // the ward
        if (key > -3_000_000) return -key - 2_000_000;  // parrying
        if (key > -4_000_000) return -key - 3_000_000;  // prospecting
        if (key > -5_000_000) return -key - 4_000_000;  // tearing up the world
        if (key > -6_000_000) return -key - 5_000_000;  // digging
        if (key > -7_000_000) return -key - 6_000_000;  // the hand under one's feet as one falls
        // (from here down, ten million numbers to each: roots, building, the platform, gestures, harvesting, fetching)
        if (key <= -30_000_000) return -key % 10_000_000;
        return (-key - 7_000_001) % 1_000_000;           // every hand after the first
    }

    /** Whether a key is one of the hands that take creatures (the first, or any after it). */
    static boolean graspKey(int key) {
        return key < 0 && key > -1_000_000 || key <= -7_000_000 && key > -30_000_000;
    }

    public static void accept(ArmsPacket packet) {
        sync();
        var level = Minecraft.getInstance().level;
        long now = level == null ? 0 : level.getGameTime();
        if (packet.active()) {
            if (!ARMS.containsKey(packet.owner())) BORN.put(packet.owner(), now);
            ARMS.put(packet.owner(), packet);
            FADING.remove(packet.owner());
        } else {
            ArmsPacket old = ARMS.remove(packet.owner());
            BORN.remove(packet.owner());
            if (old != null && old.visible()) FADING.put(packet.owner(), new Fading(old, now));
        }
    }

    // ------------------------------------------------------------------ drawing

    /** Paths and palms are tessellated once; the GPU reuses their indexed surface for all passes. */
    static final class Frame {
        final List<SurfacePath> tubes = new ArrayList<>();
        final List<Palm> palms = new ArrayList<>();
        final List<Puff> puffs = new ArrayList<>();
        private final List<SurfacePath> pool = new ArrayList<>();
        private int used;
        int lod;
        double[] curls,fingerPoints,fingerRadii;
        void scratch() {
            if(curls==null) curls=new double[5];
            if(fingerPoints==null) fingerPoints=new double[39];
            if(fingerRadii==null) fingerRadii=new double[13];
        }
        void reset() { tubes.clear(); palms.clear(); puffs.clear(); used = 0; lod=0; }
        SurfacePath tube(int length, int sides, boolean fine) {
            if (used == pool.size()) pool.add(new SurfacePath(length));
            SurfacePath tube = pool.get(used++);
            if (tube.radius.length != length) { tube = new SurfacePath(length); pool.set(used - 1, tube); }
            tube.sides = sides; tube.fine = fine; tube.materialized = null;
            tubes.add(tube);
            return tube;
        }
    }

    /** Reused packed paths: the live tessellator never creates vector objects for their samples. */
    static final class SurfacePath {
        final double[] coordinates, radius;
        final float[] alpha;
        private int sides;
        private boolean fine;
        private Vec3[] materialized;
        SurfacePath(int length) { coordinates = new double[length * 3]; radius = new double[length]; alpha = new float[length]; }
        double[] coordinates() { return coordinates; }
        double[] radius() { return radius; }
        float[] alpha() { return alpha; }
        int sides() { return sides; }
        boolean fine() { return fine; }
        // Only the offline reference renderer needs object-shaped points.
        Vec3[] points() {
            if (materialized == null) {
                materialized = new Vec3[radius.length];
                for (int i = 0; i < materialized.length; i++)
                    materialized[i] = new Vec3(coordinates[i * 3], coordinates[i * 3 + 1], coordinates[i * 3 + 2]);
            }
            return materialized;
        }
    }

    record Palm(Vec3 centre, Vec3 across, Vec3 thick, Vec3 along, float alpha, boolean rounded, int lod) {
        Palm(Vec3 centre, Vec3 across, Vec3 thick, Vec3 along, float alpha, boolean rounded) { this(centre,across,thick,along,alpha,rounded,0); }
        Palm(Vec3 centre, Vec3 across, Vec3 thick, Vec3 along, float alpha) {
            this(centre, across, thick, along, alpha, false);
        }
    }

    record Puff(Vec3 centre, double size, float alpha) { }

    public static void render(PoseStack pose, Camera camera, float partial) {
        sync();
        var mc = Minecraft.getInstance();
        if (mc.level == null || (ARMS.isEmpty() && FADING.isEmpty())) return;
        ARMS.entrySet().removeIf(e -> !(mc.level.getEntity(e.getKey()) instanceof Player));
        long gameTime = mc.level.getGameTime();
        double clock = gameTime + partial;
        Vec3 cam = camera.getPosition();
        Frame frame = new Frame();
        for (ArmsPacket state : ARMS.values()) {
            if (!state.visible() || hidden(state.owner())) continue;
            if (!(mc.level.getEntity(state.owner()) instanceof Player owner) || !owner.isAlive()) continue;
            if (owner.position().distanceToSqr(cam) > 512 * 512) continue;
            double grown = (clock - BORN.getOrDefault(state.owner(), gameTime - GROW_TICKS)) / GROW_TICKS;
            // only an arm reaching out is drawn here; the resting embrace is the player's own layer
            build(frame, owner, state, cam, partial, clock, ease(Mth.clamp(grown, 0, 1)));
        }
        FADING.entrySet().removeIf(e -> clock - e.getValue().since() > FADE_TICKS);
        draw(frame, pose, camera);
    }

    /**
     * Lays down whatever a frame holds, in world space (camera-relative points): the haze and the
     * wisps first, soft and writing no depth, then the black itself. The legion draws through here too.
     */
    static void draw(Frame frame, PoseStack pose, Camera camera) {
        if (frame.tubes.isEmpty() && frame.puffs.isEmpty()) return;
        Matrix4f m = pose.last().pose();
        Vector3f leftV = camera.getLeftVector(), upV = camera.getUpVector();
        Vec3 left = new Vec3(leftV.x(), leftV.y(), leftV.z()), up = new Vec3(upV.x(), upV.y(), upV.z());
        // This stage's pose already carries the camera's turn; the global view is set aside so
        // it is not applied twice (that is what tore the arms away from their owner).
        PoseStack global = RenderSystem.getModelViewStack();
        global.pushPose();
        global.setIdentity();
        RenderSystem.applyModelViewMatrix();
        try {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.enableBlend();
            // as the game's own translucent things blend: the screen's alpha is left whole (taking the
            // haze's alpha there let later effects lighten the edges into a pale outline)
            RenderSystem.blendFuncSeparate(com.mojang.blaze3d.platform.GlStateManager.SourceFactor.SRC_ALPHA,
                    com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ONE,
                    com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            RenderSystem.enableDepthTest();
            RenderSystem.disableCull();
            BufferBuilder bb = Tesselator.getInstance().getBuilder();
            // Smoke billboards are small and independent of the indexed arm surfaces.
            if (!frame.puffs.isEmpty()) {
                RenderSystem.depthMask(false);
                bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                for (Puff p : frame.puffs) puff(bb, m, p, left, up);
                BufferUploader.drawWithShader(bb.end());
            }
            ShadowMesh mesh = ShadowMesh.begin();
            for (SurfacePath tube : frame.tubes) mesh.tube(tube);
            for (Palm palm : frame.palms) mesh.palm(palm);
            mesh.draw(m, RenderSystem.getProjectionMatrix());
        } finally {
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            global.popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private static double ease(double x) {
        return x * x * (3 - 2 * x);
    }

    // ------------------------------------------------------------------ the pose

    /** A hand's place on the body (body frame: x to the right hand, y up from the feet, z ahead). */
    private record Touch(Vec3 wrist, Vec3 hand, Vec3 back, double curl) { }

    /**
     * One arm: which side it holds from, where it comes out of the back (right on it, just
     * behind the skin), the places its hand wanders between, and how slowly it wanders.
     */
    private record Arm(int side, Vec3 root, Touch[] touches, double period, double offset) { }

    private static final Arm[] ARMS_OF = arms();

    private static Touch touch(double x, double y, double z, double hx, double hy, double hz, double bx, double by, double bz, double curl) {
        return new Touch(new Vec3(x, y, z), new Vec3(hx, hy, hz), new Vec3(bx, by, bz), curl);
    }

    private static Arm[] arms() {
        // The wrists stay in front of the body's own arms (which hang at its sides), so the
        // hands reach over them; the arms come out of the back itself and hold close round the
        // sides, like someone behind with their arms around you, hands never quite still.
        List<Arm> out = new ArrayList<>();
        for (int s = -1; s <= 1; s += 2) {
            // the chest: up toward the collarbone and down to the stomach, fingers to the middle
            out.add(new Arm(s, new Vec3(s * 0.12, 1.30, -0.11), new Touch[]{
                    touch(s * 0.40, 1.30, 0.20, -s, -0.2, 0.05, 0, 0, 1, 0.15),
                    touch(s * 0.38, 1.43, 0.20, -s, 0.12, 0.0, 0, 0, 1, 0.25),
                    touch(s * 0.40, 1.14, 0.20, -s, -0.45, 0.05, 0, 0, 1, 0.1)}, 150, s * 0.37));
            // the belly: across it, and round to the waist
            out.add(new Arm(s, new Vec3(s * 0.08, 1.04, -0.11), new Touch[]{
                    touch(s * 0.41, 0.98, 0.19, -s, 0.15, 0.05, 0, 0, 1, 0.2),
                    touch(s * 0.40, 0.86, 0.19, -s, 0.35, 0.05, 0, 0, 1, 0.3),
                    touch(s * 0.46, 1.06, 0.12, -s * 0.5, 0.1, 0.9, s * 0.4, 0, 0.9, 0.35)}, 190, s * 0.71 + 0.3));
            // the shoulder: draped over it, down onto the collar, and now and then up the side of the head,
            // fingers back along the temple (never over the face)
            out.add(new Arm(s, new Vec3(s * 0.15, 1.40, -0.11), new Touch[]{
                    touch(s * 0.36, 1.55, -0.12, 0, -0.3, 1, 0, 1, 0.2, 0.5),
                    touch(s * 0.34, 1.47, 0.18, -s, 0.1, 0.05, 0, 0, 1, 0.3),
                    touch(s * 0.30, 1.50, -0.02, 0, 1, -0.3, s, 0, 0, 0.3)}, 240, s * 0.53 + 0.6));
        }
        return out.toArray(new Arm[0]);
    }

    /**
     * Where a hand is now on its slow round: it lingers at each place, then slides on to the
     * next, and all the while rubs in small circles and presses as if breathing.
     */
    private static Touch wander(Arm arm, double clock, double phase) {
        Touch[] t = arm.touches();
        double along = clock / arm.period() + arm.offset() * t.length;
        int i = Math.floorMod((int) Math.floor(along), t.length);
        double f = along - Math.floor(along);
        double move = smooth(0.5, 1.0, f); // half the time still, half the time sliding
        Touch a = t[i], b = t[(i + 1) % t.length];
        Vec3 rub = new Vec3(Math.cos(clock * 0.07 + phase) * 0.018, Math.sin(clock * 0.09 + phase) * 0.022, 0);
        Vec3 wrist = a.wrist().lerp(b.wrist(), move).add(rub);
        return new Touch(wrist, a.hand().lerp(b.hand(), move), a.back().lerp(b.back(), move),
                Mth.lerp(move, a.curl(), b.curl()) + 0.12 * Math.sin(clock * 0.06 + phase) + 0.15 * Math.sin(Math.PI * move));
    }

    // ------------------------------------------------------------------ for the layer

    /** What the embrace on a player needs: the time, how far grown, and which of its hands are away striking. */
    record Embrace(double clock, double grown, boolean[] hidden) { }

    /** The embrace to draw on a player now, or null if it has none (or it is hidden). */
    static Embrace embrace(Player player, float partial) {
        sync();
        long gameTime = player.level().getGameTime();
        double clock = gameTime + partial;
        ArmsPacket state = ARMS.get(player.getId());
        double grown;
        if (state != null) {
            if (!state.visible() || hidden(player.getId())) return null;
            grown = (clock - BORN.getOrDefault(player.getId(), gameTime - GROW_TICKS)) / GROW_TICKS;
        } else {
            Fading fading = FADING.get(player.getId());
            if (fading == null || hidden(player.getId())) return null;
            state = fading.last();
            grown = 1 - (clock - fading.since()) / FADE_TICKS;
            if (grown <= 0) return null;
        }
        // the hand that reaches out to strike is drawn in the world while it is away
        boolean[] hidden = new boolean[ShadowEmbrace.RESTS.length];
        ArmShape shape = ArmShape.aimed(state.origin(), state.direction(), state.mode());
        if (state.started() >= 0 && clock - state.started() < shape.duration()) {
            hidden[0] = true;
            if (state.mode() == 1) hidden[1] = true;
        }
        return new Embrace(clock, ease(Mth.clamp(grown, 0, 1)), hidden);
    }

    private static void build(Frame frame, Player owner, ArmsPacket state, Vec3 cam, float partial, double clock, double grown) {
        build(frame, owner.getPosition(partial), Mth.rotLerp(partial, owner.yBodyRotO, owner.yBodyRot), owner.getBbHeight() / 1.8,
                owner.level().getGameTime() + partial, state, cam, clock, grown);
    }

    /** The arms reaching out of one body, from its place, facing and height (time: the game's, with the partial tick). */
    private static void build(Frame frame, Vec3 feet, float bodyYaw, double tall, double time, ArmsPacket state, Vec3 cam,
                              double clock, double grown) {
        if (grown <= 0.001) return;
        Vec3 fwd = Vec3.directionFromRotation(0, bodyYaw);
        Vec3 right = fwd.cross(new Vec3(0, 1, 0)).normalize();
        ArmShape shape = ArmShape.aimed(state.origin(), state.direction(), state.mode());
        double age = time - state.started();
        boolean attacking = state.started() >= 0 && age < shape.duration();
        double t = Mth.clamp((age - 4) / (shape.duration() - 8.0), 0, 1);
        double envelope = attacking ? Math.sin(Math.PI * Mth.clamp(age / shape.duration(), 0, 1)) : 0;
        for (int index = 0; index < ARMS_OF.length; index++) {
            Arm arm = ARMS_OF[index];
            boolean striking = attacking && switch (state.mode()) {
                case 0 -> index == 3;               // the right hand on the chest
                case 1 -> index == 0 || index == 3; // both chest hands
                default -> index == 5;              // the right shoulder
            };
            double ext = 0, drawn = 0;
            if (striking && state.mode() == 0) {
                // a fist: drawn back a moment, let fly (out the whole way in two ticks, snapping out), held out
                // as it strikes, then brought back
                if (age < 2) drawn = Math.sin(Math.PI * 0.5 * age / 2);
                else if (age < 4) ext = 1 - Math.pow(1 - (age - 2) / 2, 3);
                else if (age < 6) ext = 1;
                else ext = 1 - ease(Mth.clamp((age - 6) / 4, 0, 1));
            } else {
                if (striking) ext = Math.min(1, envelope * 1.8);
                ext = ease(Mth.clamp(ext, 0, 1));
            }
            if (ext < 0.02 && drawn < 0.02) continue;
            double phase = index * 1.7;
            Touch now = wander(arm, clock, phase);
            Vec3 wristRest = local(feet, right, fwd, tall, now.wrist());
            Vec3 handRest = dir(right, fwd, now.hand());
            Vec3 backRest = dir(right, fwd, now.back());
            Vec3 root = local(feet, right, fwd, tall, arm.root());
            Vec3 strike = state.mode() == 0 ? shape.forward() : shape.direction(-shape.halfAngle() + 2 * shape.halfAngle() * t);
            Vec3 target = shape.origin().add(strike.scale(shape.reach()));
            // (drawn back first: the hand pulled in behind the shoulder, clenched)
            Vec3 wrist = wristRest.lerp(target, ext).subtract(strike.scale(0.35 * drawn)).add(0, 0.08 * drawn, 0);
            Vec3 hand = handRest.lerp(strike, ext).normalize();
            Vec3 back = backRest.lerp(state.mode() == 2 ? shape.normal() : shape.normal().scale(-1), ext);
            back = back.subtract(hand.scale(back.dot(hand)));
            if (back.lengthSqr() < 1e-6) back = new Vec3(0, 1, 0).subtract(hand.scale(hand.y));
            back = back.normalize();
            double grow = 1 + ext * (state.mode() == 2 ? 28 : state.mode() == 1 ? 6 : 7);
            double curl = now.curl();
            double spread = 0.1 + 0.04 * Math.sin(clock * 0.05 + phase * 0.7);
            // (a fist at the end of its reach, as it strikes, a little bigger still: the blow landing)
            if (striking && state.mode() == 0 && age >= 4 && age < 6) grow *= 1 + 0.18 * Math.sin(Math.PI * (age - 4) / 2);
            if (striking && (ext > 0.35 || drawn > 0.3)) {
                if (state.mode() == 0) { curl = 1.25; spread = 0.0; }      // a fist
                else if (state.mode() == 2) { curl = 0.03; spread = 0.0; } // a blade of a hand
                else { curl = 0.15; spread = 0.16; }                        // a raking hand
            }
            // the arm: straight out of the back, close round the side, onto the hand
            Vec3 c1 = root.add(right.scale(arm.side() * 0.34)).add(fwd.scale(-0.02 * (1 - ext)));
            double reach = wrist.distanceTo(root);
            // close to the body: what would pass through it is pushed out onto it, so the arm wraps round
            Vec3 c2 = wrist.subtract(hand.scale(Math.max(0.14, reach * 0.35 * ext))).add(fwd.scale(-0.08 * (1 - ext)));
            arm(frame, root, c1, c2, wrist, grow, clock, phase, grown, cam);
            hand(frame, wrist, hand, back, arm.side(), HAND * grow, curl, spread, clock, phase, grown, root, cam);
        }
    }

    /** A place given on a full-size body, on this one (the game draws players at fifteen sixteenths). */
    private static Vec3 local(Vec3 feet, Vec3 right, Vec3 fwd, double tall, Vec3 p) {
        double k = SkinShape.SCALE;
        return feet.add(right.scale(p.x * k)).add(0, p.y * tall * k, 0).add(fwd.scale(p.z * k));
    }

    private static Vec3 dir(Vec3 right, Vec3 fwd, Vec3 d) {
        return right.scale(d.x).add(0, d.y, 0).add(fwd.scale(d.z)).normalize();
    }

    /** Shrinks the whole shape toward where it comes from, while it grows out or sinks back. */
    private static Vec3 toward(Vec3 root, Vec3 p, double grown) {
        return grown >= 0.999 ? p : root.add(p.subtract(root).scale(grown));
    }

    // ------------------------------------------------------------------ an arm

    static void arm(Frame frame, Vec3 a, Vec3 b, Vec3 c, Vec3 d, double grow, double clock, double phase, double grown, Vec3 cam) {
        double[][] samples=io.github.miguellopesdel.rangi.arms.ArmGeometry.samples(frame.lod);
        int n=samples.length-1;
        SurfacePath tube = frame.tube(n + 1, frame.lod==2?10:frame.lod==1?14:grow>2?18:12, false);
        double[] pts = tube.coordinates, radius = tube.radius;
        float[] alpha = tube.alpha;
        double dx = d.x - a.x, dy = d.y - a.y, dz = d.z - a.z;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double amp = 0.012 + 0.012 * Math.min(length, 20);
        double sx = -dz, sy = 0, sz = dx;
        double sl = Math.sqrt(sx * sx + sz * sz);
        if (sl < 0.001) { sx = 1; sz = 0; sl = 1; }
        sx /= sl; sz /= sl;
        double lx = -sz * dy, ly = sz * dx - sx * dz, lz = sx * dy;
        double ll = Math.sqrt(lx * lx + ly * ly + lz * lz);
        if (ll > 0.0001) { lx /= ll; ly /= ll; lz /= ll; } else { lx = 0; ly = 0; lz = 0; }
        double growth = grown >= .999 ? 1 : grown;
        double sinA=Math.sin(clock*.09+phase),cosA=Math.cos(clock*.09+phase),sinB=Math.sin(clock*.07+phase*1.3),cosB=Math.cos(clock*.07+phase*1.3);
        for (int i = 0; i <= n; i++) {
            int k = i * 3;
            double[] sample=samples[i];
            double w0=sample[0],w1=sample[1],w2=sample[2],w3=sample[3];
            double wave=(sinA*sample[6]-cosA*sample[5])*amp*sample[4];
            double wave2=(cosB*sample[8]+sinB*sample[7])*amp*.6*sample[4];
            double x = a.x*w0+b.x*w1+c.x*w2+d.x*w3+sx*wave+lx*wave2;
            double y = a.y*w0+b.y*w1+c.y*w2+d.y*w3+sy*wave+ly*wave2;
            double z = a.z*w0+b.z*w1+c.z*w2+d.z*w3+sz*wave+lz*wave2;
            pts[k] = a.x+(x-a.x)*growth-cam.x;
            pts[k+1] = a.y+(y-a.y)*growth-cam.y;
            pts[k+2] = a.z+(z-a.z)*growth-cam.z;
            radius[i] = sample[9]*(1+(grow-1)*sample[10])*Math.max(.2,grown);
            alpha[i] = (float)(sample[11]*Math.min(1,grown*1.5));
        }
    }

    // ------------------------------------------------------------------ a hand

    /**
     * A slender, human hand: a flat palm, narrow at the wrist and widest across the knuckles;
     * four long fingers fanned from an arched row of knuckles (the middle one longest, the
     * little one shortest), each of three joints that bend most in the middle, closed off
     * round at the tip; and a thumb out of the side of the palm near the wrist.
     */
    static void hand(Frame frame, Vec3 wrist, Vec3 f, Vec3 back, int side, double len, double curl, double spread,
                             double clock, double phase, double grown, Vec3 root, Vec3 cam) {
        // each finger stirring a little on its own; the thumb bending with them
        frame.scratch();
        double[] curls = frame.curls;
        for (int i = 0; i < 4; i++) curls[i] = curl + 0.08 * Math.sin(clock * 0.08 + phase + i * 0.9);
        curls[4] = io.github.miguellopesdel.rangi.arms.HandShape.thumbCurl(curl);
        hand(frame, new io.github.miguellopesdel.rangi.arms.HandShape.Pose(wrist, f, back, side, len, curls, spread), grown, root, cam);
    }

    /** A hand drawn just as it is shaped ({@code HandShape}): its palm and five fingers, growing out of its root as it comes. */
    static void hand(Frame frame, io.github.miguellopesdel.rangi.arms.HandShape.Pose pose, double grown, Vec3 root, Vec3 cam) {
        frame.scratch();
        float a = (float) Math.min(1, grown * 1.5);
        var palm = io.github.miguellopesdel.rangi.arms.HandShape.palm(pose);
        frame.palms.add(new Palm(toward(root, palm.centre(), grown).subtract(cam), palm.across().scale(grown),
                palm.thick().scale(grown), palm.along().scale(grown), a,false,frame.lod));
        int n = io.github.miguellopesdel.rangi.arms.HandShape.FINGER_POINTS;
        double[] points = frame.fingerPoints, radius = frame.fingerRadii;
        double growth = grown >= .999 ? 1 : grown;
        for (int i = 0; i < 5; i++) {
            io.github.miguellopesdel.rangi.arms.HandShape.finger(pose, i, points, radius);
            int count=frame.lod==0?n:frame.lod==1?8:4;
            SurfacePath tube = frame.tube(count, frame.lod==2?6:frame.lod==1?8:12, true);
            for (int j = 0; j < count; j++) {
                int k=frame.lod==0?j:frame.lod==2?j*4:j<5?j*2:j==5?9:j==6?10:12;
                tube.coordinates[j * 3] = root.x + (points[k * 3] - root.x) * growth - cam.x;
                tube.coordinates[j * 3 + 1] = root.y + (points[k * 3 + 1] - root.y) * growth - cam.y;
                tube.coordinates[j * 3 + 2] = root.z + (points[k * 3 + 2] - root.z) * growth - cam.z;
                tube.radius[j] = radius[k] * grown;
                tube.alpha[j] = a;
            }
        }
    }

    /** Fingers close on measured torso sections; the long axis runs along the knuckle row. */
    static void grasp(Frame frame, Vec3 centre, Vec3 forward, Vec3 back, int side, GripContact.Profile contact, Vec3 cam) {
        Vec3 across = forward.cross(back).normalize();
        double thick = contact.fingerRadius();
        double palmBack = contact.back(), palmThick = contact.palmThickness();
        frame.palms.add(new Palm(centre.add(back.scale(palmBack + palmThick)).subtract(cam),
                across.scale(contact.span * .52), back.scale(palmThick), forward.scale(contact.handWidth * .5), 1, true));
        frame.palms.add(new Palm(centre.add(forward.scale(side * contact.handWidth * .32))
                .add(across.scale(-contact.span * .22)).add(back.scale(palmBack + palmThick * .8)).subtract(cam),
                across.scale(contact.span * .29), back.scale(palmThick * 1.2), forward.scale(contact.handWidth * .27), 1, true));
        for (int finger = 0; finger < 5; finger++) {
            boolean thumb = finger == 4;
            double radius = thick * (thumb ? 1.12 : finger == 3 ? .82 : finger == 0 ? .95 : 1);
            double offset = thumb ? -contact.span * .24 : contact.band(finger) + contact.lift;
            double[] bounds = contact.bands[thumb ? 0 : finger];
            double halfWidth = Math.max(0, (bounds[1] - bounds[0]) * .5);
            double halfDepth = Math.max(0, (bounds[3] - bounds[2]) * .5);
            double midWidth = (bounds[1] + bounds[0]) * .5, midDepth = (bounds[3] + bounds[2]) * .5;
            double reach = Math.max(contact.handWidth * .48, halfWidth + radius);
            double front = halfDepth + radius + .012;
            double baseX = -reach, baseZ = palmBack + palmThick * .35;
            SurfacePath path = frame.tube(GripShape.POINTS, 12, true);
            for (int j = 0; j < GripShape.POINTS; j++) {
                double t = j / (double) (GripShape.POINTS - 1), a = 1 - t;
                // A rounded three-phalange curl retains the giant finger's length for tiny captives.
                double tip = thumb ? .12 : finger == 1 ? .68 : finger == 2 ? .6 : .48;
                double u = a*a*a*baseX + 3*a*a*t*(-reach * 1.2)
                        + 3*a*t*t*(reach * .9) + t*t*t*(reach * tip);
                double v = a*a*a*baseZ + 3*a*a*t*(-front * .95)
                        + 3*a*t*t*(-front * 1.05) + t*t*t*(-halfDepth - radius * .65);
                double r = radius * (1 - .16 * t*t);
                // Project phalanges to the rounded collision envelope only where they touch it.
                double x = Math.max(-halfWidth, Math.min(halfWidth, u));
                double z = Math.max(-halfDepth, Math.min(halfDepth, v));
                double dx = u - x, dz = v - z, distance = Math.hypot(dx, dz);
                double clearance = r * 1.07 + .016;
                if (distance < clearance) {
                    if (Math.abs(u) + Math.abs(v) < 1e-8) v = -clearance;
                    // Radial fitting is continuous at corners; nearest-face snapping cuts through them.
                    double lo = 1, hi = 1 + Math.min((halfWidth + clearance) / Math.max(1e-8, Math.abs(u)),
                            (halfDepth + clearance) / Math.max(1e-8, Math.abs(v)));
                    for (int iteration = 0; iteration < 16; iteration++) {
                        double factor = (lo + hi) * .5;
                        double ex = Math.max(0, Math.abs(u * factor) - halfWidth);
                        double ez = Math.max(0, Math.abs(v * factor) - halfDepth);
                        if (ex*ex + ez*ez < clearance*clearance) lo = factor; else hi = factor;
                    }
                    u *= hi; v *= hi;
                }
                u = midWidth + (thumb ? -u : u) * side;
                v += midDepth;
                double height = offset + (thumb ? contact.span * .48 * t : contact.span * .025 * Math.sin(Math.PI*t));
                int k = j * 3;
                path.coordinates[k] = centre.x + across.x * height + forward.x * u + back.x * v - cam.x;
                path.coordinates[k+1] = centre.y + across.y * height + forward.y * u + back.y * v - cam.y;
                path.coordinates[k+2] = centre.z + across.z * height + forward.z * u + back.z * v - cam.z;
                path.radius[j] = r; path.alpha[j] = 1;
            }
        }
    }

    /** Turns v about the unit axis k by an angle. */
    private static Vec3 rotate(Vec3 v, Vec3 k, double angle) {
        double c = Math.cos(angle), s = Math.sin(angle);
        return v.scale(c).add(k.cross(v).scale(s)).add(k.scale(k.dot(v) * (1 - c)));
    }

    private static double smooth(double lo, double hi, double x) {
        double t = Mth.clamp((x - lo) / (hi - lo), 0, 1);
        return t * t * (3 - 2 * t);
    }

    // ------------------------------------------------------------------ laying it down

    /** A soft round of smoke turned to the camera: dark in the middle, gone at the edge. */
    private static double[] smokeCircle;
    private static void puff(BufferBuilder bb, Matrix4f m, Puff p, Vec3 left, Vec3 up) {
        if(smokeCircle==null) {
            smokeCircle=new double[26];
            for(int i=0;i<=12;i++){double angle=i*Math.PI*2/12;smokeCircle[i*2]=Math.cos(angle);smokeCircle[i*2+1]=Math.sin(angle);}
        }
        int seg = 12;
        double r = p.size();
        for (int ring = 0; ring < 2; ring++) {
            double r0 = ring == 0 ? 0 : r * 0.45, r1 = ring == 0 ? r * 0.45 : r;
            float a0 = ring == 0 ? p.alpha() : p.alpha() * 0.6F, a1 = ring == 0 ? p.alpha() * 0.6F : 0;
            for (int k = 0; k < seg; k++) {
                double c0=smokeCircle[k*2],s0=smokeCircle[k*2+1],c1=smokeCircle[k*2+2],s1=smokeCircle[k*2+3];
                double x0=left.x*c0+up.x*s0,y0=left.y*c0+up.y*s0,z0=left.z*c0+up.z*s0;
                double x1=left.x*c1+up.x*s1,y1=left.y*c1+up.y*s1,z1=left.z*c1+up.z*s1;
                smoke(bb,m,p.centre(),x0*r0,y0*r0,z0*r0,a0);
                smoke(bb,m,p.centre(),x0*r1,y0*r1,z0*r1,a1);
                smoke(bb,m,p.centre(),x1*r1,y1*r1,z1*r1,a1);
                smoke(bb,m,p.centre(),x1*r0,y1*r0,z1*r0,a0);
            }
        }
    }

    private static void smoke(BufferBuilder bb, Matrix4f m, Vec3 p, double x,double y,double z,float a) {
        bb.vertex(m, (float)(p.x+x), (float)(p.y+y), (float)(p.z+z)).color(0.02F, 0.0F, 0.04F, a).endVertex();
    }
}
