package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;


import static io.github.miguellopesdel.rangi.client.VoxelFigure.*;

/**
 * The Mistress of the Arms, built the way the best character models are: a small head of 6.65 px, long legs, eyes low
 * and wide under a lash that stands out of the face, hair of thick slabs. What only shows when she fights (wings of
 * shadow, her sceptre and its seal) shows only then. Units are pixels from her feet; one "unit" of that construction
 * is 0.95 px. Her arms of shadow are drawn apart, by {@link ClientMistress}, out of the tears behind her ({@link #rift}).
 */
public final class MistressFigure {
    static final double U = .95;
    /** One pixel of her in blocks: she stands 2.25 blocks to the top of her head. */
    static final float SCALE = 2.25F / 38.5F;
    static final int SKIN = 0xfff9e3da, SKIN_EDGE = 0xfff0d2c6, SCLERA = 0xffd5dbe6;
    static final int HAIR = 0xff2a2030, HAIR_SHEEN = 0xff4a3b4c, HAIR_SHINE = 0xff8a7a8c, HAIR_DEEP = 0xff1a141d;
    static final int LASH = 0xff1b1c2b;
    static final int COAT = 0xff211f28, COAT_DARK = 0xff17161c, LINING = 0xff4a1626, SILVER = 0xffc8cad3, GOLD = 0xffd9b45a;
    static final int STOCK = 0xff19181f, BOOT = 0xff111015, GLOVE = 0xff17151b;
    static final int LACE = 0xffece5d8, LACE_SHADE = 0xffd8cfc0, VEIL = 0xff2e2236, VEIL_DARK = 0xff21182a;
    static final int GEM = 0xff9a5cf0, SHARD = 0xff0d0b12, VIOLET = 0x8a4be0;
    static final int[] AMBER = {0xff9a5410, 0xffd88a18, 0xfff6b030};
    static final int[] RED = {0xff8a0a16, 0xffd0141f, 0xfff23040};

    /** Set for the frame being drawn (render thread only): whether she is fighting, and where her head looks. */
    private static boolean roused;
    private static float headYaw, headPitch;
    /** How she moves this frame: gliding (walk phase and stride), sat on her arm's palm, pointing at what she strikes. */
    private static float walk, stride, sit, strike;

    /** What she is doing this frame. */
    public record State(float time, float fury, float headYaw, float pitch, float walk, float stride, float sit, float strike) {
    }

    public static void draw(PoseStack pose, MultiBufferSource buffers, State state) {
        float time = state.time();
        roused = state.fury() > .5F;
        headYaw = state.headYaw();
        headPitch = Mth.clamp(state.pitch(), -30, 30);
        walk = state.walk();
        rawStride = state.stride();
        rawSit = state.sit();
        stride = Math.min(1, state.stride() * 1.6F);
        sit = (float) Mth.smoothstep(Mth.clamp(state.sit(), 0, 1));
        strike = state.strike();
        pose.pushPose();
        pose.scale(SCALE, SCALE, SCALE);
        figure(new Pass(buffers.getBuffer(FirmamentRenderTypes.BODY), false), pose, time);
        figure(new Pass(buffers.getBuffer(FirmamentRenderTypes.GLOW), true), pose, time);
        pose.popPose();
    }

    /**
     * How high she floats over her feet's place, in pixels: a little while she glides; sat on her arm's palm, higher,
     * rising and settling as the palm breathes (once every second and a half). Takes the stride and sit as given to
     * {@link #draw}, so the arms drawn apart can follow her.
     */
    static float lift(float time, float rawStride, float rawSit) {
        float glide = Math.min(1, rawStride * 1.6F), sat = (float) Mth.smoothstep(Mth.clamp(rawSit, 0, 1));
        return 1.2F * glide * (1 - sat) + sat * (5 + .6F * Mth.sin(time * Mth.TWO_PI / 30));
    }

    /** The stride and sit of the frame being drawn, as given. */
    private static float rawStride, rawSit;

    static void figure(Pass p, PoseStack pose, float time) {
        pose.pushPose();
        pose.translate(0, lift(time, rawStride, rawSit), 0);
        pose.translate(0, 19, 0);
        // gliding she leans into it; sat, she leans back a touch into the palm
        pose.mulPose(Axis.XP.rotationDegrees(6 * stride * (1 - sit) - 5 * sit));
        pose.translate(0, -19, 0);
        figureBody(p, pose, time);
        pose.popPose();
    }

    static void figureBody(Pass p, PoseStack pose, float time) {
        for (int side = -1; side <= 1; side += 2) leg(p, pose, side, time);
        petticoat(p, pose, time);
        coat(p, pose, time);
        train(p, pose, time);
        torso(p, pose);
        capelet(p, pose, time);
        for (int side = -1; side <= 1; side += 2) arm(p, pose, side, time);
        for (int side = -1; side <= 1; side += 2) rift(p, pose, side, time);
        if (roused) for (int side = -1; side <= 1; side += 2) wing(p, pose, side, time);
        chain(p, pose);
        longHair(p, pose, time);
        for (int side = -1; side <= 1; side += 2) sideLocks(p, pose, side, time);
        halo(p, pose, time);
        pose.pushPose();
        pose.translate(0, 31.35, 0);
        pose.mulPose(Axis.YP.rotationDegrees(headYaw));
        pose.mulPose(Axis.XP.rotationDegrees(headPitch));
        circlet(p, pose);
        head(p, pose, time);
        hair(p, pose, time);
        ornaments(p, pose, time);
        pose.popPose();
    }

    /** Hip and knee for one leg (degrees, forward negative): standing, gliding with the legs trailing, or sat. */
    static float[] legAngles(int s, float time) {
        // gliding: hardly a step at all, the legs drifting back from the knee, each its own way
        float wave = Mth.sin(time * Mth.TWO_PI / 60 + (s < 0 ? 0 : 1.7F));
        float glideHip = 3 + 4 * Mth.cos(walk * .6662F + (s < 0 ? 0 : Mth.PI)) * .5F, glideKnee = s < 0 ? 50 + 3 * wave : 25 - 5 * wave;
        // sat: thighs forward, one leg drawn in more than the other
        float sitHip = s < 0 ? -75 : -72.5F, sitKnee = s < 0 ? 107.5F : 80;
        float hip = Mth.lerp(sit, glideHip * stride, sitHip), knee = Mth.lerp(sit, glideKnee * stride, sitKnee);
        return new float[]{hip, knee};
    }

    static void leg(Pass p, PoseStack pose, int s, float time) {
        float[] angles = legAngles(s, time);
        pose.pushPose();
        pose.translate(s * 1.75, 19, 0);
        pose.mulPose(Axis.XP.rotationDegrees(angles[0]));
        p.grain(pose, 0, -1.5, 0, 3.25, 3, 3.25, SKIN, .02F, ALL_FACES);
        p.solid(pose, 0, -3.1, 0, 3.4, .5, 3.4, LINING);
        p.solid(pose, 0, -3.1, 1.72, .7, .7, .12, GOLD);
        p.cloth(pose, 0, -6.25, 0, 3.2, 6.3, 3.2, STOCK);
        pose.translate(0, -9.4, 0);
        pose.mulPose(Axis.XP.rotationDegrees(angles[1]));
        p.cloth(pose, 0, -1.6, 0, 3.2, 3.3, 3.2, STOCK);
        p.solid(pose, 0, -6.5, .25, 3.5, 6.2, 3.7, BOOT);
        p.solid(pose, 0, -9.05, 1.95, 3.1, 1.1, 1.1, BOOT);
        p.solid(pose, 0, -3.5, .25, 3.7, .45, 3.9, SILVER);
        p.solid(pose, 0, -3.5, 1.9, .8, .8, .12, GOLD);
        pose.popPose();
    }

    /** The coat's skirts from the waist, in layered panels open at the front, lined in wine, hemmed in silver. */
    static void coat(Pass p, PoseStack pose, float time) {
        for (int i = 0; i < 9; i++) {
            float angle = 40 + i * 35;
            double rad = Math.toRadians(angle);
            pose.pushPose();
            pose.translate(Math.sin(rad) * 3.3, 19.6, Math.cos(rad) * 2.2);
            pose.mulPose(Axis.YP.rotationDegrees(angle));
            // (sat, the skirts spread out over the palm that holds her, as a dress does)
            pose.mulPose(Axis.XP.rotationDegrees(-14 - 24 * sit + 1.5F * Mth.sin(time * .05F + i)));
            double length = 9.5 - Math.abs(i - 4) * .35;
            p.cloth(pose, 0, -length / 2, 0, 3, length, .5, COAT);
            p.cloth(pose, 0, -length / 2, -.3, 2.8, length, .12, LINING);
            p.solid(pose, 0, -length + .2, .05, 3, .35, .6, SILVER);
            pose.popPose();
        }
    }

    static void torso(Pass p, PoseStack pose) {
        p.cloth(pose, 0, 21.4, 0, 5.8, 4.8, 3.5, COAT);
        for (int k = 0; k < 3; k++) p.solid(pose, 0, 20.2 + k * 1.3, 1.8, 1.6, .2, .12, SILVER);
        p.cloth(pose, 0, 26.4, 0, 6.8, 5.6, 3.9, COAT);
        // embroidery across the breast
        for (int s = -1; s <= 1; s += 2) {
            for (int k = 0; k < 3; k++) {
                pose.pushPose();
                pose.translate(s * (1.4 + k * .55), 27.2 - k * .9, 1.98);
                pose.mulPose(Axis.ZP.rotationDegrees(s * (40 - k * 12)));
                p.solid(pose, 0, 0, 0, 1.6 - k * .3, .18, .1, GOLD);
                pose.popPose();
            }
        }
        p.solid(pose, 0, 23.7, 1.9, 6.9, .3, .2, GOLD);
        // the brooch: a violet stone in a gold frame, a chain hanging from it to her side
        p.solid(pose, 0, 26.4, 2.05, 1.5, 1.5, .25, GOLD);
        p.solid(pose, 0, 26.4, 2.22, .9, .9, .15, GEM);
        p.light(pose, 0, 26.4, 2.32, 1.3, 1.3, .05, 0x70000000 | VIOLET);
        for (int k = 0; k < 6; k++) p.solid(pose, .55 + k * .5, 25.7 - Math.sin(k * .55) * 1.1, 2.08, .35, .15, .12, GOLD);
        for (int s2 = -1; s2 <= 1; s2 += 2) {
            for (int k = 0; k < 4; k++) p.solid(pose, s2 * 2.4, 20.6 + k * .9, 1.82, .5, .12, .1, GOLD);
        }
        // the high collar up to the chin, with the hand sigil on it
        p.cloth(pose, 0, 30.4, 0, 5.2, 2.4, 4.3, COAT_DARK);
        p.solid(pose, 0, 31.55, 0, 5.3, .25, 4.4, SILVER);
        p.solid(pose, 0, 29.9, 2.18, .9, .45, .08, GOLD);
        for (int f = 0; f < 4; f++) p.solid(pose, -.36 + f * .24, 30.35 + (f == 1 || f == 2 ? .05 : 0), 2.18, .14, .35 + (f == 1 || f == 2 ? .1 : 0), .08, GOLD);
    }

    static void arm(Pass p, PoseStack pose, int s, float time) {
        float point = s > 0 ? strike : 0;
        float upper = Mth.lerp(sit, -4 + 8 * stride, -30), lower = Mth.lerp(sit, -12, -58), fold = -s * 32 * sit, flare = Mth.lerp(sit, 9, 4);
        upper = Mth.lerp(point, upper, -84);
        lower = Mth.lerp(point, lower, 4);
        flare = Mth.lerp(point, flare, 3);
        fold *= 1 - point;
        pose.pushPose();
        pose.translate(s * 4.35, 28.6, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(s * flare));
        pose.mulPose(Axis.XP.rotationDegrees(upper));
        p.cloth(pose, 0, 1, 0, 3.2, 2.2, 3.4, COAT);
        p.cloth(pose, 0, -2.6, 0, 2.5, 5.4, 2.5, COAT);
        pose.translate(0, -5.2, 0);
        pose.mulPose(Axis.XP.rotationDegrees(lower));
        pose.mulPose(Axis.ZP.rotationDegrees(fold));
        p.cloth(pose, 0, -2.3, 0, 2.4, 4.6, 2.4, COAT);
        // a bell sleeve opening at the wrist, wine inside, silver at the hem
        p.cloth(pose, 0, -4.4, 0, 3.8, 2.2, 3.8, COAT);
        p.cloth(pose, 0, -4.9, 0, 3.4, 1.3, 3.4, LINING);
        p.solid(pose, 0, -5.55, 0, 3.9, .3, 3.9, GOLD);
        for (int k = 0; k < 8; k++) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(k * 45));
            p.cloth(pose, 0, -5.95 - (k % 2) * .15, 1.55, 1.25, .8, .2, k % 2 == 0 ? LACE : LACE_SHADE);
            pose.popPose();
        }
        p.grain(pose, 0, -6.6, .1, 2, 2, 2.2, GLOVE, .04F, ALL_FACES);
        if (s < 0 && roused) {
            pose.translate(0, -6.8, .2);
            pose.mulPose(Axis.ZP.rotationDegrees(-fold));
            pose.mulPose(Axis.XP.rotationDegrees(-upper - lower));
            pose.mulPose(Axis.ZP.rotationDegrees(-s * flare));
            sceptre(p, pose, time);
        }
        pose.popPose();
    }

    /** Where a tear hangs behind her, in blocks from her feet, before her turn (side -1 or 1). */
    static net.minecraft.world.phys.Vec3 rift(int side) {
        return new net.minecraft.world.phys.Vec3(side * 4.2 * SCALE, 28 * SCALE, -7 * SCALE);
    }


    /** The tears in the air behind her shoulders, that her arms of shadow come out of. */
    static void rift(Pass p, PoseStack pose, int s, float time) {
        pose.pushPose();
        pose.translate(s * 4.2, 28, -7);
        pose.mulPose(Axis.ZP.rotationDegrees(s * -14));
        for (int k = 0; k < 13; k++) {
            double y = -6 + k, half = 1.3 * Mth.sin(Mth.PI * (k + .5F) / 13) + .15;
            double shift = (hash(k * 7 + s * 31) - .5) * .7;
            p.solid(pose, shift, y, 0, 2 * half, 1.02, .25, 0xff040306);
            for (int lip = -1; lip <= 1; lip += 2) p.light(pose, shift + lip * (half + .1), y, 0, .28, 1.02, .3, 0xd0d6ccff);
        }
        pose.popPose();
    }

    /**
     * The head: a 6.65 px cube. The eyes sit low and wide (their bottoms a unit above the chin, their outer corners at
     * the edge of the head), each a block with the eye drawn on it; over each, the lash in two steps, a unit thick,
     * standing half a unit out of the face and running past the side of the head.
     */
    static void head(Pass p, PoseStack pose, float time) {
        double h = 7 * U, half = h / 2;
        p.grain(pose, 0, half, 0, h, h, h, SKIN, .015F, NO_FRONT);
        // the face: plain skin, a touch darker at its edges
        for (int row = 0; row < 14; row++) {
            for (int col = 0; col < 14; col++) {
                double x = -half + (col + .5) * h / 14, y = h - (row + .5) * h / 14;
                int colour = col == 0 || col == 13 ? SKIN_EDGE : SKIN;
                p.grain(pose, x, y, half + .02, h / 14, h / 14, .06, colour, .01F, ALL_FACES);
            }
        }
        float blink = time % 97 > 91 ? Mth.sin((time % 97 - 91) / 6 * Mth.PI) : 0;
        for (int s = -1; s <= 1; s += 2) {
            double cx = s * 2.28, cy = U + U;   // eye block: 2 units, its bottom one unit above the chin
            eye(p, pose, cx, cy, s, s < 0 ? AMBER : RED, blink, time);
            // the lash: a long step over the eye and a short one dropping past the outer corner
            p.solid(pose, s * 2.16, 33.98 - 31.35 + .1, half + .2, 1.9, U, U, LASH);
            p.solid(pose, s * 3.63, 33.5 - 31.35 + .1, half + .2, 1.05, U, U, LASH);
        }
        // a small mouth, one shade
        p.grain(pose, 0, .62, half + .05, .9, .22, .06, 0xffd9b0ac, .01F, ALL_FACES);
    }

    /** One eye: 4 by 4 cells on a block set a little out of the face (sclera at the outer edge, iris, pupil, catchlight). */
    static void eye(Pass p, PoseStack pose, double cx, double cy, int s, int[] iris, float blink, float time) {
        double w = 2 * U, cell = w / 4, z = 7 * U / 2 + .08;
        int lid = Math.round(blink * 4);
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                int outer = s < 0 ? c : 3 - c;   // 0 at the outer corner
                double x = cx - w / 2 + (c + .5) * cell, y = cy + w / 2 - (r + .5) * cell;
                int colour;
                if (r < lid) colour = SKIN_EDGE;
                else if (outer == 0) colour = SCLERA;
                else if (r == 0) colour = outer == 3 ? 0xffffffff : iris[0];
                else if ((r == 1 || r == 2) && outer == 2) colour = shade(iris[0], .4);
                else if (r == 1) colour = iris[1];
                else colour = iris[2];
                if (p.glow) {
                    if (outer != 0 && r >= lid) box(p.out, pose, x, y, z + .03, cell, cell, .02, 0x30000000 | colour & 0xffffff);
                } else {
                    box(p.out, pose, x, y, z, cell, cell, .1, colour);
                }
            }
        }
    }

    /** A slab of hair: one unit thick, as every lock is built. */
    static void slab(Pass p, PoseStack pose, double width, double length, int tone) {
        p.hair(pose, 0, -length / 2, 0, width, length, U, tone);
        p.hair(pose, 0, -.45, .01, width, .5, U, HAIR_SHINE);
    }

    static void hair(Pass p, PoseStack pose, float time) {
        double h = 7 * U, half = h / 2;
        // the cap: over the top, down the back and the sides
        p.hair(pose, 0, h + .5, -.2, h + 1, 1.2, h + 1.2, HAIR);
        p.hair(pose, 0, h * .55, -half - .5, h + 1, h * 1.1, U, HAIR);
        for (int s = -1; s <= 1; s += 2) p.hair(pose, s * (half + .45), h * .62, -.4, U, h * .9, h, HAIR);
        // bangs: slabs over the forehead converging toward the middle, the centre one dipping between the eyes
        float[][] bangs = {{-2.6F, 10, 3.9F, 2.2F}, {-1.1F, 4, 3.5F, 2}, {.4F, -3, 4.4F, 1.4F}, {1.6F, -8, 3.5F, 2}, {2.9F, -14, 4, 2.1F},
                {-3.4F, 2, 3, 1.4F}, {3.5F, -2, 3.1F, 1.4F}};
        for (int i = 0; i < bangs.length; i++) {
            float[] b = bangs[i];
            pose.pushPose();
            pose.translate(b[0], h + .4, half + .55 + (i % 2) * .25);
            pose.mulPose(Axis.ZP.rotationDegrees(b[1]));
            pose.mulPose(Axis.XP.rotationDegrees(-6));
            slab(p, pose, b[3], b[2], i % 3 == 0 ? HAIR_SHEEN : HAIR);
            pose.popPose();
        }
        // locks in front of the sides of the face, past the jaw
        for (int s = -1; s <= 1; s += 2) {
            for (int j = 0; j < 2; j++) {
                pose.pushPose();
                pose.translate(s * (half + .2 - j * .3), h - .4, half - .6 - j * 1.6);
                pose.mulPose(Axis.ZP.rotationDegrees(s * (4 + j * 6)));
                slab(p, pose, 2 * U, 6 * U + j * 1.2, j == 0 ? HAIR_SHEEN : HAIR);
                pose.popPose();
            }
        }
        // Volume, in three rings of slabs standing off the head and falling outward, so the hair's outline is half
        // again as wide as the head: high on the crown, at the temples, and a wide flare at the level of the ears.
        double[][] rings = {{h + .2, 24, 12, 2.9}, {h - 1.6, 30, 14, 4.4}, {h - 3.6, 22, 14, 5.6}};
        for (int ring = 0; ring < rings.length; ring++) {
            double[] r = rings[ring];
            int count = (int) r[2];
            for (int k = 0; k < count; k++) {
                // (round the sides and back only: the front of the face is the bangs' and the face locks')
                double around = Math.toRadians(78 + k * 204.0 / (count - 1) + ring * 6);
                pose.pushPose();
                pose.translate(Math.sin(around) * (half + .1), r[0], Math.cos(around) * (half + .1) - .2);
                pose.mulPose(Axis.YP.rotationDegrees((float) Math.toDegrees(around)));
                pose.mulPose(Axis.XP.rotationDegrees((float) -r[1] - (k * 37 % 22) + 1.5F * Mth.sin(time * .05F + k + ring)));
                pose.mulPose(Axis.ZP.rotationDegrees((k * 53 % 30) - 15));
                double width = (k + ring) % 3 == 0 ? 2.8 : (k + ring) % 3 == 1 ? 1.9 : 1;
                slab(p, pose, width, r[3] + (k * 29 % 3) * .7, (k + ring) % 3 == 0 ? HAIR_SHEEN : (k + ring) % 3 == 1 ? HAIR : HAIR_DEEP);
                pose.popPose();
            }
        }
        // a few strays standing up off the crown
        for (int k = 0; k < 4; k++) {
            pose.pushPose();
            pose.translate(-1.8 + k * 1.2, h + .9, -.6 + (k % 2) * .8);
            pose.mulPose(Axis.ZP.rotationDegrees(180 + (k - 1.5F) * 22));
            pose.mulPose(Axis.XP.rotationDegrees(-20 + k * 9));
            slab(p, pose, k % 2 == 0 ? 1.9 : 1, 2.4 + (k % 2) * .9, k % 2 == 0 ? HAIR : HAIR_SHEEN);
            pose.popPose();
        }
    }

    /** Long hair down her back to the waist: slabs side by side, uneven at the ends. */
    static void longHair(Pass p, PoseStack pose, float time) {
        double[] extra = {0, 1.4, -.8, 2.2, .6, 2.6, .4, 1.6, -.6, 1.2, 0};
        for (int k = 0; k < extra.length; k++) {
            double a = Math.toRadians(-70 + k * 14);
            pose.pushPose();
            pose.translate(Math.sin(a) * 4.2, 37, -Math.cos(a) * 3.6 - .4);
            pose.mulPose(Axis.YP.rotationDegrees((float) Math.toDegrees(-a)));
            pose.mulPose(Axis.XP.rotationDegrees(6 + 1.2F * Mth.sin(time * .05F - k * .4F)));
            double length = 15 + extra[k];
            p.hair(pose, 0, -length / 2, 0, 1.15, length, U, k % 3 == 0 ? HAIR_SHEEN : k % 3 == 1 ? HAIR : HAIR_DEEP);
            p.hair(pose, 0, -1.2, .01, 1.15, .5, U, HAIR_SHINE);
            pose.popPose();
        }
    }

    /** Under the coat: three tiers of ivory frills, seen through its open front and below its hem. */
    static void petticoat(Pass p, PoseStack pose, float time) {
        for (int tier = 0; tier < 3; tier++) {
            double y = 18.4 - tier * 2.1, r = 2.7 + tier * .45;
            for (int k = 0; k < 14; k++) {
                double a = Math.toRadians(k * 360.0 / 14);
                pose.pushPose();
                pose.translate(Math.sin(a) * r, y, Math.cos(a) * r * .8);
                pose.mulPose(Axis.YP.rotationDegrees((float) Math.toDegrees(a)));
                pose.mulPose(Axis.XP.rotationDegrees(-22 - tier * 4 - 20 * sit + Mth.sin(time * .06F + k)));
                double length = 2.6 + (k % 2) * .5;
                p.cloth(pose, 0, -length / 2, 0, 1.9, length, .25, (k + tier) % 2 == 0 ? LACE : LACE_SHADE);
                pose.popPose();
            }
        }
    }

    /** A wine sash knotted in a bow at the small of her back, its two tails trailing almost to the ground. */
    static void sash(Pass p, PoseStack pose, float time) {
        p.cloth(pose, 0, 20.6, -1.95, 6.2, 1.1, .3, LINING);
        pose.pushPose();
        pose.translate(0, 20.6, -2.3);
        p.cloth(pose, 0, 0, 0, 1.1, 1.3, .7, LINING);
        for (int s = -1; s <= 1; s += 2) {
            pose.pushPose();
            pose.mulPose(Axis.ZP.rotationDegrees(s * 18));
            p.cloth(pose, s * 1.5, .1, -.05, 2.2, 1.5, .55, LINING);
            p.solid(pose, s * 2.55, .1, -.05, .2, 1.5, .6, GOLD);
            pose.popPose();
            pose.pushPose();
            pose.translate(s * .4, -.5, 0);
            pose.mulPose(Axis.ZP.rotationDegrees(s * 8));
            for (int k = 0; k < 4; k++) {
                pose.mulPose(Axis.XP.rotationDegrees(4 + 3 * Mth.sin(time * .06F - k + s)));
                p.cloth(pose, 0, -1.9, 0, 1.4, 3.9, .25, LINING);
                pose.translate(0, -3.8, 0);
            }
            p.solid(pose, 0, .1, 0, 1.4, .3, .3, GOLD);
            pose.popPose();
        }
        pose.popPose();
    }

    /** A short capelet over her shoulders, open at the throat, hemmed in gold. */
    static void capelet(Pass p, PoseStack pose, float time) {
        for (int k = 0; k < 12; k++) {
            double deg = 28 + k * (304.0 / 11), a = Math.toRadians(deg);
            pose.pushPose();
            pose.translate(Math.sin(a) * 3.6, 30.6, Math.cos(a) * 2.4);
            pose.mulPose(Axis.YP.rotationDegrees((float) deg));
            pose.mulPose(Axis.XP.rotationDegrees(-38 + .8F * Mth.sin(time * .05F + k)));
            p.cloth(pose, 0, -2.1, 0, 2.3, 4.2, .35, k % 2 == 0 ? COAT : COAT_DARK);
            p.solid(pose, 0, -4.1, .05, 2.3, .3, .45, GOLD);
            pose.popPose();
        }
    }

    /**
     * Wings of shadow: two masses rising up and out from behind her shoulders, each of two rows of shards set apart
     * from one another (long ones on top, shorter below), their edges and tips alight.
     */
    static void wing(Pass p, PoseStack pose, int s, float time) {
        float beat = 3 * Mth.sin(time * .045F + s);
        for (int row = 0; row < 2; row++) {
            int count = row == 0 ? 5 : 4;
            for (int k = 0; k < count; k++) {
                pose.pushPose();
                pose.translate(s * (3.8 + row * .4), 27.6 - row * 1.6, -5.4 - row * .5);
                pose.mulPose(Axis.YP.rotationDegrees(s * -22));
                pose.mulPose(Axis.ZP.rotationDegrees(s * -(row == 0 ? 28 + k * 13 : 62 + k * 12) - s * beat));
                pose.translate(0, 1.4 + k * .3, 0);
                double length = (row == 0 ? 9.5 : 6) - k * (row == 0 ? .9 : .7);
                p.solid(pose, 0, length / 2, 0, 1.15, length, .4, SHARD);
                p.light(pose, 0, length / 2, 0, 1.3, length + .1, .2, 0x48000000 | VIOLET);
                p.light(pose, 0, length + .15, 0, .6, .6, .35, 0xb0000000 | VIOLET);
                pose.popPose();
            }
        }
    }

    /** Long locks behind each shoulder, flaring out and down to the waist. */
    static void sideLocks(Pass p, PoseStack pose, int s, float time) {
        for (int j = 0; j < 2; j++) {
            pose.pushPose();
            pose.translate(s * (3.9 + j * .8), 35.5 - j * .8, -1.5 - j * 1.2);
            pose.mulPose(Axis.ZP.rotationDegrees(s * (9 + j * 7)));
            pose.mulPose(Axis.XP.rotationDegrees(6 + Mth.sin(time * .05F + s + j)));
            double length = 12 + j * 1.5;
            p.hair(pose, 0, -length / 2, 0, 2 * U, length, U, j == 0 ? HAIR_SHEEN : HAIR);
            p.hair(pose, 0, -1.3, .01, 2 * U, .5, U, HAIR_SHINE);
            pose.popPose();
        }
    }

    /**
     * A halo of curved blades: five crescent cuts of dark edged in violet light, lying flat in a ring over her head
     * and turning slowly, a few small sparks between them.
     */
    static void halo(Pass p, PoseStack pose, float time) {
        pose.pushPose();
        pose.translate(0, 45, -.8);
        pose.mulPose(Axis.XP.rotationDegrees(-12));
        pose.mulPose(Axis.YP.rotationDegrees(time * .9F));
        for (int k = 0; k < 5; k++) {
            double start = k * Math.PI * 2 / 5;
            for (int j = 0; j < 7; j++) {
                double a = start + j * .14, r = 4.6 + j * .12, thick = .55 * Mth.sin((float) ((j + .5) / 7 * Math.PI));
                pose.pushPose();
                pose.translate(Math.cos(a) * r, 0, Math.sin(a) * r);
                pose.mulPose(Axis.YP.rotationDegrees((float) -Math.toDegrees(a)));
                p.solid(pose, 0, 0, 0, .25 + thick, .22, .75, SHARD);
                p.light(pose, 0, 0, 0, .35 + thick, .12, .85, 0xc0000000 | VIOLET);
                pose.popPose();
            }
            double a = start + Math.PI / 5 + .3;
            p.light(pose, Math.cos(a) * 3.6, 0, Math.sin(a) * 3.6, .3, .3, .3, 0xd0000000 | VIOLET);
        }
        pose.popPose();
    }

    /** A thin gold circlet just under the bangs' crown, a violet diamond set over her brow. */
    static void circlet(Pass p, PoseStack pose) {
        double h = 7 * U, half = h / 2;
        p.solid(pose, 0, h + .55, .1, h + 1.5, .25, h + .7, GOLD);
        pose.pushPose();
        pose.translate(0, h + 1.05, half + .5);
        pose.mulPose(Axis.ZP.rotationDegrees(45));
        p.solid(pose, 0, 0, 0, 1.1, 1.1, .25, GOLD);
        p.solid(pose, 0, 0, .12, .7, .7, .15, GEM);
        p.light(pose, 0, 0, .2, 1, 1, .05, 0x90000000 | VIOLET);
        pose.popPose();
    }

    /** A gold chain hung from the collar in two loops across her breast. */
    static void chain(Pass p, PoseStack pose) {
        for (int loop = 0; loop < 2; loop++) {
            double sag = 1.6 + loop * 1.4, span = 2.6 + loop * .4;
            for (int k = 0; k <= 10; k++) {
                double t = k / 10.0, x = (t * 2 - 1) * span, y = 29.6 - loop * .3 - sag * Math.sin(t * Math.PI);
                p.solid(pose, x, y, 2.12 + loop * .05, .32, .22, .14, GOLD);
            }
        }
        p.solid(pose, 0, 26.4, 2.25, .5, .7, .12, GOLD);
    }

    /**
     * The coat's train: a long fall of cloth from the small of her back that curves out and sweeps down to the
     * ground behind her, lined in wine: the large shape of her outline behind her.
     */
    static void train(Pass p, PoseStack pose, float time) {
        pose.pushPose();
        pose.translate(0, 20.4, -2.1);
        double width = 5.6;
        for (int seg = 0; seg < 5; seg++) {
            // (sat, the train is drawn out behind her over the arm that holds her, instead of hanging to the ground)
            pose.mulPose(Axis.XP.rotationDegrees((seg == 0 ? 28 + 26 * sit : -9 - 6 * sit) + 2 * Mth.sin(time * .05F - seg)));
            double length = seg == 0 ? 3.4 : 3.6;
            p.cloth(pose, 0, -length / 2, 0, width, length + .1, .5, seg % 2 == 0 ? COAT : COAT_DARK);
            p.cloth(pose, 0, -length / 2, .3, width - .3, length, .12, LINING);
            for (int e = -1; e <= 1; e += 2) p.solid(pose, e * width / 2, -length / 2, 0, .25, length, .6, GOLD);
            pose.translate(0, -length, 0);
            width += .9;
        }
        p.solid(pose, 0, .1, 0, width - .9, .3, .6, GOLD);
        pose.popPose();
        // and the sash that ties it, knotted at the back
        p.cloth(pose, 0, 20.6, -1.95, 6.2, 1.1, .3, LINING);
        for (int s = -1; s <= 1; s += 2) {
            pose.pushPose();
            pose.translate(0, 20.7, -2.5);
            pose.mulPose(Axis.ZP.rotationDegrees(s * 18));
            p.cloth(pose, s * 1.5, .1, 0, 2.2, 1.5, .5, LINING);
            pose.popPose();
        }
    }

    /** A veil over the back of the head and down the back, gold at its edge, a violet stone set over the brow. */
    static void veil(Pass p, PoseStack pose, float time) {
        double h = 7 * U, half = h / 2;
        p.cloth(pose, 0, h + 1.1, -.9, h + 1.8, .9, h + .6, VEIL);
        p.solid(pose, 0, h + .7, .2, h + 1.9, .2, h + .8, GOLD);
        // down the back: three panels that part a little as they fall, ending between the shoulder blades
        for (int panel = -1; panel <= 1; panel++) {
            pose.pushPose();
            pose.translate(panel * 2.3, h + .8, -half - 1.3);
            pose.mulPose(Axis.YP.rotationDegrees(panel * -14));
            pose.mulPose(Axis.ZP.rotationDegrees(panel * -6));
            for (int seg = 0; seg < 2; seg++) {
                pose.mulPose(Axis.XP.rotationDegrees(seg == 0 ? 14 : 5 + 2 * Mth.sin(time * .05F + seg + panel)));
                double length = seg == 0 ? 4.6 : 3.8, width = 2.4 + seg * .5;
                p.cloth(pose, 0, -length / 2, 0, width, length, .3, (panel + seg) % 2 == 0 ? VEIL : VEIL_DARK);
                pose.translate(0, -length, 0);
            }
            p.solid(pose, 0, .1, 0, 2.9, .25, .4, GOLD);
            pose.popPose();
        }
        // the stone over her brow, a diamond in gold
        pose.pushPose();
        pose.translate(0, h + 1.15, half + .45);
        pose.mulPose(Axis.ZP.rotationDegrees(45));
        p.solid(pose, 0, 0, 0, 1.1, 1.1, .25, GOLD);
        p.solid(pose, 0, 0, .12, .7, .7, .15, GEM);
        p.light(pose, 0, 0, .2, 1, 1, .05, 0x90000000 | VIOLET);
        pose.popPose();
    }

    /** Two gold ornaments rising out of the hair like slender curved fingers: hers are hands, after all. */
    static void ornaments(Pass p, PoseStack pose, float time) {
        double h = 7 * U;
        for (int s = -1; s <= 1; s += 2) {
            pose.pushPose();
            pose.translate(s * 2.4, h + 1, -.6);
            pose.mulPose(Axis.ZP.rotationDegrees(s * -24));
            for (int k = 0; k < 3; k++) {
                p.solid(pose, 0, .6, 0, .45 - k * .08, 1.25, .45 - k * .08, GOLD);
                pose.translate(0, 1.2, 0);
                pose.mulPose(Axis.ZP.rotationDegrees(s * 22));
            }
            p.light(pose, 0, .1, 0, .35, .35, .35, 0xa0000000 | VIOLET);
            pose.popPose();
        }
    }

    /**
     * Her sceptre: a dark shaft taller than she is, crowned with a gold hand whose fingers cradle a violet orb, a
     * glowing ribbon tied under it; and around her hand, a flat seal of violet light with a hand drawn in it.
     */
    static void sceptre(Pass p, PoseStack pose, float time) {
        p.solid(pose, 0, 6, 0, .6, 32, .6, COAT_DARK);
        for (int k = 0; k < 5; k++) p.solid(pose, 0, -8 + k * 6.5, 0, .85, .45, .85, GOLD);
        p.solid(pose, 0, -10.4, 0, .9, 1, .9, GOLD);
        pose.pushPose();
        pose.translate(0, 22.3, 0);
        p.solid(pose, 0, 0, 0, 1.6, .9, 1.6, GOLD);
        p.solid(pose, 0, 1.9, 0, 1.6, 1.6, 1.6, GEM);
        p.light(pose, 0, 1.9, 0, 2.6, 2.6, 2.6, (int) (60 + 30 * Mth.sin(time * .1F)) << 24 | VIOLET);
        for (int f = 0; f < 4; f++) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(f * 90 + 45));
            pose.translate(0, .4, 1);
            pose.mulPose(Axis.XP.rotationDegrees(-20));
            p.solid(pose, 0, 1, 0, .35, 2, .35, GOLD);
            pose.translate(0, 2, 0);
            pose.mulPose(Axis.XP.rotationDegrees(-55));
            p.solid(pose, 0, .5, 0, .3, 1, .3, GOLD);
            pose.popPose();
        }
        pose.popPose();
        // the ribbon, a bow of light under the hand
        for (int s = -1; s <= 1; s += 2) {
            pose.pushPose();
            pose.translate(0, 19.6, .2);
            pose.mulPose(Axis.ZP.rotationDegrees(s * (60 + 6 * Mth.sin(time * .08F))));
            p.light(pose, 0, .8, 0, .7, 1.6, .2, 0xc0000000 | VIOLET);
            pose.popPose();
            pose.pushPose();
            pose.translate(s * .3, 19.4, .2);
            pose.mulPose(Axis.ZP.rotationDegrees(s * (10 + 5 * Mth.sin(time * .07F + s))));
            p.light(pose, 0, -1.3, 0, .45, 2.6, .15, 0x90000000 | VIOLET);
            pose.popPose();
        }
        // the seal: a flat ring of light round her hand, a hand drawn inside it, turning
        pose.pushPose();
        pose.translate(0, 3, 0);
        pose.mulPose(Axis.YP.rotationDegrees(time * .8F));
        for (int k = 0; k < 24; k++) {
            double a = k * Math.PI * 2 / 24;
            p.light(pose, Math.cos(a) * 3.2, 0, Math.sin(a) * 3.2, .9, .06, .9, 0x80000000 | VIOLET);
            if (k % 3 == 0) p.light(pose, Math.cos(a) * 2.6, 0, Math.sin(a) * 2.6, .35, .06, .35, 0x80000000 | VIOLET);
        }
        p.light(pose, 0, 0, -.3, 1.4, .06, 1.1, 0x70000000 | VIOLET);
        for (int f = 0; f < 4; f++) p.light(pose, -.6 + f * .4, 0, .75 + (f == 1 || f == 2 ? .2 : 0), .2, .06, 1.1, 0x70000000 | VIOLET);
        pose.popPose();
    }
}
