package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * The shadow's embrace, drawn as a layer of the player itself, the way a cape or armour is: in
 * the model's own space and pose, each hand held to the part it rests on. A hand lies flat on
 * the face of its part, over the skin's outer layer, its fingers along that face, only their
 * tips lifting as they move; it slides about within that face and so can neither sink into the
 * skin nor hang off it, whatever the body does (walking, crouching, holding something out). The
 * arms come out of the back and round the sides, kept clear of every part of the body.
 *
 * <p>Everything here is in model pixels (y down, the front toward -z, the player's right toward
 * -x) and turned into the model's units (sixteen pixels to one) only when laid down.
 */
public final class ShadowEmbrace extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    /** The gap kept between a hand and the skin, so the two do not flicker through each other. */
    private static final float GAP = 0.06F;
    /**
     * A hand's sizes (pixels), in a person's proportions: palm half length, half width, half
     * thickness; finger length (about the palm's own) and spacing; thumb length. The fingers,
     * index to little, by length and thickness.
     */
    private static final float PALM_LEN = 1.25F, PALM_WIDE = 0.95F, PALM_THICK = 0.16F, FINGER = 2.2F, SPACING = 0.48F, THUMB = 1.55F;
    private static final float[] FINGERS = {0.9F, 1.0F, 0.93F, 0.72F};
    private static final float[] KNUCKLES = {0.16F, 0.165F, 0.16F, 0.14F};
    /** The haze around the core: how much wider, and how faint, each layer is. */
    private static final float[][] PASSES = {{1.9F, 0.14F}, {1.4F, 0.3F}};

    /** Which part a hand rests on. */
    enum Part { BODY, LEFT_ARM }

    /**
     * A hand's place: on which part; the middle of the stretch of its face it wanders over and
     * two half spans of that stretch (pixels, the part's own space: the whole hand, wrist to
     * fingertips, stays on the face anywhere in it); which way the face looks, which way the
     * fingers point and toward which side the thumb is; how its arm comes round (from which side,
     * out of which height of the back, and whether round the front of the body's arm or only to
     * its outer side); and how long it lingers between moves (ticks).
     */
    record Rest(Part part, Vector3f centre, Vector3f span1, Vector3f span2, Vector3f normal, Vector3f fingers, Vector3f thumb,
                int side, float rootY, boolean roundTheFront, float linger) { }

    // The hands keep off the chest's edges, wrists and fingertips alike: an arm held out or swung
    // comes across there. The arms leave the back no higher than five pixels down: a head tipped
    // back brings the hat down over the top of the back.
    static final Rest[] RESTS = {
            // the right hand on the chest, fingers toward the left, thumb up: wanders across it
            new Rest(Part.BODY, new Vector3f(-1.2F, 2.7F, -2.25F), new Vector3f(0.9F, 0, 0), new Vector3f(0, 0.5F, 0),
                    new Vector3f(0, 0, -1), new Vector3f(1, 0.2F, 0), new Vector3f(0, -1, 0), -1, 5.0F, true, 95),
            // the left hand across the stomach the other way
            new Rest(Part.BODY, new Vector3f(1.2F, 6.6F, -2.25F), new Vector3f(0.7F, 0, 0), new Vector3f(0, 0.6F, 0),
                    new Vector3f(0, 0, -1), new Vector3f(-1, -0.1F, 0), new Vector3f(0, -1, 0), 1, 6.0F, true, 120),
            // the left hand along the outside of the left arm, fingers down it, thumb to the front:
            // it strokes up and down the arm (on its outer side, well away from the head, whose
            // hat sweeps the top of the shoulder as it turns)
            new Rest(Part.LEFT_ARM, new Vector3f(3.25F, 3.0F, 0.0F), new Vector3f(0, 2.2F, 0), new Vector3f(0, 0, 0.25F),
                    new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), new Vector3f(0, 0, -1), 1, 5.5F, false, 80)};

    /**
     * Where a hand is on its slow round: it lingers in one place, its fingers touching the skin
     * one after another, then glides to another (picked anew each time) and settles there. a and
     * b place it in its stretch, turn turns it a little; glide is how much it is moving now (0 to
     * 1), touch how far along the fingers' touching it is (0 to 1, while it lingers).
     */
    private record Wander(float a, float b, float turn, float glide, float touch) { }

    private static Wander wander(int hand, Rest rest, double clock) {
        double t = clock / rest.linger() + hand * 0.37;
        long k = (long) Math.floor(t);
        float f = (float) (t - k), move = 0.35F;
        float e = smooth(0, move, f);
        float[] from = target(hand, k - 1), to = target(hand, k);
        float glide = f < move ? (float) Math.sin(Math.PI * f / move) : 0;
        float touch = f < move ? 0 : (f - move) / (1 - move);
        float breath = (float) (0.06 * Math.sin(clock * 0.05 + hand));
        return new Wander(from[0] + (to[0] - from[0]) * e, Math.max(-1, Math.min(1, from[1] + (to[1] - from[1]) * e + breath)),
                from[2] + (to[2] - from[2]) * e, glide, touch);
    }

    /** The k-th place a hand goes to: two coordinates in its stretch (-1 to 1) and a small turn. */
    private static float[] target(int hand, long k) {
        long h = k * 0x9E3779B97F4A7C15L + hand * 0xC2B2AE3D27D4EB4FL;
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return new float[]{((h & 0xFFFF) / 65535F) * 2 - 1, (((h >>> 16) & 0xFFFF) / 65535F) * 2 - 1, (((h >>> 32) & 0xFFFF) / 65535F - 0.5F) * 0.4F};
    }

    // ------------------------------------------------------------------ the shapes

    /** A path through the model (model units), its thickness and opacity at each point; fine ones are fingers. */
    record Tube(Vector3f[] points, float[] radius, float[] alpha, boolean fine) { }

    /** A palm: its middle and its three half axes (model units). */
    record Palm(Vector3f centre, Vector3f along, Vector3f across, Vector3f thick, float alpha) { }

    record Puff(Vector3f centre, float size, float alpha) { }

    /** Everything one embrace draws. */
    static final class Mesh {
        final List<Tube> tubes = new ArrayList<>();
        final List<Palm> palms = new ArrayList<>();
        final List<Puff> puffs = new ArrayList<>();
    }

    public ShadowEmbrace(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                       float limbSwingAmount, float partial, float ageInTicks, float netHeadYaw, float headPitch) {
        ClientArms.Embrace state = ClientArms.embrace(player, partial);
        if (state == null || player.isInvisible() || player.isSwimming() || player.isFallFlying() || player.isSleeping()) return;
        Mesh mesh = build(getParentModel(), state.clock(), state.grown(), state.hidden());
        Matrix4f m = pose.last().pose();
        Matrix4f back = new Matrix4f(m).invert();
        Vector3f eye = back.transformPosition(new Vector3f());
        Vector3f right = back.transformDirection(new Vector3f(1, 0, 0)).normalize(), up = back.transformDirection(new Vector3f(0, 1, 0)).normalize();
        VertexConsumer haze = buffers.getBuffer(Types.HAZE);
        for (Puff p : mesh.puffs) puff(haze, m, p, right, up);
        for (float[] pass : PASSES) emit(haze, m, mesh, pass[0], pass[1], false, eye);
        emit(buffers.getBuffer(Types.CORE), m, mesh, 1.0F, 1.0F, true, eye);
    }

    // ------------------------------------------------------------------ building

    /** The embrace on a model in its present pose; hidden: the hands now reaching out to strike. */
    static Mesh build(PlayerModel<?> model, double clock, double grown, boolean[] hidden) {
        Mesh mesh = new Mesh();
        if (grown <= 0.001) return mesh;
        SkinShape skin = SkinShape.inModel(model);
        Matrix4f body = partMatrix(model.body), leftArm = partMatrix(model.leftArm), rightArm = partMatrix(model.rightArm);
        float armOuter = armOuter(model);
        for (int i = 0; i < RESTS.length; i++) {
            if (hidden != null && i < hidden.length && hidden[i]) continue;
            Rest rest = RESTS[i];
            Matrix4f part = rest.part() == Part.BODY ? body : leftArm;
            double phase = i * 1.9;
            // the hand wanders its stretch of the face, lingering and gliding, turning a little
            Wander w = wander(i, rest, clock);
            Vector3f n = new Vector3f(rest.normal());
            Vector3f u = new Vector3f(rest.fingers()).normalize();
            Vector3f v = new Vector3f(rest.thumb()).sub(new Vector3f(u).mul(rest.thumb().dot(u))).normalize();
            Vector3f u2 = rotate(u, n, w.turn()), v2 = rotate(v, n, w.turn());
            Vector3f origin = new Vector3f(rest.centre()).add(new Vector3f(rest.span1()).mul(w.a())).add(new Vector3f(rest.span2()).mul(w.b()));
            // on an arm's outer side, that side as this model has it (slim arms are a pixel narrower)
            if (rest.part() == Part.LEFT_ARM && rest.normal().x > 0.5F) origin.x = armOuter - 5.0F;
            int fingersFrom = mesh.tubes.size(), palmsFrom = mesh.palms.size();
            Vector3f wristPx = hand(mesh, part, origin, n, u2, v2, w, phase, grown);
            clearOf(mesh, skin, fingersFrom, palmsFrom);
            Vector3f wrist = toModel(part, wristPx);
            Vector3f along = toModel(part, new Vector3f(u2).add(origin)).sub(toModel(part, origin));
            Vector3f out = part.transformDirection(new Vector3f(n)).normalize();
            Matrix4f arm = rest.side() < 0 ? rightArm : leftArm;
            // the arm is made one way and checked; only if something of it is still in the body are
            // the other ways tried (with the body's arm raised, the way under it, by the side of the
            // trunk, is open; pushing out without keeping to one side may also do better), and the
            // one that runs least into the body is kept
            Vector3f[] round = clearWay(skin, via(rest, wrist, body, arm, armOuter, along, out, false));
            Made best = arm(skin, round, clock, phase, grown, true);
            if (best.into() > 0) {
                Vector3f[] under = rest.roundTheFront() ? clearWay(skin, via(rest, wrist, body, arm, armOuter, along, out, true)) : null;
                for (Made other : new Made[]{arm(skin, round, clock, phase, grown, false),
                        under == null ? null : arm(skin, under, clock, phase, grown, true),
                        under == null ? null : arm(skin, under, clock, phase, grown, false)}) {
                    if (other != null && other.into() < best.into()) best = other;
                    if (best.into() <= 0) break;
                }
            }
            mesh.tubes.add(best.tube());
            mesh.puffs.add(best.wisp());
        }
        return mesh;
    }

    /**
     * A hand lies on its own part's face and so never meets that part; but a neighbouring one can
     * reach over (the head turned, its hat sweeping the shoulder). Whatever of the hand is then
     * in the skin is moved just out of it.
     */
    private static void clearOf(Mesh mesh, SkinShape skin, int fingersFrom, int palmsFrom) {
        float room = GAP / 16.0F;
        for (int i = fingersFrom; i < mesh.tubes.size(); i++) {
            Tube t = mesh.tubes.get(i);
            Vector3f[] pts = t.points();
            for (int k = 0; k < pts.length; k++) {
                Vec3 hint = k == 0 ? null : new Vec3(pts[k - 1].x, pts[k - 1].y, pts[k - 1].z);
                Vec3 clear = skin.outside(new Vec3(pts[k].x, pts[k].y, pts[k].z), t.radius()[k] + room, hint);
                pts[k].set((float) clear.x, (float) clear.y, (float) clear.z);
            }
            // and the stretches between the points, as for the arms
            List<Vector3f> fp = new ArrayList<>();
            List<Float> fr = new ArrayList<>(), fa = new ArrayList<>();
            for (int k = 0; k < pts.length - 1; k++) {
                fp.add(pts[k]);
                fr.add(t.radius()[k]);
                fa.add(t.alpha()[k]);
                refine(skin, pts[k], pts[k + 1], t.radius()[k], t.radius()[k + 1], t.alpha()[k], t.alpha()[k + 1], room, 4, fp, fr, fa);
            }
            fp.add(pts[pts.length - 1]);
            fr.add(t.radius()[pts.length - 1]);
            fa.add(t.alpha()[pts.length - 1]);
            if (fp.size() != pts.length) {
                float[] r = new float[fp.size()], al = new float[fp.size()];
                for (int k = 0; k < r.length; k++) {
                    r[k] = fr.get(k);
                    al[k] = fa.get(k);
                }
                mesh.tubes.set(i, new Tube(fp.toArray(new Vector3f[0]), r, al, true));
            }
        }
        for (int i = palmsFrom; i < mesh.palms.size(); i++) {
            Palm palm = mesh.palms.get(i);
            Vec3 clear = skin.outside(new Vec3(palm.centre().x, palm.centre().y, palm.centre().z), palm.thick().length() + GAP / 16.0F);
            palm.centre().set((float) clear.x, (float) clear.y, (float) clear.z);
        }
    }

    /** A part's place in the model, taking pixels in its own space to model units. */
    private static Matrix4f partMatrix(ModelPart part) {
        PoseStack pose = new PoseStack();
        part.translateAndRotate(pose);
        return new Matrix4f(pose.last().pose()).scale(1.0F / 16.0F);
    }

    private static Vector3f toModel(Matrix4f part, Vector3f px) {
        return part.transformPosition(new Vector3f(px));
    }

    /** How far out from the middle the arms reach (pixels): narrower on slim models. */
    private static float armOuter(PlayerModel<?> model) {
        float[] max = {7.0F};
        model.leftArm.visit(new PoseStack(), (at, path, index, cube) -> max[0] = Math.max(max[0], cube.maxX + 5.0F));
        return max[0] + 0.25F;
    }

    /**
     * A hand lying on a face: the palm flat on it; four fingers along it from an arched row of
     * knuckles, a little apart; the thumb out of the side of the palm near the wrist. Gliding,
     * the fingers lift a little off the skin; lingering, they come down on it one after another
     * and rise again, as if stroking. Returns where the wrist is (part pixels).
     */
    private static Vector3f hand(Mesh mesh, Matrix4f part, Vector3f origin, Vector3f n, Vector3f u, Vector3f v,
                                 Wander w, double phase, double grown) {
        float a = (float) Math.min(1, grown * 1.5);
        Vector3f palmCentre = new Vector3f(origin).add(new Vector3f(n).mul(PALM_THICK + GAP));
        Vector3f c = toModel(part, palmCentre);
        mesh.palms.add(new Palm(c, dirModel(part, u, PALM_LEN), dirModel(part, v, PALM_WIDE), dirModel(part, n, PALM_THICK), a));
        float spread = 0.07F + 0.03F * w.glide();
        for (int i = 0; i < 4; i++) {
            float offset = (1.5F - i) * SPACING; // the index finger next to the thumb
            float arch = 0.3F * (1 - Math.abs(i - 1.3F) / 1.7F);
            Vector3f base = new Vector3f(origin).add(new Vector3f(u).mul(PALM_LEN * 0.88F + arch)).add(new Vector3f(v).mul(offset));
            Vector3f dir = rotate(u, n, (1.5F - i) * spread);
            // two rounds of touching while it lingers, the index finger first
            float x = w.touch() * 2.4F - i * 0.28F;
            x -= (float) Math.floor(x);
            float tap = w.touch() > 0 && w.touch() < 0.95F ? (float) Math.pow(Math.sin(Math.PI * x), 3) : 0;
            float lift = 0.12F * w.glide() + 0.3F * tap;
            finger(mesh, part, base, dir, n, FINGER * FINGERS[i], KNUCKLES[i], lift, a);
        }
        Vector3f thumbBase = new Vector3f(origin).sub(new Vector3f(u).mul(PALM_LEN * 0.35F)).add(new Vector3f(v).mul(PALM_WIDE * 0.8F));
        Vector3f thumbDir = new Vector3f(u).mul(0.62F).add(new Vector3f(v).mul(0.78F)).normalize();
        finger(mesh, part, thumbBase, thumbDir, n, THUMB, 0.19F, 0.1F * w.glide(), a);
        return new Vector3f(origin).sub(new Vector3f(u).mul(PALM_LEN)).add(new Vector3f(n).mul(0.42F + GAP));
    }

    private static Vector3f dirModel(Matrix4f part, Vector3f d, float length) {
        return part.transformDirection(new Vector3f(d).mul(length));
    }

    /**
     * A finger along the face: nearly as thick as at the knuckle all the way, then rounded off at
     * the tip with only the hint of a nail's point; the tip end may lift off.
     */
    private static void finger(Mesh mesh, Matrix4f part, Vector3f base, Vector3f dir, Vector3f n, float length, float thick, float lift, float alpha) {
        int count = 12;
        Vector3f[] pts = new Vector3f[count + 1];
        float[] radius = new float[count + 1], alphas = new float[count + 1];
        for (int k = 0; k <= count; k++) {
            float s = k / (float) count;
            float r = s < 0.8F ? 1 - 0.22F * s / 0.8F : Math.max(0.12F, 0.78F * (float) Math.sqrt(Math.max(0, 1 - Math.pow((s - 0.8F) / 0.2F, 2))));
            float rad = thick * r;
            // only the last joint lifts: the rest of the finger stays on the skin
            float raise = s < 0.55F ? 0 : (s - 0.55F) / 0.45F;
            Vector3f p = new Vector3f(base).add(new Vector3f(dir).mul(length * s)).add(new Vector3f(n).mul(rad + GAP + lift * raise * raise));
            pts[k] = toModel(part, p);
            radius[k] = rad / 16.0F;
            alphas[k] = alpha;
        }
        mesh.tubes.add(new Tube(pts, radius, alphas, true));
    }

    /**
     * The way an arm comes: out of the back at its root, then behind the body's own arm on its
     * side and, for a hand on the front, round it, and onto the wrist (model units). The stretch round the
     * body's arm is laid out in that arm's own space, so it goes round the arm wherever the arm
     * is swung, rather than through it.
     */
    private static Vector3f[] via(Rest rest, Vector3f wrist, Matrix4f body, Matrix4f arm, float armOuter, Vector3f along, Vector3f out,
                                  boolean underTheArm) {
        int s = rest.side();
        float y = rest.rootY();
        // the arm's own space: its outer side this far from its pivot, its top at -2, its length 12
        float outer = armOuter - 5.0F + 1.1F;
        List<Vector3f> pts = new ArrayList<>();
        pts.add(toModel(body, new Vector3f(s * 1.8F, y, 2.0F)));   // in the back itself
        pts.add(toModel(body, new Vector3f(s * 2.6F, y, 3.3F)));   // just out of it
        Vector3f wristArm = new Matrix4f(arm).invert().transformPosition(new Vector3f(wrist));
        float ya = Math.max(-0.5F, Math.min(9.5F, wristArm.y));
        float yr = Math.max(-0.5F, Math.min(9.5F, y - 2.0F));
        if (underTheArm) {
            // close by the side of the trunk, where the arm hangs when it is down
            float wy = new Matrix4f(body).invert().transformPosition(new Vector3f(wrist)).y;
            pts.add(toModel(body, new Vector3f(s * 4.3F, (y + wy) / 2, 2.9F)));
            pts.add(toModel(body, new Vector3f(s * 4.3F, wy, -2.9F)));
            pts.add(new Vector3f(wrist).sub(new Vector3f(along).normalize().mul(1.2F / 16.0F)).add(new Vector3f(out).mul(0.5F / 16.0F)));
            pts.add(new Vector3f(wrist));
            return pts.toArray(new Vector3f[0]);
        }
        pts.add(toModel(arm, new Vector3f(s * outer, (yr + ya) / 2, 3.0F)));       // behind the arm, outside it
        if (rest.roundTheFront()) {
            pts.add(toModel(arm, new Vector3f(s * outer, ya, -3.0F)));              // in front of it, outside it
            pts.add(toModel(arm, new Vector3f(s * 0.0F, ya, -3.4F)));               // across its front, toward the chest
        }
        // the last stretch comes down onto the wrist along the hand's own line
        pts.add(new Vector3f(wrist).sub(new Vector3f(along).normalize().mul(1.2F / 16.0F)).add(new Vector3f(out).mul(0.5F / 16.0F)));
        pts.add(new Vector3f(wrist));
        return pts.toArray(new Vector3f[0]);
    }

    /**
     * The arm along those points (a smooth curve through them), slowly waving, thin where it
     * comes out of the back, and kept clear of every part of the body.
     */
    /** An arm as made: the tube, the wisp at its root, and how deep the worst of it is in the body. */
    private record Made(Tube tube, Puff wisp, double into) { }

    private static Made arm(SkinShape skin, Vector3f[] via, double clock, double phase, double grown, boolean keepSide) {
        int n = 80;
        Vector3f[] pts = new Vector3f[n + 1];
        float[] radius = new float[n + 1], alpha = new float[n + 1];
        Vector3f root = via[0];
        // a little more room than the arm's own thickness, so the straight stretches between the
        // points it is drawn through do not cut across a corner of the body
        float room = (GAP + 0.15F) / 16.0F;
        for (int i = 0; i <= n; i++) {
            float t = i / (float) n;
            Vector3f p = spline(via, t);
            float wave = (float) (Math.sin(clock * 0.09 - t * 6 + phase) * 0.18 * Math.sin(Math.PI * t)) / 16.0F;
            p.add(0, wave, (float) (Math.cos(clock * 0.07 - t * 5 + phase) * 0.12 * Math.sin(Math.PI * t)) / 16.0F);
            float r = (float) (0.32 + 0.26 * Math.sin(Math.PI * Math.min(1, t * 1.1)) + 0.1 * t) / 16.0F;
            // (its very end is the wrist, set just off the skin by the hand itself: left where it is;
            // the stretch coming down onto it keeps only the hand's own small gap)
            if (t > 0.08 && i < n) {
                // out on the side the arm already is on
                Vec3 hint = i == 0 ? null : new Vec3(pts[i - 1].x, pts[i - 1].y, pts[i - 1].z);
                Vec3 clear = skin.outside(new Vec3(p.x, p.y, p.z), r + (t < 0.97 ? room : GAP / 16.0F), keepSide ? hint : null);
                p.set((float) clear.x, (float) clear.y, (float) clear.z);
            }
            pts[i] = p;
            radius[i] = (float) (r * Math.max(0.2, grown));
            alpha[i] = (float) (smooth(0, 0.12F, t) * Math.min(1, grown * 1.5));
        }
        // pushed out point by point, neighbours may have left the body by different faces: a few
        // rounds of easing each toward its neighbours (and out again) smooth that into a curve
        int from = (int) Math.ceil(n * 0.08) + 1, to = (int) Math.floor(n * 0.97);
        for (int round = 0; round < 4; round++) {
            for (int i = from; i < to; i++) {
                Vector3f q = new Vector3f(pts[i]).mul(0.5F).add(new Vector3f(pts[i - 1]).add(pts[i + 1]).mul(0.25F));
                Vec3 clear = skin.outside(new Vec3(q.x, q.y, q.z), radius[i] + room,
                        keepSide ? new Vec3(pts[i - 1].x, pts[i - 1].y, pts[i - 1].z) : null);
                pts[i].set((float) clear.x, (float) clear.y, (float) clear.z);
            }
        }
        // and where a straight stretch between two of them still cuts a corner, a point is put in
        List<Vector3f> fp = new ArrayList<>();
        List<Float> fr = new ArrayList<>(), fa = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            fp.add(pts[i]);
            fr.add(radius[i]);
            fa.add(alpha[i]);
            if (i >= from - 1) refine(skin, pts[i], pts[i + 1], radius[i], radius[i + 1], alpha[i], alpha[i + 1], room, 4, fp, fr, fa);
        }
        fp.add(pts[n]);
        fr.add(radius[n]);
        fa.add(alpha[n]);
        Vector3f[] outPts = fp.toArray(new Vector3f[0]);
        float[] outR = new float[outPts.length], outA = new float[outPts.length];
        for (int i = 0; i < outPts.length; i++) {
            outR[i] = fr.get(i);
            outA[i] = fa.get(i);
        }
        double into = into(skin, outPts, outR, (int) Math.ceil(outPts.length * 0.1));
        if (grown < 0.999) for (Vector3f p : outPts) p.set(new Vector3f(root).lerp(p, (float) grown));
        // a wisp where it comes out of the back
        Puff wisp = new Puff(new Vector3f(root), (float) ((1.6 + 0.5 * Math.sin(clock * 0.1 + phase)) / 16.0 * grown), (float) (0.22 * grown));
        return new Made(new Tube(outPts, outR, outA, false), wisp, into);
    }

    /** How deep the worst of a tube is in the body: its points and the stretches between them (none: zero). */
    private static double into(SkinShape skin, Vector3f[] pts, float[] radius, int from) {
        double worst = 0;
        for (int i = from; i + 1 < pts.length; i++) {
            for (int k = 0; k < 4; k++) {
                Vector3f q = new Vector3f(pts[i]).lerp(pts[i + 1], k / 4.0F);
                worst = Math.max(worst, -(skin.nearest(new Vec3(q.x, q.y, q.z), 0).distance() - radius[i]));
            }
        }
        return worst;
    }

    /** The thickest an arm gets, and the room it keeps, as the way is planned (model units). */
    private static final float WAY_ROOM = (0.62F + GAP + 0.3F) / 16.0F;

    /**
     * The way made clear before any curve is drawn through it: wherever the straight stretch
     * between two of its points runs into the body (its root, in the back, aside), a point is put
     * in beside the body there, and each half looked at again. A curve through such a way only
     * grazes the body, and the small corrections after it no longer have to choose a side.
     */
    private static Vector3f[] clearWay(SkinShape skin, Vector3f[] via) {
        List<Vector3f> out = new ArrayList<>();
        out.add(via[0]);
        for (int i = 0; i + 1 < via.length; i++) {
            // not out of the root (it starts in the back), nor down onto the wrist (it ends on the skin)
            if (i > 0 && i + 2 < via.length) detour(skin, via[i], via[i + 1], 5, out);
            out.add(via[i + 1]);
        }
        return out.toArray(new Vector3f[0]);
    }

    private static void detour(SkinShape skin, Vector3f a, Vector3f b, int depth, List<Vector3f> out) {
        if (depth == 0) return;
        boolean blocked = false;
        for (int k = 1; k < 8 && !blocked; k++) {
            Vector3f q = new Vector3f(a).lerp(b, k / 8.0F);
            // blocked only where it really runs into the skin, not where it merely passes close
            blocked = skin.nearest(new Vec3(q.x, q.y, q.z), 0).distance() < 0;
        }
        if (!blocked) return;
        Vector3f mid = new Vector3f(a).lerp(b, 0.5F);
        Vec3 clear = skin.outside(new Vec3(mid.x, mid.y, mid.z), WAY_ROOM);
        mid.set((float) clear.x, (float) clear.y, (float) clear.z);
        detour(skin, a, mid, depth - 1, out);
        out.add(mid);
        detour(skin, mid, b, depth - 1, out);
    }

    /**
     * Between a and b (not including either): if any of the stretch is in the skin, a point is
     * put there, moved out of it, and each half looked at again, so many times at most.
     */
    private static void refine(SkinShape skin, Vector3f a, Vector3f b, float ra, float rb, float aa, float ab, float room, int depth,
                               List<Vector3f> pts, List<Float> radius, List<Float> alpha) {
        if (depth == 0) return;
        // a corner can poke into a quarter of the stretch and miss its middle: look at three places
        boolean cuts = false;
        for (float f : new float[]{0.25F, 0.5F, 0.75F}) {
            Vector3f q = new Vector3f(a).lerp(b, f);
            if (skin.nearest(new Vec3(q.x, q.y, q.z), ra + (rb - ra) * f).distance() < 0) {
                cuts = true;
                break;
            }
        }
        if (!cuts) return;
        Vector3f mid = new Vector3f(a).lerp(b, 0.5F);
        float rm = (ra + rb) / 2, am = (aa + ab) / 2;
        Vec3 clear = skin.outside(new Vec3(mid.x, mid.y, mid.z), rm + room, new Vec3(a.x, a.y, a.z));
        mid.set((float) clear.x, (float) clear.y, (float) clear.z);
        refine(skin, a, mid, ra, rm, aa, am, room, depth - 1, pts, radius, alpha);
        pts.add(mid);
        radius.add(rm);
        alpha.add(am);
        refine(skin, mid, b, rm, rb, am, ab, room, depth - 1, pts, radius, alpha);
    }

    /** A Catmull-Rom curve through the points, t from 0 to 1. */
    private static Vector3f spline(Vector3f[] p, float t) {
        int segs = p.length - 1;
        float x = t * segs;
        int i = Math.min(segs - 1, (int) Math.floor(x));
        float f = x - i;
        Vector3f p0 = p[Math.max(0, i - 1)], p1 = p[i], p2 = p[i + 1], p3 = p[Math.min(segs, i + 2)];
        float f2 = f * f, f3 = f2 * f;
        return new Vector3f(
                0.5F * (2 * p1.x + (-p0.x + p2.x) * f + (2 * p0.x - 5 * p1.x + 4 * p2.x - p3.x) * f2 + (-p0.x + 3 * p1.x - 3 * p2.x + p3.x) * f3),
                0.5F * (2 * p1.y + (-p0.y + p2.y) * f + (2 * p0.y - 5 * p1.y + 4 * p2.y - p3.y) * f2 + (-p0.y + 3 * p1.y - 3 * p2.y + p3.y) * f3),
                0.5F * (2 * p1.z + (-p0.z + p2.z) * f + (2 * p0.z - 5 * p1.z + 4 * p2.z - p3.z) * f2 + (-p0.z + 3 * p1.z - 3 * p2.z + p3.z) * f3));
    }

    private static Vector3f rotate(Vector3f v, Vector3f axis, float angle) {
        return new Vector3f(v).rotateAxis(angle, axis.x, axis.y, axis.z);
    }

    private static float smooth(float lo, float hi, float x) {
        float t = Math.max(0, Math.min(1, (x - lo) / (hi - lo)));
        return t * t * (3 - 2 * t);
    }

    // ------------------------------------------------------------------ laying it down

    private static void emit(VertexConsumer vc, Matrix4f m, Mesh mesh, float widen, float fade, boolean core, Vector3f eye) {
        for (Tube t : mesh.tubes) tube(vc, m, t, t.fine() ? 1 + (widen - 1) * 0.3F : widen, fade, core, eye);
        for (Palm p : mesh.palms) palm(vc, m, p, widen, fade, core, eye);
    }

    /** The colour of shadow: black, with a faint violet sheen where the surface turns away; its haze thinning toward its edge. */
    private static void colour(VertexConsumer vc, Matrix4f m, Vector3f p, Vector3f normal, float alpha, boolean core, Vector3f eye) {
        Vector3f toEye = new Vector3f(eye).sub(p);
        float len = toEye.length();
        float facing = len < 1.0E-6F ? 1 : Math.abs(normal.dot(toEye) / len);
        if (core) {
            // still shadow, but with just enough of a sheen at its edges and of light from above
            // (the model's up is -y) for a hand's shape to read up close
            float rim = (float) Math.pow(1 - facing, 2.5);
            float top = Math.max(0, -normal.y) * 0.035F;
            vc.vertex(m, p.x, p.y, p.z).color(0.012F + 0.07F * rim + 0.8F * top, 0.006F + 0.02F * rim + 0.6F * top,
                    0.022F + 0.13F * rim + top, alpha).endVertex();
        } else {
            vc.vertex(m, p.x, p.y, p.z).color(0.03F, 0.0F, 0.06F, alpha * facing * facing).endVertex();
        }
    }

    private static void tube(VertexConsumer vc, Matrix4f m, Tube t, float widen, float fade, boolean core, Vector3f eye) {
        Vector3f[] pts = t.points();
        int n = pts.length, sides = t.fine() ? 7 : 10;
        Vector3f first = new Vector3f(pts[Math.min(1, n - 1)]).sub(pts[0]);
        if (first.lengthSquared() < 1.0E-12F) first.set(0, 0, 1);
        first.normalize();
        Vector3f ref = Math.abs(first.y) < 0.9F ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0);
        Vector3f right = new Vector3f(first).cross(ref).normalize();
        Vector3f[] prev = null, prevN = null;
        float prevA = 0;
        for (int i = 0; i < n; i++) {
            Vector3f tangent = new Vector3f(pts[Math.min(n - 1, i + 1)]).sub(pts[Math.max(0, i - 1)]);
            if (tangent.lengthSquared() < 1.0E-12F) tangent.set(first);
            tangent.normalize();
            // carried along the path, so the ring never flips where it turns upright
            right.sub(new Vector3f(tangent).mul(right.dot(tangent)));
            if (right.lengthSquared() < 1.0E-10F) right.set(tangent).cross(ref);
            right.normalize();
            Vector3f up = new Vector3f(right).cross(tangent).normalize();
            float r = t.radius()[i] * widen;
            Vector3f[] ring = new Vector3f[sides], normals = new Vector3f[sides];
            for (int k = 0; k < sides; k++) {
                double ang = k * Math.PI * 2 / sides;
                normals[k] = new Vector3f(right).mul((float) Math.cos(ang)).add(new Vector3f(up).mul((float) Math.sin(ang)));
                ring[k] = new Vector3f(pts[i]).add(new Vector3f(normals[k]).mul(r));
            }
            float a = t.alpha()[i] * fade;
            if (prev != null && (a > 0.002F || prevA > 0.002F)) {
                for (int k = 0; k < sides; k++) {
                    int k2 = (k + 1) % sides;
                    colour(vc, m, prev[k], prevN[k], prevA, core, eye);
                    colour(vc, m, ring[k], normals[k], a, core, eye);
                    colour(vc, m, ring[k2], normals[k2], a, core, eye);
                    colour(vc, m, prev[k2], prevN[k2], prevA, core, eye);
                }
            }
            prev = ring;
            prevN = normals;
            prevA = a;
        }
    }

    /** A flat palm with rounded edges, narrow at the wrist, widest across the knuckles; its haze only a thin edge. */
    private static void palm(VertexConsumer vc, Matrix4f m, Palm p, float widen, float fade, boolean core, Vector3f eye) {
        int sides = 14, rings = 8;
        float edge = 1 + (widen - 1) * 0.3F, flat = 1 + (widen - 1) * 0.15F;
        Vector3f along = p.along(), across = p.across(), thick = p.thick();
        Vector3f na = new Vector3f(along).normalize(), nc = new Vector3f(across).normalize(), nt = new Vector3f(thick).normalize();
        Vector3f[] prev = null, prevN = null;
        float a = p.alpha() * fade;
        for (int j = 0; j <= rings; j++) {
            double lat = -Math.PI / 2 + Math.PI * j / rings;
            Vector3f[] ring = new Vector3f[sides], normals = new Vector3f[sides];
            for (int k = 0; k < sides; k++) {
                double lon = k * Math.PI * 2 / sides;
                float x = soft(Math.cos(lat)) * soft(Math.cos(lon)), y = soft(Math.cos(lat)) * soft(Math.sin(lon)), z = soft(Math.sin(lat));
                float taper = 0.72F + 0.28F * (z + 1) / 2;
                ring[k] = new Vector3f(p.centre()).add(new Vector3f(across).mul(x * taper * edge)).add(new Vector3f(thick).mul(y * flat))
                        .add(new Vector3f(along).mul(z * edge));
                normals[k] = new Vector3f(nc).mul((float) (Math.cos(lat) * Math.cos(lon))).add(new Vector3f(nt).mul((float) (Math.cos(lat) * Math.sin(lon))))
                        .add(new Vector3f(na).mul((float) Math.sin(lat))).normalize();
            }
            if (prev != null) {
                for (int k = 0; k < sides; k++) {
                    int k2 = (k + 1) % sides;
                    colour(vc, m, prev[k], prevN[k], a, core, eye);
                    colour(vc, m, ring[k], normals[k], a, core, eye);
                    colour(vc, m, ring[k2], normals[k2], a, core, eye);
                    colour(vc, m, prev[k2], prevN[k2], a, core, eye);
                }
            }
            prev = ring;
            prevN = normals;
        }
    }

    /** A cosine pulled toward ±1: rounds become rounded boxes. */
    private static float soft(double c) {
        return (float) (Math.signum(c) * Math.pow(Math.abs(c), 0.55));
    }

    /** A soft round of smoke turned to the eye: dark in the middle, gone at the edge. */
    private static void puff(VertexConsumer vc, Matrix4f m, Puff p, Vector3f right, Vector3f up) {
        int seg = 12;
        float r = p.size();
        for (int ring = 0; ring < 2; ring++) {
            float r0 = ring == 0 ? 0 : r * 0.45F, r1 = ring == 0 ? r * 0.45F : r;
            float a0 = ring == 0 ? p.alpha() : p.alpha() * 0.6F, a1 = ring == 0 ? p.alpha() * 0.6F : 0;
            for (int k = 0; k < seg; k++) {
                double t0 = k * Math.PI * 2 / seg, t1 = (k + 1) * Math.PI * 2 / seg;
                Vector3f d0 = new Vector3f(right).mul((float) Math.cos(t0)).add(new Vector3f(up).mul((float) Math.sin(t0)));
                Vector3f d1 = new Vector3f(right).mul((float) Math.cos(t1)).add(new Vector3f(up).mul((float) Math.sin(t1)));
                smoke(vc, m, new Vector3f(p.centre()).add(new Vector3f(d0).mul(r0)), a0);
                smoke(vc, m, new Vector3f(p.centre()).add(new Vector3f(d0).mul(r1)), a1);
                smoke(vc, m, new Vector3f(p.centre()).add(new Vector3f(d1).mul(r1)), a1);
                smoke(vc, m, new Vector3f(p.centre()).add(new Vector3f(d1).mul(r0)), a0);
            }
        }
    }

    private static void smoke(VertexConsumer vc, Matrix4f m, Vector3f p, float a) {
        vc.vertex(m, p.x, p.y, p.z).color(0.02F, 0.0F, 0.04F, a).endVertex();
    }

    /** How it is laid down: blended as the game's own translucent things are, the haze writing no depth. */
    private static final class Types extends RenderType {
        static final RenderType HAZE = create("rangi_shadow_haze", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 1 << 17,
                false, false, CompositeState.builder().setShaderState(POSITION_COLOR_SHADER).setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL).setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_WRITE).createCompositeState(false));
        static final RenderType CORE = create("rangi_shadow_core", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 1 << 17,
                false, false, CompositeState.builder().setShaderState(POSITION_COLOR_SHADER).setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL).setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_DEPTH_WRITE).createCompositeState(false));

        private Types(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumbling, boolean sort,
                      Runnable setup, Runnable clear) {
            super(name, format, mode, size, crumbling, sort, setup, clear);
        }
    }
}
