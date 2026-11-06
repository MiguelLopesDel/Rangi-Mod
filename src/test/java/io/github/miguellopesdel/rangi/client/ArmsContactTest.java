package io.github.miguellopesdel.rangi.client;

import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * How the shadow's embrace lies on a player, measured against the player model the game itself
 * draws, in poses the game puts it in (standing, an arm held out, an arm swung back, the head
 * turned, crouching), wide-armed and slim: nothing of it may pass into the skin (neither the
 * sampled points nor the stretches between them), the palms must lie on the skin, and the
 * fingers must touch it, all through the hands' slow wandering.
 */
class ArmsContactTest {
    private static final float PX = 1.0F / 16.0F;
    /** How far into the skin anything may go, and how far off it a palm or a finger may be, and still touch. */
    private static final float THROUGH = 0.03F * PX, PALM_TOUCH = 0.08F * PX, FINGER_TOUCH = 0.1F * PX;

    @Test
    void theSkinIsTheModelsOwnBoxes() {
        SkinShape skin = SkinShape.inModel(pose(false, "standing"));
        // the top of the hat: eight pixels up from the neck, and half a pixel of outer layer
        assertEquals(-8.5F * PX, skin.nearest(new Vec3(0, -2, 0), 0).point().y, 1.0E-4, "top of the head");
        // the face and the hat four and a half pixels to the front (the front is -z)
        assertEquals(-4.5F * PX, skin.nearest(new Vec3(0, -0.25, -1), 0).point().z, 1.0E-4, "the face");
        // the chest two pixels and the jacket's quarter
        assertEquals(-2.25F * PX, skin.nearest(new Vec3(0, 0.3, -0.3), 0).point().z, 1.0E-4, "the chest");
        // the right arm's outer side eight pixels out (the right is -x) and its sleeve's quarter
        assertEquals(-8.25F * PX, skin.nearest(new Vec3(-1, 0.4, 0), 0).point().x, 1.0E-4, "the right arm");
        // slim arms are a pixel narrower
        assertEquals(-7.25F * PX, SkinShape.inModel(pose(true, "standing")).nearest(new Vec3(-1, 0.4, 0), 0).point().x, 1.0E-4, "slim");
    }

    @Test
    void theEmbraceLiesOnTheSkinAndNothingPassesThroughIt() {
        String[] poses = {"standing", "holding out", "swung back", "head turned", "crouching"};
        for (boolean slim : new boolean[]{false, true}) {
            for (String name : poses) {
                PlayerModel<?> model = pose(slim, name);
                SkinShape skin = SkinShape.inModel(model);
                int fingerPoints = 0, touching = 0;
                double worstThrough = 0, worstPalm = 0;
                String where = "";
                for (int step = 0; step < 240; step++) {
                    double clock = step * 3.1; // a dozen minutes of wandering
                    ShadowEmbrace.Mesh mesh = ShadowEmbrace.build(model, clock, 1.0, null);
                    for (ShadowEmbrace.Tube t : mesh.tubes) {
                        Vector3f[] pts = t.points();
                        // an arm's very root comes out of the back: it is meant to be in it
                        int from = t.fine() ? 0 : (int) Math.ceil(pts.length * 0.12);
                        for (int i = from; i < pts.length; i++) {
                            // the point, and the stretch toward the next one
                            for (int sub = 0; sub < (i + 1 < pts.length ? 4 : 1); sub++) {
                                float f = sub / 4.0F;
                                Vector3f p = sub == 0 ? pts[i] : new Vector3f(pts[i]).lerp(pts[i + 1], f);
                                float r = sub == 0 ? t.radius()[i] : t.radius()[i] + (t.radius()[i + 1] - t.radius()[i]) * f;
                                double gap = skin.nearest(new Vec3(p.x, p.y, p.z), 0).distance() - r;
                                if (gap < worstThrough) {
                                    worstThrough = gap;
                                    where = String.format(Locale.ROOT, " (%s point %d of %d at %.2f %.2f %.2f px, clock %.1f)",
                                            t.fine() ? "finger" : "arm", i, pts.length, p.x * 16, p.y * 16, p.z * 16, clock);
                                }
                                if (sub == 0 && t.fine()) {
                                    fingerPoints++;
                                    if (gap <= FINGER_TOUCH) touching++;
                                }
                            }
                        }
                    }
                    for (ShadowEmbrace.Palm palm : mesh.palms) {
                        Vector3f c = palm.centre();
                        double gap = skin.nearest(new Vec3(c.x, c.y, c.z), 0).distance() - palm.thick().length();
                        worstPalm = Math.max(worstPalm, Math.abs(gap));
                    }
                }
                String at = (slim ? "slim, " : "wide, ") + name + ": ";
                assertTrue(worstThrough >= -THROUGH, at + String.format(Locale.ROOT, "%.2f px into the skin", -worstThrough * 16) + where);
                assertTrue(worstPalm <= PALM_TOUCH, at + String.format(Locale.ROOT, "a palm %.2f px off the skin", worstPalm * 16));
                double share = touching / (double) fingerPoints;
                assertTrue(share >= 0.8, at + String.format(Locale.ROOT, "only %.0f%% of the fingers touch the skin", share * 100));
            }
        }
    }

    /** A model put in one of the poses the game puts players in (as its own animation sets the parts). */
    private static PlayerModel<?> pose(boolean slim, String name) {
        PlayerModel<?> model = SkinShape.restingModel(slim);
        for (var part : new net.minecraft.client.model.geom.ModelPart[]{model.head, model.hat, model.body, model.jacket, model.rightArm,
                model.rightSleeve, model.leftArm, model.leftSleeve, model.rightLeg, model.rightPants, model.leftLeg, model.leftPants}) {
            part.resetPose();
        }
        switch (name) {
            case "holding out" -> model.rightArm.xRot = -0.9F;
            case "swung back" -> {
                model.leftArm.xRot = 0.8F;
                model.rightArm.xRot = -0.8F;
            }
            case "head turned" -> {
                model.head.yRot = 0.7F;
                model.head.xRot = -0.5F;
            }
            case "crouching" -> {
                // as the humanoid model crouches
                model.body.xRot = 0.5F;
                model.rightArm.xRot += 0.4F;
                model.leftArm.xRot += 0.4F;
                model.rightLeg.z = 4.0F;
                model.leftLeg.z = 4.0F;
                model.rightLeg.y = 12.2F;
                model.leftLeg.y = 12.2F;
                model.head.y = 4.2F;
                model.body.y = 3.2F;
                model.leftArm.y = 5.2F;
                model.rightArm.y = 5.2F;
            }
            default -> { }
        }
        // the outer layer follows its part, as the player model makes it
        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);
        return model;
    }
}
