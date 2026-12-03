package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.metreas.Metreas.Move;
import io.github.miguellopesdel.rangi.metreas.Metreas.Part;
import org.joml.Quaternionf;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Metreas's poses: how far each bone turns from its rest, in the model file's own terms ([x, y, z] degrees, applied
 * as the editor applies them), for the part of the move she is in. Each move's windup ends where its blade starts,
 * and its recovery starts where the blade stopped, so the parts join without a jump. Kept free of the game's classes
 * so the same numbers can be rendered offline before they are seen in game.
 */
public final class MetreasFigure {
    /** Her height in the model's pixels, and so the scale that makes her a player's height. */
    static final float SCALE = 1.95F / 38.4F;

    /** What the pose depends on. Progress is 0 to 1 through the part; walk from the game's walk animation. */
    public record State(Move move, Part part, float progress, int cut, float walkPosition, float walkSpeed, float age,
                        float headYaw, float headPitch) {
    }

    // Normalized fixation points. Returning to centre between glances gives the eyes time to rest.
    private static final float[] LOOK_X = {0, .82F, .22F, -.68F, 0, -.34F, .56F};
    private static final float[] LOOK_Y = {0, .15F, -.42F, .24F, 0, -.18F, .36F};
    private static final int LOOK_INTERVAL = 43;

    private static float fixation(float time, float[] points, float delay, float duration) {
        int beat = (int) Math.floor(time / LOOK_INTERVAL);
        float t = Math.max(0, Math.min(1, (time - beat * LOOK_INTERVAL - delay) / duration));
        float from = points[Math.floorMod(beat - 1, points.length)];
        float to = points[Math.floorMod(beat, points.length)];
        return from + (to - from) * t * t * (3 - 2 * t);
    }

    private static float eyeClosure(float age) {
        int beat = (int) Math.floor(age / LOOK_INTERVAL);
        float phase = age - beat * LOOK_INTERVAL;
        return switch (Math.floorMod(beat, 8)) {
            case 1, 6 -> MistressFigure.closing(phase - 32);
            case 3 -> Math.max(MistressFigure.closing(phase - 24), MistressFigure.closing(phase - 33));
            default -> 0;
        };
    }

    private MetreasFigure() {
    }

    /** Every turned bone, by name: [x, y, z] degrees on top of its rest. */
    public static Map<String, float[]> angles(State s) {
        return angles(s, s.part() != Part.NONE);
    }

    private static Map<String, float[]> angles(State s, boolean engaged) {
        Map<String, float[]> a = new LinkedHashMap<>();
        float side = s.cut() % 2 == 0 ? 1 : -1;
        float p = s.progress();
        // the guard every move starts from and comes back to: Tenente held low and forward, the left hand loose
        Pose guard = new Pose().arm("right", -38, 8, 0).forearm("right", -22).arm("left", -8, 0, -10).forearm("left", -18)
                .chest(1, -13, -2).head(-3, 10, 1).leg("left", 5).leg("right", -5);
        Pose from, to;
        switch (s.part()) {
            case STAGGER -> {
                // posture broken: bowed, the sword hanging, one knee giving
                Pose broken = new Pose().chest(26, 0, 0).head(18, 0, 0).arm("right", -6, 0, 6).forearm("right", -8)
                        .arm("left", -14, 0, -6).forearm("left", -10).leg("right", -24).shin("right", 30).leg("left", 10);
                from = guard;
                to = broken;
                p = Math.min(1, p * 5);
            }
            case WINDUP -> {
                from = s.move() == Move.COMBO && s.cut() > 0 ? end(s.move(), -side) : guard;
                to = raised(s.move(), side);
                p = ease(p);
            }
            case ACTIVE -> {
                from = raised(s.move(), side);
                to = end(s.move(), side);
                p = snap(p);
            }
            case RECOVER -> {
                from = end(s.move(), side);
                to = guard;
                p = ease(p);
            }
            default -> {
                Pose rest = engaged ? guard : new Pose().chest(-1, -5, 1).head(1, 4, -1).leg("left", -4).shin("left", 6)
                        .leg("right", 2).arm("right", 4, -8, 5).forearm("right", -6)
                        .hand("right", 39).arm("left", 2, 0, -4).forearm("left", -5);
                from = rest;
                to = rest;
            }
        }
        Pose pose = Pose.lerp(from, to, p);
        pose.into(a);
        // walking: the legs swing, the left arm with them, the coat's skirts flare
        float stride = s.walkPosition() * .6662F;
        float pace = Math.min(1, s.walkSpeed());
        float swing = (float) Math.cos(stride) * (s.part() == Part.NONE ? 32 : 40) * pace;
        if (s.part() != Part.STAGGER) {
            add(a, "right_leg", swing, 0, 0);
            add(a, "left_leg", -swing, 0, 0);
            add(a, "right_shin", Math.max(0, -swing) * .6F, 0, 0);
            add(a, "left_shin", Math.max(0, swing) * .6F, 0, 0);
            add(a, "left_arm", (s.part() == Part.NONE ? .5F : -.5F) * swing, 0, 0);
        }
        if (s.part() == Part.NONE) {
            // Hips lead the step; shoulders and gaze counterturn to keep her balanced.
            float step = (float) Math.cos(stride) * pace;
            float passing = (float) Math.sin(stride) * pace;
            float weight = (float) Math.sin(s.age() * .041F) * (1 - pace);
            float lift = (float) Math.sin(s.age() * .081F - .6F) * (1 - pace);
            add(a, "body", 1.6F * pace, 4 * step + 1.8F * weight, 2 * passing + 1.5F * weight);
            add(a, "chest", -lift, -8 * step - 3 * weight, -3 * passing - 2 * weight);
            add(a, "neck", -.8F * lift, 2 * step, passing + weight);
            add(a, "left_leg", 0, 0, -1.5F * weight);
            add(a, "right_leg", 0, 0, -1.5F * weight);
            add(a, "left_forearm", -3 * lift - 5 * passing, 0, 0);
            add(a, "right_arm", -swing * (engaged ? .1F : .32F), 0, -weight);
            add(a, "right_forearm", 2 * lift + 3 * passing, 0, 0);
            add(a, "left_hand", 2 * lift - 3 * passing, 0, weight);
            for (int link = 0; link < 3; link++) {
                float follow = (float) Math.sin(stride - .45F * (link + 1)) * pace;
                add(a, "hair_tail_" + link, 0, 2 * follow, follow);
            }
        }
        float flare = Math.min(1, s.walkSpeed()) * 14 + (s.part() == Part.ACTIVE ? 10 : 0);
        add(a, "coat_back_right", -flare + swing * .2F, 0, 0);
        add(a, "coat_back_left", -flare - swing * .2F, 0, 0);
        add(a, "coat_side_right", 0, 0, flare * .4F);
        add(a, "coat_side_left", 0, 0, -flare * .4F);
        add(a, "coat_front_right", swing * .3F, 0, 0);
        add(a, "coat_front_left", -swing * .3F, 0, 0);
        // A steady crosswind catches the loose hem and travels down the ponytail.
        float wind = (float) Math.sin(s.age() * .075F);
        float trailing = (float) Math.cos(stride - .6F) * pace;
        add(a, "coat_hem_left", -3 - 6 * trailing - 2 * wind, 0, -wind);
        add(a, "coat_hem_right", -3 + 6 * trailing - 2 * wind, 0, wind);
        add(a, "coat_back_left", -3 - 2 * wind, 0, -2);
        add(a, "coat_back_right", -2 - wind, 0, 1);
        if (s.part() == Part.NONE) {
            // Each half opens ahead of its thigh; the other half hangs under its own weight.
            for (int sign : new int[]{-1, 1}) {
                String half = sign < 0 ? "right" : "left";
                float thigh = -sign * swing;
                float back = Math.max(0, thigh);
                float front = Math.max(0, -thigh);
                a.put("coat_back_" + half, new float[]{12 + back + pace * 3 + wind, 0, -sign * 2});
                a.put("coat_front_" + half, new float[]{-9 - front - pace * 2, 0, -sign * 2});
                a.put("coat_side_" + half, new float[]{thigh * .34F, 0, -sign * (5 + pace * 4)});
            }
        }
        add(a, "forelock", -1.5F + wind, 0, 2 * wind);
        for (int link = 0; link < 3; link++) {
            float ripple = (float) Math.sin(s.age() * .075F - link * .65F);
            add(a, "hair_tail_" + link, flare * (.4F - link * .08F), 2 * ripple, 3 + 3 * ripple);
        }
        // the head looks where she looks (not while broken)
        if (s.part() != Part.STAGGER) add(a, "head", s.headPitch(), s.headYaw(), 0);
        if (!engaged && s.part() == Part.NONE) {
            float still = 1 - Math.min(1, s.walkSpeed());
            float yaw = fixation(s.age(), LOOK_X, 4, 9);
            float pitch = fixation(s.age(), LOOK_Y, 4, 9);
            add(a, "head", -2.5F * pitch * still, 5 * yaw * still, -yaw * still);
        }
        // breathing
        add(a, "chest", (float) Math.sin(s.age() * 0.08F) * 1.2F, 0, 0);
        return a;
    }

    /** Where each move's windup ends: the blade drawn and held, its tell. */
    private static Pose raised(Move move, float side) {
        return switch (move) {
            // over the shoulder of the side the cut comes from
            case COMBO -> new Pose().arm("right", -150, 0, 0).forearm("right", -30).arm("left", -20, 0, -18).forearm("left", -20)
                    .chest(-4, -24 * side, 0).head(0, 18 * side, 0);
            // drawn back to the hip, the point forward, leaning in
            case THRUST -> new Pose().arm("right", 10, -30, 0).forearm("right", -70).hand("right", 55).arm("left", -60, 0, -20).forearm("left", -20)
                    .chest(14, 30, 0).head(-8, -24, 0).leg("right", 20).leg("left", -28).shin("left", 10);
            // both hands high over the head, leaning back: slow, unmistakable
            case PERILOUS -> new Pose().arm("right", -160, 0, -24).forearm("right", -10).arm("left", -152, 0, 24).forearm("left", -28)
                    .chest(-12, 10, 0).head(10, 0, 0).leg("right", 14).leg("left", -18);
            // braced to spring back
            case BACKSTEP -> new Pose().arm("right", -60, 0, 20).forearm("right", -40).arm("left", -30, 0, -30).forearm("left", -20)
                    .chest(16, 0, 0).leg("right", -30).shin("right", 50).leg("left", -30).shin("left", 50);
            case FLANK -> new Pose().chest(18, -28, 19 * side).head(-10, 16, -12 * side)
                    .arm("right", -42, 35, 28).forearm("right", -68).leg("left", -38).shin("left", 52);
            case VAULT -> new Pose().chest(24, -15, 0).arm("right", -142, 5, 18).forearm("right", -54)
                    .arm("left", -64, 2, -30).leg("right", -40).shin("right", 62).leg("left", -28).shin("left", 48);
            case NONE -> new Pose();
        };
    }

    /** Where the blade stops. */
    private static Pose end(Move move, float side) {
        return switch (move) {
            case COMBO -> new Pose().arm("right", -55, -40 * side, 0).forearm("right", -10).hand("right", 55).arm("left", -10, 0, -14).forearm("left", -10)
                    .chest(10, 34 * side, 0).head(-6, -20 * side, 0).leg("right", -12).leg("left", 12);
            case THRUST -> new Pose().arm("right", -88, 0, 0).forearm("right", 0).hand("right", 88).arm("left", 20, 0, -24).forearm("left", -10)
                    .chest(16, -12, 0).head(-14, 10, 0).leg("right", -34).leg("left", 24).shin("left", 16);
            case PERILOUS -> new Pose().arm("right", -40, 0, 0).forearm("right", -6).arm("left", -44, 0, 0).forearm("left", -10)
                    .chest(28, -30, 0).head(-24, 20, 0).leg("right", -30).shin("right", 26).leg("left", 22);
            case BACKSTEP -> new Pose().arm("right", -70, -30, 0).forearm("right", -4).hand("right", 70).arm("left", -10, 0, -30).forearm("left", -10)
                    .chest(6, -20, 0).leg("right", 18).leg("left", -12);
            case FLANK -> new Pose().chest(9, 48, -8 * side).arm("right", -76, -50, -18).hand("right", 64)
                    .arm("left", 22, 0, -27).leg("right", -24).shin("left", 24);
            case VAULT -> new Pose().chest(31, 12, -4).head(-19, 0, 0).arm("right", -39, -10, 0)
                    .hand("right", 48).arm("left", 28, 0, -38).leg("right", -51).shin("right", 54).leg("left", 26);
            case NONE -> new Pose();
        };
    }

    /** The blade gathers, then goes through all at once. */
    private static float snap(float p) {
        // Most of the arc passes early, then the blade settles through the rest of the hit window.
        float remaining = 1 - p;
        return 1 - remaining * remaining * remaining;
    }

    private static float ease(float p) {
        return 1 - (1 - p) * (1 - p);
    }

    private static void add(Map<String, float[]> a, String bone, float x, float y, float z) {
        float[] v = a.computeIfAbsent(bone, k -> new float[3]);
        v[0] += x;
        v[1] += y;
        v[2] += z;
    }

    /** A rotation in the file's terms (as the model's reader turns a file rotation), for a bone in the model's frame. */
    static Quaternionf rotation(float[] degrees) {
        return new Quaternionf().rotateZ((float) Math.toRadians(-degrees[2])).rotateY((float) Math.toRadians(-degrees[1]))
                .rotateX((float) Math.toRadians(degrees[0]));
    }

    /** Puts the pose on the model: every bone back to rest, then turned. */
    static void apply(GeoModel model, Map<String, float[]> angles) {
        model.reset();
        for (Map.Entry<String, float[]> e : angles.entrySet()) model.turn(model.bone(e.getKey()), rotation(e.getValue()));
    }

    static void apply(GeoModel model, State state, boolean engaged) {
        apply(model, angles(state, engaged));
        if (state.part() == Part.NONE) {
            float pace = Math.min(1, state.walkSpeed());
            float stride = state.walkPosition() * .6662F;
            float shift = (float) Math.sin(state.age() * .041F) * (1 - pace);
            float passing = (float) Math.sin(stride);
            model.offset(model.bone("body"), .28F * shift + .32F * passing * pace,
                    -.35F * passing * passing * pace, 0);
        }
        float time = state.age();
        float blink = eyeClosure(time);
        float scan = engaged || state.part() != Part.NONE ? 0 : 1;
        float gaze = .19F * scan * fixation(time, LOOK_X, 0, 2)
                + .08F * Math.max(-1, Math.min(1, state.headYaw() / 50));
        float gazeY = .14F * scan * fixation(time, LOOK_Y, 0, 2);
        for (String side : new String[]{"right", "left"}) {
            int eye = model.bone(side + "_eye");
            model.scale(eye, 1, 1 - .985F * blink, 1);
            model.offset(eye, gaze * (1 - blink), gazeY * (1 - blink), 0);
            model.offset(model.bone(side + "_lash"), 0, -.95F * blink, 0);
        }
        boolean open = state.part() == Part.ACTIVE || state.part() == Part.STAGGER;
        model.show(model.bone("mouth"), !open);
        model.show(model.bone("mouth_open"), open);
    }

    /** A set of bone angles that can be blended with another. */
    private static final class Pose {
        final Map<String, float[]> bones = new LinkedHashMap<>();

        Pose put(String bone, float x, float y, float z) {
            bones.put(bone, new float[]{x, y, z});
            return this;
        }

        Pose arm(String side, float x, float y, float z) {
            return put(side + "_arm", x, y, z);
        }

        Pose forearm(String side, float x) {
            return put(side + "_forearm", x, 0, 0);
        }

        /** The wrist: 0 holds the blade across the forearm's line, 90 lays it along it. */
        Pose hand(String side, float x) {
            return put(side + "_hand", x, 0, 0);
        }

        Pose leg(String side, float x) {
            return put(side + "_leg", x, 0, 0);
        }

        Pose shin(String side, float x) {
            return put(side + "_shin", x, 0, 0);
        }

        Pose chest(float x, float y, float z) {
            return put("chest", x, y, z);
        }

        Pose head(float x, float y, float z) {
            return put("head", x, y, z);
        }

        void into(Map<String, float[]> a) {
            for (Map.Entry<String, float[]> e : bones.entrySet()) add(a, e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2]);
        }

        static Pose lerp(Pose from, Pose to, float t) {
            Pose out = new Pose();
            for (String bone : from.bones.keySet()) out.bones.put(bone, new float[3]);
            for (String bone : to.bones.keySet()) out.bones.putIfAbsent(bone, new float[3]);
            for (Map.Entry<String, float[]> e : out.bones.entrySet()) {
                float[] f = from.bones.getOrDefault(e.getKey(), new float[3]), g = to.bones.getOrDefault(e.getKey(), new float[3]);
                for (int k = 0; k < 3; k++) e.getValue()[k] = f[k] + (g[k] - f[k]) * t;
            }
            return out;
        }
    }
}
