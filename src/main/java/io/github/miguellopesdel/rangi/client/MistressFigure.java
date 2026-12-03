package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;

import java.util.List;

/**
 * How Amaya stands and moves: her model ({@code geo/arms_mistress.geo.json}) posed for one frame.
 * Gliding she leans in with her legs trailing; sat on her arm's palm she floats higher, thighs forward and skirts
 * spread; she points with her left arm at what she strikes; her head follows what she looks at; hair, coat, frills
 * and train sway, the halo turns, she blinks. What only shows when she fights (her wings of shadow) shows
 * only then. Units are the model's pixels from her feet. Her arms of shadow are drawn apart, by
 * {@link ClientMistress}, out of the tears behind her ({@link #rift}).
 */
public final class MistressFigure {
    /** One pixel of her in blocks: she stands 2.25 blocks to the top of her head. */
    static final float SCALE = 2.25F / 38.5F;
    /** How far the lash comes down to close the eye: from its rest to the eye's closing line (model pixels). */
    private static final float LASH_DROP = 1.08F;
    /** Her blinks: one in every stretch of five seconds, at a moment of its own; now and then twice (ticks). */
    private static final float BLINK_STRETCH = 100, DOUBLE_GAP = 8;
    /** Her eyes rest on something for about two seconds, then dart to the next (ticks), within this far (pixels). */
    private static final float GAZE_STRETCH = 40, GAZE_X = .22F, GAZE_Y = .1F;
    /** A breath every four seconds (ticks): shoulders and head rise this much (pixels). */
    private static final float BREATH = 80, BREATH_RISE = .12F;
    /** Now and then, standing still, she tilts her head, curious: once in a stretch of twelve seconds, for 2.5 s. */
    private static final float TILT_STRETCH = 240, TILT_HOLD = 50, TILT = 9;

    private MistressFigure() {
    }

    /** What she is doing this frame. */
    public record State(float time, float fury, float headYaw, float pitch, float walk, float stride, float sit, float strike,
                        float halo, float bow, float scorn, float scornYaw, int boredWith, float bored,
                        float carry, float sleep, float squint, float tuck, float shelter, int snow, float snowT, float cover, float lean) {
        /** Standing calm, nothing under way: for previews. */
        public State(float time, float fury, float headYaw, float pitch, float walk, float stride, float sit, float strike) {
            this(time, fury, headYaw, pitch, walk, stride, sit, strike, time * .9F, 0, 0, 0, -1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }

        /** How far she is seated on a hand: sat at rest or borne along, but not asleep (raw, 0 to 1). */
        public float seat() {
            return Math.max(sit, carry) * (1 - sleep);
        }
    }

    /** The bones she is posed by, found again whenever the model is (re)loaded. */
    static final class Rig {
        final GeoModel model;
        final int body, head, halo;
        final int[] legs, shins, arms, forearms, wings, eyes, lights, lashes, coat, petticoat, hair, train, locks;
        final List<Integer> roused;

        Rig(GeoModel model) {
            this.model = model;
            body = model.bone("body");
            head = model.bone("head");
            halo = model.bone("halo");
            legs = sides(model, "_leg");
            shins = sides(model, "_shin");
            arms = sides(model, "_arm");
            forearms = sides(model, "_forearm");
            wings = sides(model, "_wing");
            eyes = sides(model, "_eye");
            lights = sides(model, "_light");
            lashes = sides(model, "_lash");
            coat = numbered(model, "coat_", 9);
            petticoat = numbered(model, "petticoat_", 42);
            hair = numbered(model, "hair_", 11);
            train = numbered(model, "train_", 5);
            locks = new int[]{model.bone("right_lock_0"), model.bone("right_lock_1"), model.bone("left_lock_0"), model.bone("left_lock_1")};
            roused = model.bonesEndingWith("_roused");
        }

        /** Her right (-x, side -1) then her left. */
        private static int[] sides(GeoModel model, String suffix) {
            return new int[]{model.bone("right" + suffix), model.bone("left" + suffix)};
        }

        private static int[] numbered(GeoModel model, String prefix, int count) {
            int[] found = new int[count];
            for (int i = 0; i < count; i++) found[i] = model.bone(prefix + i);
            return found;
        }
    }

    /**
     * How high she floats over her feet's place, in pixels: a little while she glides; sat on her arm's palm, higher,
     * rising and settling as the palm breathes (once every second and a half). Takes the stride and sit as given in
     * the state, so the arms drawn apart can follow her.
     */
    static float lift(float time, float rawStride, float rawSit) {
        float glide = Math.min(1, rawStride * 1.6F), sat = (float) Mth.smoothstep(Mth.clamp(rawSit, 0, 1));
        return 1.2F * glide * (1 - sat) + sat * (5 + .6F * Mth.sin(time * Mth.TWO_PI / 30));
    }

    /** Where a tear hangs behind her, in blocks from her feet, before her turn (side -1 or 1). */
    static net.minecraft.world.phys.Vec3 rift(int side) {
        return new net.minecraft.world.phys.Vec3(side * 4.2 * SCALE, 28 * SCALE, -7 * SCALE);
    }

    /** Poses the model for this frame (from its rest pose: standing, calm, at time 0). */
    /** The face she chose to show (an ArmsMistress FACE_ kind), set by the renderer before each pose (previews: none). */
    static int face = ArmsMistress.FACE_NONE;

    static void pose(Rig rig, State state) {
        GeoModel m = rig.model;
        m.reset();
        float time = state.time();
        boolean roused = state.fury() > .5F;
        float stride = Math.min(1, state.stride() * 1.6F);
        float sit = (float) Mth.smoothstep(Mth.clamp(state.seat(), 0, 1)), sleep = (float) Mth.smoothstep(state.sleep());
        // settling into her seat she smooths her skirts with her hands (not when borne along)
        float smooth = state.carry() > .1F ? 0 : Mth.sin(Mth.clamp((state.sit() - .15F) / .7F, 0, 1) * Mth.PI);
        float tuck = envelope(state.tuck(), .3F, .7F);
        // the game of snow: hands cupped before her while she gathers and packs; the ball held ready in her right; thrown
        int snow = state.snow();
        float st = state.snowT();
        float cup = snow == ArmsMistress.SNOW_GATHER ? (float) Mth.smoothstep(Math.min(1, st / 8)) : snow == ArmsMistress.SNOW_PACK ? 1
                : snow == ArmsMistress.SNOW_HOLD || snow == ArmsMistress.SNOW_HURL ? 1 - (float) Mth.smoothstep(Math.min(1, st / 8)) : 0;
        float pat = snow == ArmsMistress.SNOW_PACK ? Mth.sin(st * 1.1F) : 0;
        // or stooped over the snow herself: down low, leaning far in, her hands scooping it up from the ground
        float stoop = stooping(snow, st);
        float[] scoopArm = scoopArm(st);
        float[] throwing = throwPose(snow, st);
        float strike = state.strike();
        // her moments: a bow (in and out), scorn of a blow (turned to it, held, let go), and when long idle a yawn
        float bow = Mth.sin(state.bow() * Mth.PI);
        float scorn = envelope(state.scorn(), .2F, .8F);
        // and her eyes covered with both hands, head bowed (her owner fallen)
        float cover = envelope(state.cover(), .15F, .85F);
        // leaning back on a wall, arms crossed, one ankle over the other
        float leaning = (float) Mth.smoothstep(state.lean()) * (1 - state.seat());
        float yawn = state.boredWith() == 0 ? Mth.sin(state.bored() * Mth.PI) : 0;

        // gliding she leans into it; sat, she leans back a touch into the palm; bowing, she leans forward
        m.offset(rig.body, 0, lift(time, state.stride(), state.seat()) - 1.2F * bow + 7 * sleep - STOOP_DROP * stoop, 0);
        // borne along she leans into the way; asleep she lies back on the air
        m.turn(rig.body, x(6 * stride * (1 - sit) - 5 * sit + 6 * state.carry() + 8 * bow - 7 * leaning - 85 * sleep + throwing[4] + STOOP_LEAN * stoop));

        for (int i = 0; i < 2; i++) {
            int s = i == 0 ? -1 : 1;
            // gliding: hardly a step at all, the legs drifting back from the knee, each its own way
            float wave = Mth.sin(time * Mth.TWO_PI / 60 + (s < 0 ? 0 : 1.7F));
            float glideHip = 3 + 4 * Mth.cos(state.walk() * .6662F + (s < 0 ? 0 : Mth.PI)) * .5F;
            float glideKnee = s < 0 ? 50 + 3 * wave : 25 - 5 * wave;
            // sat: thighs forward, one leg drawn in more than the other
            float sitHip = s < 0 ? -75 : -72.5F, sitKnee = s < 0 ? 107.5F : 80;
            // bowing: her right foot slides behind her and both knees bend (a curtsy)
            float bowHip = s < 0 ? 10 : -6, bowKnee = s < 0 ? 42 : 24;
            // sat, her right leg crosses over her left; asleep, her legs lie long, one knee a little drawn up
            float cross = s < 0 ? 16 : -4, crossHip = s < 0 ? -10 : 0, crossKnee = s < 0 ? -32 : 0;
            float sleepHip = s < 0 ? -12 : -2, sleepKnee = s < 0 ? 22 : 6;
            float hip = Mth.lerp(sit, glideHip * stride, sitHip + crossHip) + bowHip * bow * (1 - sit);
            float knee = Mth.lerp(sit, glideKnee * stride, sitKnee + crossKnee) + bowKnee * bow * (1 - sit);
            // (stooped: a deep squat, the thighs near level, the shins back; against her lean, which they share)
            hip = Mth.lerp(stoop, hip, (s < 0 ? -84 : -86) - STOOP_LEAN);
            knee = Mth.lerp(stoop, knee, s < 0 ? 138 : 142);
            m.set(rig.legs[i], new Quaternionf().rotationY(rad(cross * sit)).mul(x(Mth.lerp(sleep, hip, sleepHip))));
            m.set(rig.shins[i], x(Mth.lerp(sleep, knee, sleepKnee)));

            // arms: hanging a little open; sat, folded into the lap; the left one points at what she strikes
            float point = s > 0 ? strike : 0;
            float upper = Mth.lerp(sit, -4 + 8 * stride, -30), lower = Mth.lerp(sit, -12, -58);
            float fold = -s * 32 * sit, flare = Mth.lerp(sit, 9, 4);
            upper = Mth.lerp(point, upper, -84);
            lower = Mth.lerp(point, lower, 4);
            flare = Mth.lerp(point, flare, 3);
            fold *= 1 - point;
            // bowing, she holds her skirts out a little; settling, her hands sweep over her lap
            upper = Mth.lerp(bow, upper, -6);
            lower = Mth.lerp(bow, lower, -32) - 22 * smooth;
            flare = Mth.lerp(bow, flare, 24);
            fold += -s * 14 * smooth * Mth.sin(time * .45F);
            // the game of snow: cupped hands, patting the snow into a ball; her right arm holds it up and throws it
            upper = Mth.lerp(cup, upper, -28);
            lower = Mth.lerp(cup, lower, -72) + 5 * pat * cup;
            fold = Mth.lerp(cup, fold, -s * 36) - s * 7 * pat * (s < 0 ? 1 : -1);
            flare = Mth.lerp(cup, flare, 3);
            upper = Mth.lerp(stoop, upper, scoopArm[0] - STOOP_LEAN);
            lower = Mth.lerp(stoop, lower, scoopArm[1]);
            fold = Mth.lerp(stoop, fold, -s * 22);
            flare = Mth.lerp(stoop, flare, 5);
            if (s < 0 && throwing[0] > 0) {
                upper = Mth.lerp(throwing[0], upper, throwing[1]);
                lower = Mth.lerp(throwing[0], lower, throwing[2]);
                flare = Mth.lerp(throwing[0], flare, throwing[3]);
                fold *= 1 - throwing[0];
            }
            // leaning, her arms folded across her waist (the right over the left)
            upper = Mth.lerp(leaning, upper, -48);
            lower = Mth.lerp(leaning, lower, -84 - (s < 0 ? 10 : 0));
            fold = Mth.lerp(leaning, fold, -s * 40);
            flare = Mth.lerp(leaning, flare, 20);
            // covering her eyes: each hand up over its own eye, palms in, the elbows out to her sides
            upper = Mth.lerp(cover, upper, -70);
            lower = Mth.lerp(cover, lower, -110);
            fold = Mth.lerp(cover, fold, s * 10);
            flare = Mth.lerp(cover, flare, 40);
            // asleep, her hands rest folded on her breast
            upper = Mth.lerp(sleep, upper, -38);
            lower = Mth.lerp(sleep, lower, -98);
            fold = Mth.lerp(sleep, fold, -s * 52);
            flare = Mth.lerp(sleep, flare, 6);
            m.set(rig.arms[i], z(s * flare).mul(x(upper)));
            m.set(rig.forearms[i], x(lower).mul(z(fold)));

            float beat = 3 * Mth.sin(time * .045F + s), rest = 3 * Mth.sin(s);
            // roused, the wings open all at once; calmed, they fold away slowly (her fury falls slowly)
            float open = (float) Mth.smoothstep(Mth.clamp((state.fury() - .5F) * 2, 0, 1));
            m.turn(rig.wings[i], z(-s * (beat - rest) + s * 70 * (1 - open)));
            m.scale(rig.wings[i], .25F + .75F * open, .25F + .75F * open, 1);
            m.show(rig.wings[i], roused);
        }
        for (int bone : rig.roused) m.show(bone, roused);

        // the head follows what she looks at, and now and then, idle, tilts a little to one side
        float idle = (1 - stride) * (1 - strike);
        // struck, she turns slowly to whoever did it, chin up; bowing she looks down; yawning, her head tips back
        // (the head's yaw is given as the body's less the head's; the blow's, as its own less the body's)
        float yaw = state.headYaw() - Mth.clamp(state.scornYaw(), -70, 70) * scorn;
        // (gathering and packing she looks down at the snow, then at her hands)
        float snowLook = snow == ArmsMistress.SNOW_GATHER ? 18 * cup : snow == ArmsMistress.SNOW_PACK ? 22 : 10 * stoop;
        float pitch = (Mth.clamp(state.pitch(), -30, 30) + snowLook + 14 * bow + 18 * cover - 6 * scorn - 12 * yawn - 5 * state.shelter()) * (1 - sleep) + 6 * sleep;
        // tucking her hair back, she leans her head a touch toward that side
        float lean = (tilt(time) * idle * (1 - scorn) + 4 * tuck) * (1 - sleep);
        m.set(rig.head, new Quaternionf().rotationY(rad(yaw * (1 - sleep))).mul(x(pitch)).mul(z(lean)));
        // breathing: the shoulders and the head rise and settle; a yawn lifts the shoulders
        // (asleep, slower and deeper)
        float breath = BREATH_RISE * (1 + .6F * sleep) * Mth.sin(time * Mth.TWO_PI / (BREATH * (1 + .5F * sleep)));
        m.offset(rig.head, 0, breath, 0);
        for (int arm : rig.arms) m.offset(arm, 0, breath * .8F + .4F * yawn, 0);
        m.set(rig.halo, x(-12).mul(new Quaternionf().rotationY(rad(state.halo()))));

        // her mouth: a calm smile at rest, a level line on guard or scorning, a sidelong smile roused, open in a
        // strike or a yawn
        int calm = m.bone("mouth"), level = m.bone("mouth_flat"), sly = m.bone("mouth_smirk"), opened = m.bone("mouth_open");
        // (at play with the snow she smiles sidelong; hurling it, her mouth sets)
        boolean playing = snow == ArmsMistress.SNOW_HOLD || snow == ArmsMistress.SNOW_THROW;
        // (her eyes covered, never a smile: the level line)
        int mouth = cover > .05F ? level : sleep > .5F ? calm : snow == ArmsMistress.SNOW_HURL ? level : playing ? sly
                : strike > .3F || yawn > .3F ? opened : scorn > .1F ? level : state.fury() >= .65F ? sly : state.fury() >= .15F ? level : calm;
        // a face she chose to show while speaking wins, but never a smile behind covered eyes
        if (face == ArmsMistress.FACE_SMILE && cover <= .05F) mouth = calm;
        else if (face == ArmsMistress.FACE_SMIRK && cover <= .05F) mouth = sly;
        else if (face == ArmsMistress.FACE_STERN) mouth = level;
        else if (face == ArmsMistress.FACE_OPEN) mouth = opened;
        if (mouth < 0) mouth = calm;
        for (int bone : new int[]{calm, level, sly, opened}) m.show(bone, bone == mouth);

        // what sways, from how it hung at rest; sat, the skirts spread over the palm and the train is drawn out behind
        for (int i = 0; i < rig.coat.length; i++) {
            // (bowing, the front of the coat is held out: its panels toward her front, 40 degrees apart from 40)
            float front = Math.max(0, Mth.cos((40 + i * 35) * Mth.DEG_TO_RAD));
            m.turn(rig.coat[i], x(-24 * sit - 70 * stoop - 14 * bow * front + 40 * sleep + 1.5F * (Mth.sin(time * .05F + i) - Mth.sin(i))));
        }
        for (int i = 0; i < rig.petticoat.length; i++) {
            int k = i % 14;
            m.turn(rig.petticoat[i], x(-20 * sit - 55 * stoop + Mth.sin(time * .06F + k) - Mth.sin(k)));
        }
        for (int k = 0; k < rig.hair.length; k++)
            m.turn(rig.hair[k], x(1.2F * (Mth.sin(time * .05F - k * .4F) - Mth.sin(-k * .4F)) + 30 * sleep));
        for (int j = 0; j < 4; j++) {
            int s = j < 2 ? -1 : 1, n = j % 2;
            // (her right locks are the ones a hand of shadow tucks back)
            m.turn(rig.locks[j], x(Mth.sin(time * .05F + s + n) - Mth.sin(s + n) + 25 * sleep + (s < 0 ? 38 * tuck : 0)));
        }
        for (int seg = 0; seg < rig.train.length; seg++)
            m.turn(rig.train[seg], x((seg == 0 ? 26 * sit + 60 * stoop : -6 * sit) + 2 * (Mth.sin(time * .05F - seg) - Mth.sin(-seg))));

        // a blink: the eye squashes to its closing line as the lash comes down onto it; after it the eye's catchlight
        // sways and settles, as a wet eye's light does (the second, lighter blink sways it less)
        // sat a while, she grows drowsy: her blinks slow to half speed
        int k = (int) Math.floor(time / BLINK_STRETCH);
        float in = time - k * BLINK_STRETCH, at = 8 + 60 * noise(k), pace = 1 - .5F * sit;
        float since = (in - at) * pace, sway = .5F;
        if (noise(k * 7 + 3) < .3F && in >= at + DOUBLE_GAP) {
            since = (in - at - DOUBLE_GAP) * pace;
            sway = .25F;
        }
        // scorning, her eyes half lidded; yawning, nearly shut
        float closed = Math.max(Math.max(Math.max(closing(since), sleep), cover), Math.max(Math.max(.4F * scorn, .85F * yawn), .35F * state.squint()));
        if (snow == ArmsMistress.SNOW_HURL) closed = Math.max(closed, .3F);
        float settle = (since - 5) / 20;
        float glint = settle > 0 && settle < 1.5F ? sway * Mth.sin(settle * Mth.TWO_PI * 4) * (float) Math.exp(-5 * settle) : 0;
        for (int i = 0; i < 2; i++) {
            m.scale(rig.eyes[i], 1, 1 - .985F * closed, 1);
            m.offset(rig.lashes[i], 0, -LASH_DROP * closed, 0);
            m.offset(rig.lights[i], glint, 0, 0);
        }
        // the eyes are never quite still: they rest on something, then dart to the next, and lead where the head turns
        int j = (int) Math.floor(time / GAZE_STRETCH);
        float dart = (float) Mth.smoothstep(Math.min(1, (time - j * GAZE_STRETCH) / 2));
        float lead = Mth.clamp(state.headYaw() / 50, -1, 1) * .12F;
        float gx = Mth.lerp(dart, gaze(j - 1, 0), gaze(j, 0)) * GAZE_X + lead, gy = Mth.lerp(dart, gaze(j - 1, 1), gaze(j, 1)) * GAZE_Y;
        for (int eye : rig.eyes) m.offset(eye, gx, gy, 0);
    }

    /**
     * Her right arm in the game of snow, ticks into a phase: how far it takes the arm over, and the upper arm, the
     * forearm and the flare it takes it to, and how far she leans with it. Held ready: forward at her chest. Thrown:
     * drawn back over her shoulder, then swung through. Hurled: drawn further back as she leans away, swung through
     * hard as she leans into it.
     */
    static float[] throwPose(int snow, float t) {
        if (snow == ArmsMistress.SNOW_HOLD) return new float[]{(float) Mth.smoothstep(Math.min(1, t / 8)), -18, -88, 14, 0};
        boolean hard = snow == ArmsMistress.SNOW_HURL;
        if (snow != ArmsMistress.SNOW_THROW && !hard) return new float[]{0, 0, 0, 0, 0};
        float back = hard ? 9 : 5, through = back + (hard ? 2 : 3), end = hard ? ArmsMistress.HURL : ArmsMistress.THROW;
        if (t < back) {
            float k = (float) Mth.smoothstep(t / back);
            return new float[]{1, Mth.lerp(k, -18, hard ? -172 : -165), Mth.lerp(k, -88, hard ? -30 : -35), Mth.lerp(k, 14, hard ? 26 : 22), hard ? -8 * k : 0};
        }
        if (t < through) {
            float k = (t - back) / (through - back);
            return new float[]{1, Mth.lerp(k, hard ? -172 : -165, hard ? -40 : -55), Mth.lerp(k, hard ? -30 : -35, hard ? 0 : -8), Mth.lerp(k, hard ? 26 : 22, 8), hard ? Mth.lerp(k, -8, 16) : 0};
        }
        float k = 1 - (float) Mth.smoothstep(Math.min(1, (t - through) / (end - through)));
        return new float[]{k, hard ? -40 : -55, hard ? 0 : -8, 8, hard ? 16 * k : 0};
    }

    /**
     * The snowball in her hands: how big (0 none, 1 whole), and whether it is between both hands (gathering and
     * packing) or in her right. It grows as she gathers and packs; it leaves her hand when she lets it go.
     */
    static float ball(int snow, float t) {
        return switch (snow) {
            case ArmsMistress.SNOW_GATHER, ArmsMistress.SNOW_STOOP -> .15F + .25F * Math.min(1, t / ArmsMistress.GATHER);
            case ArmsMistress.SNOW_PACK -> .4F + .6F * Math.min(1, t / ArmsMistress.PACK);
            case ArmsMistress.SNOW_HOLD -> 1;
            case ArmsMistress.SNOW_THROW -> t < 6 ? 1 : 0;
            case ArmsMistress.SNOW_HURL -> t < 9 ? 1 : 0;
            default -> 0;
        };
    }

    static boolean ballBetweenHands(int snow) {
        return snow == ArmsMistress.SNOW_GATHER || snow == ArmsMistress.SNOW_STOOP || snow == ArmsMistress.SNOW_PACK;
    }

    /** How deep she drops stooping (pixels: hips from 19 to about 9 above the ground, her boots on it) and how far she leans in (degrees). */
    private static final float STOOP_DROP = 10.3F, STOOP_LEAN = 45;

    /** How far she is stooped over the snow, ticks into gathering it by hand: down in under half a second, up at the end. */
    static float stooping(int snow, float t) {
        if (snow != ArmsMistress.SNOW_STOOP) return 0;
        return (float) Mth.smoothstep(Mth.clamp(Math.min(t / 8, (ArmsMistress.GATHER - t) / 8), 0, 1));
    }

    /**
     * Her arms scooping snow, against her body (upper arm, forearm): down to the ground before her, a moment there,
     * then up to her breast with it; three times.
     */
    static float[] scoopArm(float t) {
        float c = t % 20 / 20;
        float[] ground = {-57, -8}, breast = {-85, -75};
        float k = c < .45F ? (float) Mth.smoothstep(c / .45F) : c < .6F ? 1 : 1 - (float) Mth.smoothstep((c - .6F) / .4F);
        return new float[]{Mth.lerp(k, breast[0], ground[0]), Mth.lerp(k, breast[1], ground[1])};
    }

    /** 0 to 1 and back over t in [0, 1]: rising until {@code up}, held, falling after {@code down}. */
    private static float envelope(float t, float up, float down) {
        if (t <= 0 || t >= 1) return 0;
        return (float) Mth.smoothstep(t < up ? t / up : t > down ? (1 - t) / (1 - down) : 1);
    }

    /** A steady pseudo-random number in [0, 1) for each whole n. */
    private static float noise(int n) {
        return Mth.frac(Mth.sin(n * 12.9898F + 4.1F) * 43758.547F);
    }

    /** Where her eyes rest in the n-th stretch, -1 to 1 on an axis; every third time straight ahead. */
    private static float gaze(int n, int axis) {
        if (Math.floorMod(n, 3) == 0) return 0;
        return noise(n * 31 + axis * 17) * 2 - 1;
    }

    /** Her idle head tilt, in degrees: eased in and out over half a second, to a side of its own each time. */
    private static float tilt(float time) {
        int k = (int) Math.floor(time / TILT_STRETCH);
        float start = 40 + 120 * noise(k * 13 + 5), in = time - k * TILT_STRETCH - start;
        if (in < 0 || in > TILT_HOLD) return 0;
        float ease = (float) Mth.smoothstep(Math.min(1, Math.min(in, TILT_HOLD - in) / 10));
        return (noise(k * 13 + 6) < .5F ? -TILT : TILT) * ease;
    }

    /** How closed the eye is, ticks into a blink: shut in a tick and a half, held, open again by the fifth. */
    static float closing(float ticks) {
        if (ticks < 0 || ticks > 5) return 0;
        if (ticks < 1.5F) return (float) Mth.smoothstep(ticks / 1.5F);
        if (ticks < 2.5F) return 1;
        return 1 - (float) Mth.smoothstep((ticks - 2.5F) / 2.5F);
    }

    private static Quaternionf x(float degrees) {
        return new Quaternionf().rotationX(rad(degrees));
    }

    private static Quaternionf z(float degrees) {
        return new Quaternionf().rotationZ(rad(degrees));
    }

    private static float rad(float degrees) {
        return degrees * Mth.DEG_TO_RAD;
    }
}
