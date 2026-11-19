package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.worldheart.WorldHeartCreature;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import static io.github.miguellopesdel.rangi.client.VoxelFigure.*;

public final class WorldHeartCreatureRenderer extends EntityRenderer<WorldHeartCreature> {
    private static final int PEARL = 0xffeee9ff;
    private static final int SILK = 0xffc7b5dd;
    private static final int GOLD = 0xffdcb987;
    private static final int INK = 0xff574969;
    private static final int LUMEN = 0xfffff4da;

    /** One skin pixel of the eclipse form, which stands on a player-sized skeleton 32 pixels tall. */
    private static final float PX = 2.14F / 32;
    private static final int UMBRA_SKIN = 0xfff0dad3;
    private static final int UMBRA_ARMOR = 0xff161a2a;
    private static final int UMBRA_PLATE = 0xff232a45;
    private static final int UMBRA_EDGE = 0xff3d4769;
    private static final int UMBRA_GOLD = 0xffc9a259;
    private static final int UMBRA_CLOTH = 0xff22182f;
    private static final int UMBRA_CLOTH_LIGHT = 0xff342749;
    private static final int UMBRA_VEIL = 0xff2a1f3d;
    private static final int UMBRA_HAIR = 0xffb4afc4;
    private static final int UMBRA_HAIR_LIGHT = 0xffd9d5e4;
    private static final int UMBRA_HAIR_TIP = 0xff5d4b84;
    private static final int BLADE_EDGE = 0xffe4def0;
    private static final int MOON = 0xff0e0d16;
    private static final int VIOLET_HAZE = 0x7a3fd0;

    public WorldHeartCreatureRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ResourceLocation getTextureLocation(WorldHeartCreature creature) {
        return ResourceLocation.fromNamespaceAndPath("minecraft", "textures/misc/white.png");
    }

    @Override
    public boolean shouldRender(WorldHeartCreature creature, Frustum frustum, double x, double y, double z) {
        if (creature.isManta()) return creature.distanceToSqr(x, y, z) < 128 * 128
                && frustum.isVisible(creature.getBoundingBox().inflate(4));
        // The floating moons and the halo reach well past the hitbox.
        return creature.shouldRender(x, y, z) && frustum.isVisible(creature.getBoundingBox().inflate(2));
    }

    @Override
    public void render(WorldHeartCreature creature, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        float time = creature.tickCount + partial;
        pose.pushPose();
        if (creature.isManta()) {
            pose.mulPose(Axis.YP.rotationDegrees(-yaw));
            manta(pose, buffers, time);
        } else {
            float head = Mth.rotLerp(partial, creature.yHeadRotO, creature.yHeadRot);
            float body = Mth.rotLerp(partial, creature.yBodyRotO, creature.yBodyRot);
            float look = Mth.clamp(Mth.wrapDegrees(body - head), -45, 45);
            Matrix4f root = new Matrix4f(pose.last().pose()).invert();
            pose.mulPose(Axis.YP.rotationDegrees(-body));
            boolean pearl = creature.hasCustomName() && creature.getCustomName().getString().endsWith("[Pérola]");
            if (pearl) {
                aurelia(pose, buffers, time, look, creature.getXRot());
            } else {
                VoxelFigure.light(root, light);
                umbra(pose, buffers, new Motion(time, look, creature.getXRot(), creature.walkAnimation.position(partial),
                        creature.walkAnimation.speed(partial), creature.veil(partial), creature.strikeProgress(partial)));
            }
        }
        pose.popPose();
        super.render(creature, yaw, partial, pose, buffers, light);
    }

    private static void aurelia(PoseStack pose, MultiBufferSource buffers, float time, float headYaw, float pitch) {
        VertexConsumer solid = buffers.getBuffer(FirmamentRenderTypes.BODY);
        float breath = Mth.sin(time * 0.075F);
        pose.translate(0, 0.018F * breath, 0);
        for (int side : new int[]{-1, 1}) {
            box(solid, pose, side * .107, .21, -.006, .158, .25, .16, INK);
            box(solid, pose, side * .107, .075, .050, .187, .13, .274, PEARL);
        }
        box(solid, pose, 0, 1.00, 0, .35, .22, .26, INK);
        box(solid, pose, 0, 1.30, 0, .49, .43, .29, PEARL);
        box(solid, pose, 0, 1.11, .016, .40, .077, .30, GOLD);
        box(solid, pose, 0, 1.34, .155, .12, .23, .025, SILK);
        box(solid, pose, 0, 1.39, .177, .064, .082, .04, LUMEN);

        for (int i = 0; i < 12; i++) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(i * 30));
            pose.translate(0, 1.03, .125);
            pose.mulPose(Axis.XP.rotationDegrees(-19 + 4 * Mth.sin(time * .09F + i * .55F)));
            box(solid, pose, 0, -.24, 0, .14, .48, .045, i % 3 == 0 ? SILK : PEARL);
            pose.translate(0, -.47, 0);
            pose.mulPose(Axis.XP.rotationDegrees(-12 - 5 * breath));
            box(solid, pose, 0, -.13, 0, .15, .27, .04, i % 3 == 0 ? SILK : PEARL);
            box(solid, pose, 0, -.25, .026, .14, .028, .012, GOLD);
            pose.popPose();
        }

        for (int side : new int[]{-1, 1}) {
            pose.pushPose();
            pose.translate(.29 * side, 1.45, 0);
            pose.mulPose(Axis.ZP.rotationDegrees(13 * side));
            pose.mulPose(Axis.XP.rotationDegrees(4 * side * breath));
            box(solid, pose, .01 * side, -.035, 0, .25, .17, .30, SILK);
            box(solid, pose, 0, -.18, 0, .19, .22, .21, PEARL);
            pose.translate(0, -.29, 0);
            pose.mulPose(Axis.XP.rotationDegrees(-16 + 4 * breath));
            box(solid, pose, 0, -.095, 0, .159, .19, .18, PEARL);
            box(solid, pose, 0, -.19, 0, .172, .054, .205, GOLD);
            box(solid, pose, 0, -.25, 0, .116, .09, .128, 0xffedd0cd);
            pose.popPose();
        }

        pose.pushPose();
        orientAureliaHead(pose, headYaw, pitch);
        box(solid, pose, 0, .04, 0, .14, .10, .14, 0xffedd0cd);
        box(solid, pose, 0, .29, .015, .36, .37, .34, 0xffedd0cd, false);
        box(solid, pose, 0, .36, -.104, .414, .284, .218, SILK);
        box(solid, pose, 0, .479, .048, .397, .097, .302, PEARL);
        for (int i = -3; i <= 3; i++) {
            double center = .411 - Math.abs(i) * .009;
            box(solid, pose, i * .055, center, .160 + (3 - Math.abs(i)) * .006,
                    .054, .101, .072, i % 2 == 0 ? PEARL : SILK);
        }
        animateExpression(solid, pose, time, headYaw);
        for (int side : new int[]{-1, 1}) {
            box(solid, pose, side * .205, .284, .046, .042, .112, .11, 0xffe2bcbf);
            box(solid, pose, side * .229, .23, .047, .025, .083, .033, GOLD);
            box(solid, pose, side * .229, .177, .047, .029, .036, .036, LUMEN);
        }
        for (int strand = 0; strand < 9; strand++) {
            pose.pushPose();
            double spread = (strand - 4) / 4.0;
            pose.translate(spread * .185, .38, -.115 + .043 * Math.abs(spread));
            pose.mulPose(Axis.ZP.rotationDegrees((float) (spread * 11)));
            for (int part = 0; part < 5; part++) {
                pose.mulPose(Axis.XP.rotationDegrees(5 + 4 * Mth.sin(time * .085F - part * .65F + strand * .38F)));
                double length = .14 - part * .009;
                box(solid, pose, 0, -length / 2, -.015 - strand * .003, .061 - part * .006, length - .003, .067, strand % 3 == 0 ? PEARL : SILK);
                pose.translate(0, -length, 0);
            }
            pose.popPose();
        }
        for (int i = 0; i < 16; i++) {
            if (i % 4 == 0) continue;
            pose.pushPose();
            pose.translate(0, .54, -.015);
            pose.mulPose(Axis.YP.rotationDegrees(i * 22.5F));
            box(solid, pose, 0, i % 2 == 0 ? .055 : .015, .248, .075, .077, .033, GOLD);
            pose.popPose();
        }
        pose.popPose();

        for (int side : new int[]{-1, 1}) {
            pose.pushPose();
            pose.translate(side * (.61 + .07 * breath), 1.38 + .12 * Mth.sin(time * .06F + side), -.14);
            pose.mulPose(Axis.YP.rotationDegrees(time * side * 1.7F));
            pose.mulPose(Axis.ZP.rotationDegrees(45));
            box(solid, pose, 0, 0, 0, .16, .16, .16, GOLD);
            box(solid, pose, 0, 0, 0, .11, .26, .11, LUMEN);
            box(solid, pose, 0, 0, 0, .26, .11, .11, PEARL);
            pose.popPose();
        }
        // Draw the textured front after releasing the solid geometry buffer.
        pose.pushPose();
        orientAureliaHead(pose, headYaw, pitch);
        VertexConsumer face = buffers.getBuffer(RenderType.entityCutoutNoCull(Rangi.id("textures/entity/aurelia_face.png")));
        faceVertex(face, pose.last(), -.18F, .105F, .185F, 0, 1);
        faceVertex(face, pose.last(), .18F, .105F, .185F, 1, 1);
        faceVertex(face, pose.last(), .18F, .475F, .185F, 1, 0);
        faceVertex(face, pose.last(), -.18F, .475F, .185F, 0, 0);
        pose.popPose();
    }

    private static void orientAureliaHead(PoseStack pose, float yaw, float pitch) {
        pose.translate(0, 1.53, 0);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.clamp(pitch, -20, 20)));
    }

    private static void animateExpression(VertexConsumer out, PoseStack pose, float time, float gaze) {
        float phase = time % 121;
        float closed = phase > 113 ? Mth.sin((phase - 113) * Mth.PI / 8) : 0;
        double blink = Mth.smoothstep(Mth.clamp(closed, 0, 1));
        for (int side = -1; side <= 1; side += 2) {
            pose.pushPose();
            float lift = Mth.sin(time * .043F + side * .7F) * .004F;
            pose.translate(side * .095, .342 + lift, .190);
            pose.mulPose(Axis.ZP.rotationDegrees(side * -7 + Mth.clamp(gaze * .09F, -4, 4)));
            box(out, pose, 0, 0, 0, .093, .011, .005, 0xff886f90);
            pose.popPose();

            double height = .071 * blink;
            if (height < .001) continue;
            double edge = .329 - height;
            box(out, pose, side * .099, edge + height / 2, .190, .135, height, .005, 0xffe7bbbf);
            box(out, pose, side * .099, edge, .194, .132, .008, .004, INK);
        }
    }

    /** What the eclipse form is doing this frame. Veil is 1 over the face and 0 thrown back (which is also her combat stance). */
    private record Motion(float time, float headYaw, float pitch, float walk, float stride, float veil, float strike) {
        float breath() {
            return Mth.sin(time * .075F);
        }

        float combat() {
            return 1 - veil;
        }

        float swing() {
            return Mth.cos(walk * .6662F) * 40 * Math.min(stride, 1);
        }
    }

    /** The eclipse form, built on a player-sized skeleton. Units are skin pixels. */
    private static void umbra(PoseStack pose, MultiBufferSource buffers, Motion m) {
        pose.pushPose();
        pose.scale(PX, PX, PX);
        // Each buffer is released when the next one is requested, so every pass finishes before the next begins.
        umbraFigure(new Pass(buffers.getBuffer(FirmamentRenderTypes.BODY), false), pose, m);
        umbraFigure(new Pass(buffers.getBuffer(FirmamentRenderTypes.GLOW), true), pose, m);
        if (m.veil() < .97F) {
            VertexConsumer face = buffers.getBuffer(RenderType.entityCutoutNoCull(Rangi.id("textures/entity/aurelia_eclipse_face.png")));
            pose.pushPose();
            hipFrame(pose, m);
            torsoFrame(pose, m);
            neckFrame(pose, m);
            faceVertex(face, pose.last(), -4, 0, 4.02F, 0, 1);
            faceVertex(face, pose.last(), 4, 0, 4.02F, 1, 1);
            faceVertex(face, pose.last(), 4, 8, 4.02F, 1, 0);
            faceVertex(face, pose.last(), -4, 8, 4.02F, 0, 0);
            pose.popPose();
        }
        pose.popPose();
    }

    private static int haze(int alpha) {
        return alpha << 24 | VIOLET_HAZE;
    }

    private static void hipFrame(PoseStack pose, Motion m) {
        pose.translate(0, .25F * m.breath() - 1.1F * m.combat(), 0);
    }

    /** Hips to shoulders: a relaxed contrapposto at rest, a forward lean and twist when she fights. */
    private static void torsoFrame(PoseStack pose, Motion m) {
        float combat = m.combat();
        pose.translate(0, 12, 0);
        pose.mulPose(Axis.XP.rotationDegrees(10 * combat));
        pose.mulPose(Axis.YP.rotationDegrees(-10 * combat));
        pose.mulPose(Axis.ZP.rotationDegrees(2.5F * (1 - combat) + .6F * m.breath()));
        pose.translate(0, -12, 0);
    }

    private static void neckFrame(PoseStack pose, Motion m) {
        pose.translate(0, 24, 0);
        pose.mulPose(Axis.YP.rotationDegrees(m.headYaw() + 8 * m.combat()));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.clamp(m.pitch(), -25, 25) - 6 * m.combat()));
        pose.mulPose(Axis.ZP.rotationDegrees(-4 * (1 - m.combat())));
    }

    /** Armour and equipment manifest a little after the veil starts to lift, and fade a little before it falls. */
    private static float manifest(Motion m) {
        return (float) Mth.smoothstep(Mth.clamp(m.combat() * 1.4F - .3F, 0, 1));
    }

    private static void umbraFigure(Pass p, PoseStack pose, Motion m) {
        // Each part restarts its grain from a fixed seed, so parts that come and go never reshuffle the others.
        p.manifest = manifest(m);
        pose.pushPose();
        hipFrame(pose, m);
        for (int side = -1; side <= 1; side += 2) {
            p.reseed(1000 + side * 100);
            umbraLeg(p, pose, m, side);
        }
        pose.pushPose();
        torsoFrame(pose, m);
        p.reseed(2000);
        umbraTorso(p, pose, m);
        p.reseed(3000);
        umbraHalo(p, pose, m);
        for (int side = -1; side <= 1; side += 2) {
            p.reseed(4000 + side * 100);
            umbraArm(p, pose, m, side);
        }
        pose.pushPose();
        neckFrame(pose, m);
        p.reseed(5000);
        umbraHead(p, pose, m.time());
        p.reseed(6000);
        umbraVeil(p, pose, m);
        pose.popPose();
        pose.popPose();
        pose.popPose();
        for (int side = -1; side <= 1; side += 2) {
            p.reseed(7000 + side * 100);
            umbraMoon(p, pose, m, side);
        }
    }

    private static void umbraLeg(Pass p, PoseStack pose, Motion m, int side) {
        float combat = m.combat();
        // Knee bend that keeps the foot on the ground while the hips sink into the stance.
        float bend = (float) Math.toDegrees(Math.acos(Mth.clamp((12 - 1.1F * combat) / 12F, 0, 1)));
        bend += side > 0 ? 7 * (1 - combat) : 0;
        pose.pushPose();
        pose.translate(side * 2, 12, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(side * (1.5F + 5 * combat)));
        pose.mulPose(Axis.XP.rotationDegrees(m.swing() * side - bend + (side < 0 ? -12 : 10) * combat));
        p.cloth(pose, 0, -3, 0, 3.9, 6.2, 3.9, UMBRA_CLOTH);
        p.armor(pose, side * 1.6, -2.8, 0, 1, 4.6, 3.6, UMBRA_PLATE);
        p.armor(pose, side * 2.15, -2.8, 0, .3, 4, .8, UMBRA_GOLD);
        p.armor(pose, 0, -3.4, 1.9, 3.2, 4, .6, UMBRA_PLATE);
        pose.translate(0, -6, 0);
        pose.mulPose(Axis.XP.rotationDegrees(2 * bend));
        p.armor(pose, 0, 0, 1.95, 3.6, 2.4, 1.2, UMBRA_EDGE);
        p.armor(pose, 0, 0, 2.65, 1.1, 1.1, .4, UMBRA_GOLD);
        p.solid(pose, 0, -3, 0, 4.1, 6, 4.1, UMBRA_ARMOR);
        p.armor(pose, 0, -3.2, 1.95, 3.4, 4.8, .8, UMBRA_PLATE);
        p.armor(pose, 0, -3, 2.45, .6, 4, .3, UMBRA_GOLD);
        p.armorLight(pose, 0, -1.4, 0, 4.25, .2, 4.25, haze(0x88));
        pose.translate(0, -6, 0);
        pose.mulPose(Axis.XP.rotationDegrees(-bend));
        p.solid(pose, 0, .7, .5, 4.3, 1.4, 5, UMBRA_ARMOR);
        p.armor(pose, 0, .5, 3.3, 3, 1, 1, UMBRA_EDGE);
        p.armor(pose, 0, 1.6, 0, 4.4, .4, 4.4, UMBRA_GOLD);
        pose.popPose();
    }

    private static void umbraTorso(Pass p, PoseStack pose, Motion m) {
        float breath = m.breath(), time = m.time();
        p.cloth(pose, 0, 18, 0, 7.6, 12, 3.6, UMBRA_CLOTH);
        p.cloth(pose, 0, 15.4, .1, 7.8, 3.4, 3.9, UMBRA_CLOTH_LIGHT);
        p.cloth(pose, 0, 13.1, 0, 8, 1, 4.1, UMBRA_CLOTH_LIGHT);
        for (int k = 0; k < 3; k++) p.solid(pose, 0, 14.4 + k * .95, 2.05, 2.4, .25, .2, UMBRA_GOLD);
        // Breastplate in layers, a gold collar and side filigree.
        p.armor(pose, 0, 21.3 + .1 * breath, .15, 8.4, 5.2, 4.4, UMBRA_PLATE);
        p.armor(pose, 0, 22.6, .45, 7.4, 2.4, 4.2, UMBRA_ARMOR);
        p.armor(pose, 0, 24, .1, 8.8, .8, 4.8, UMBRA_GOLD);
        for (int side = -1; side <= 1; side += 2) {
            p.armor(pose, side * 2.6, 23.2, 2.65, 2.6, .35, .3, UMBRA_GOLD);
            p.armor(pose, side * 3.9, 21.4, 2.3, .35, 3.8, .3, UMBRA_GOLD);
            p.armor(pose, side * 4, 20.5, 0, .5, 6, 3.8, UMBRA_ARMOR);
        }
        // The eclipse on her chest: a black disc in a gold ring with violet corona flares.
        p.armor(pose, 0, 21.2, 2.55, 2.8, 2.8, .4, UMBRA_GOLD);
        p.armor(pose, 0, 21.2, 2.8, 2, 2, .2, MOON);
        int pulse = (int) (110 + 60 * Mth.sin(time * .12F));
        for (int k = 0; k < 4; k++) {
            pose.pushPose();
            pose.translate(0, 21.2, 2.9);
            pose.mulPose(Axis.ZP.rotationDegrees(k * 90 + 45));
            p.armorLight(pose, 0, 1.9, 0, .35, 1.2, .1, haze(pulse));
            pose.popPose();
        }
        p.armorLight(pose, 0, 21.2, 2.95, 3.1, 3.1, .05, haze(pulse / 4));
        // Back plate with gold spine lames.
        p.armor(pose, 0, 20.4, -2.1, 7.6, 7, .7, UMBRA_PLATE);
        for (int i = 0; i < 4; i++) p.armor(pose, 0, 17.6 + i * 1.6, -2.6, 2.4 - i * .3, .5, .5, UMBRA_GOLD);
        p.armor(pose, 0, 13.1, 0, 8.6, 1.2, 4.6, UMBRA_ARMOR);
        p.armor(pose, 0, 13.1, 2.4, 1.8, 1.6, .4, UMBRA_GOLD);

        // A long coat in panels, split at the front, swaying and flaring out in the stance.
        float[] angles = {-38, 38, -95, 95, -150, 150, 180};
        for (int i = 0; i < angles.length; i++) {
            double angle = Math.toRadians(angles[i]);
            boolean back = Math.abs(angles[i]) > 120;
            pose.pushPose();
            pose.translate(Math.sin(angle) * 4.3, 13.2, Math.cos(angle) * 2.4);
            pose.mulPose(Axis.YP.rotationDegrees(angles[i]));
            float sway = 2.5F * Mth.sin(time * .07F + i * 1.3F);
            pose.mulPose(Axis.XP.rotationDegrees(-7 - 9 * m.combat() - (back ? 5 : 0) + sway));
            double width = back ? 4 : 3.3;
            for (int s = 0; s < 2; s++) {
                double length = s == 0 ? 4.8 : 5.4 - (i % 2) * .6;
                p.cloth(pose, 0, -length / 2, 0, width, length + .1, .4, s == 0 ? UMBRA_CLOTH : UMBRA_CLOTH_LIGHT);
                p.armor(pose, 0, -length / 2, .22, .3, length * .8, .1, UMBRA_GOLD);
                pose.translate(0, -length, 0);
                pose.mulPose(Axis.XP.rotationDegrees(-4 + sway * .8F));
                width *= .94;
            }
            p.solid(pose, 0, .2, .05, width, .45, .5, UMBRA_GOLD);
            pose.popPose();
        }
    }

    /** The scythe's swing as {upper arm, forearm, weight}: wind up overhead, cut down, recover. */
    private static float[] scytheSwing(float s) {
        if (s < .3F) return new float[]{-165, -20, (float) Mth.smoothstep(s / .3F)};
        if (s < .5F) {
            float k = (float) Mth.smoothstep((s - .3F) / .2F);
            return new float[]{Mth.lerp(k, -165, 35), Mth.lerp(k, -20, -5), 1};
        }
        return new float[]{35, -5, 1 - (float) Mth.smoothstep((s - .5F) / .5F)};
    }

    private static void umbraArm(Pass p, PoseStack pose, Motion m, int side) {
        boolean weapon = side < 0;
        float combat = m.combat(), breath = m.breath();
        float upper, lower, flare;
        float fold = side * -38 * (1 - combat);
        if (weapon) {
            upper = Mth.lerp(combat, -16, -8);
            lower = Mth.lerp(combat, -62, -22);
            float s = m.strike();
            if (s >= 0 && s <= 1) {
                float[] swing = scytheSwing(s);
                upper = Mth.lerp(swing[2], upper, swing[0]);
                lower = Mth.lerp(swing[2], lower, swing[1]);
            }
            flare = 3 + 11 * combat;
        } else {
            upper = Mth.lerp(combat, -16, -35);
            lower = Mth.lerp(combat, -62, -42);
            flare = 3 + 19 * combat;
        }
        pose.pushPose();
        pose.translate(side * 6, 22, 0);
        pose.mulPose(Axis.XP.rotationDegrees(upper + 1.5F * breath));
        pose.mulPose(Axis.ZP.rotationDegrees(side * (flare + 2 * breath)));
        p.cloth(pose, 0, -2.5, 0, 3.5, 5, 3.5, UMBRA_CLOTH);
        p.armor(pose, 0, -2.6, 0, 3.9, 2.8, 3.9, UMBRA_ARMOR);
        p.armor(pose, 0, -1.1, 0, 4, .35, 4, UMBRA_GOLD);
        // Pauldron of overlapping scales, each edged in gold and drooping further out.
        for (int l = 0; l < 4; l++) {
            pose.pushPose();
            pose.translate(side * (.6 + l * .55), 2 - l * 1.05, 0);
            pose.mulPose(Axis.ZP.rotationDegrees(side * -(10 + l * 9)));
            p.armor(pose, 0, 0, 0, 5.6 - l * .5, 1.4, 5.6 - l * .4, l % 2 == 0 ? UMBRA_PLATE : UMBRA_ARMOR);
            p.armor(pose, 0, -.75, 0, 5.7 - l * .5, .3, 5.7 - l * .4, UMBRA_GOLD);
            p.armorLight(pose, 0, -.95, 0, 5.75 - l * .5, .12, 5.75 - l * .4, haze(0x55));
            pose.popPose();
        }
        pose.translate(0, -5, 0);
        pose.mulPose(Axis.XP.rotationDegrees(lower));
        pose.mulPose(Axis.ZP.rotationDegrees(fold));
        p.cloth(pose, 0, -3, 0, 3.5, 6, 3.5, UMBRA_CLOTH);
        p.cloth(pose, 0, -5.4, 0, 4.1, 1.4, 4.1, UMBRA_CLOTH_LIGHT);
        p.armor(pose, 0, -3, 0, 4.3, 6, 4.3, UMBRA_ARMOR);
        p.armor(pose, side * 2.15, -3, 0, .8, 4.6, 2.6, UMBRA_PLATE);
        p.armor(pose, 0, -.6, 0, 4.5, .5, 4.5, UMBRA_GOLD);
        p.armor(pose, 0, -5.4, 0, 4.5, .4, 4.5, UMBRA_GOLD);
        p.armor(pose, 0, .2, -2.1, 2.6, 2.2, .9, UMBRA_EDGE);
        p.armorLight(pose, 0, -3, 0, 4.45, .2, 4.45, haze(0x88));
        pose.translate(0, -6, 0);
        // A plain hand while veiled; the gauntlet closes over it as the armour forms.
        p.grain(pose, 0, -1.2, 0, 3, 2.4, 3, UMBRA_SKIN, .02F, ALL_FACES);
        p.armor(pose, 0, -1.2, 0, 3.6, 2.6, 3.6, UMBRA_ARMOR);
        p.armor(pose, 0, -.6, 1.75, 3.7, .8, .5, UMBRA_GOLD);
        if (weapon && p.manifest >= .02F) {
            pose.translate(0, -1, 0);
            pose.mulPose(Axis.ZP.rotationDegrees(side * -flare));
            pose.mulPose(Axis.XP.rotationDegrees(65));
            pose.scale(p.manifest, p.manifest, p.manifest);
            umbraScythe(p, pose, m.time());
        }
        pose.popPose();
    }

    /** The crescent blade: inside one circle and outside another, so it thins to a point. */
    private static boolean crescent(int x, int y) {
        double ax = x, ay = y + 4, bx = x - 1.5, by = y + 6.5;
        return x >= 0 && y >= 0 && ax * ax + ay * ay <= 14.5 * 14.5 && bx * bx + by * by > 13 * 13;
    }

    private static void umbraScythe(Pass p, PoseStack pose, float time) {
        p.solid(pose, 0, 4, 0, .8, 34, .8, UMBRA_ARMOR);
        for (int i = 0; i < 8; i++) p.cloth(pose, 0, -9 + i * 1.1, 0, 1, .5, 1, i % 2 == 0 ? UMBRA_CLOTH_LIGHT : UMBRA_CLOTH);
        for (double y : new double[]{-.5, 2, 10, 20.3}) p.solid(pose, 0, y, 0, 1.2, .6, 1.2, UMBRA_GOLD);
        p.solid(pose, 0, -13.4, 0, 1.4, 1.2, 1.4, UMBRA_GOLD);
        p.solid(pose, 0, -14.9, 0, .5, 2, .5, UMBRA_EDGE);
        p.solid(pose, 0, 21.6, 0, 1.8, 2, 1.8, UMBRA_PLATE);
        p.solid(pose, 0, 22.9, 0, 1.4, .6, 1.4, UMBRA_GOLD);
        p.solid(pose, 0, 24.3, 0, .6, 2.2, .6, UMBRA_GOLD);
        p.solid(pose, 0, 21.6, 1.05, 1.3, 1.3, .3, MOON);
        p.light(pose, 0, 21.6, 1.25, 1.6, 1.6, .05, haze(0x90));
        p.light(pose, 0, 4, 0, 1.3, 34, 1.3, haze(0x1c));

        // The blade, sculpted voxel by voxel: a steel back, a pale cutting edge, violet light along it.
        pose.pushPose();
        pose.translate(0, 21, 0);
        pose.mulPose(Axis.YP.rotationDegrees(180));
        p.voxels(pose, 15, 12, 1, .6, -1, 0, (x, y, z) -> z == 0 && crescent(x, y),
                (x, y, z) -> !crescent(x, y - 1) ? BLADE_EDGE : !crescent(x, y + 1) ? UMBRA_EDGE : UMBRA_PLATE, .1F);
        if (p.glow) {
            for (int x = 0; x < 15; x++) {
                for (int y = 0; y < 12; y++) {
                    if (crescent(x, y) && !crescent(x, y - 1)) box(p.out, pose, .6 + x, -1 + y - .3, 0, 1.05, .5, 1.3, 0xb0b070ff);
                }
            }
        }
        pose.popPose();

        // Lightning crawling up the shaft, redrawn a few times a second.
        int flash = (int) (time / 2.5F);
        if (p.glow && hash(flash) > .4F) {
            Matrix4f matrix = pose.last().pose();
            Vec3 last = new Vec3(0, -12, 0);
            for (int k = 1; k <= 8; k++) {
                Vec3 next = new Vec3((hash(flash * 31 + k) - .5) * 3, -12 + k * 4.2, (hash(flash * 17 + k) - .5) * 3);
                beam(p.out, matrix, last, next, .16, 0xccc597ff);
                if (hash(flash * 7 + k) > .7F) {
                    Vec3 fork = next.add((hash(flash * 5 + k) - .5) * 5, 1.5, (hash(flash * 3 + k) - .5) * 5);
                    beam(p.out, matrix, next, fork, .1, 0x99c597ff);
                }
                last = next;
            }
        }
    }

    /** An eclipse halo behind her shoulders: a slowly turning gold ring with violet blades for rays. */
    private static void umbraHalo(Pass p, PoseStack pose, Motion m) {
        if (p.manifest < .02F) return;
        pose.pushPose();
        pose.translate(0, 26, -5.6);
        pose.scale(p.manifest, p.manifest, p.manifest);
        pose.mulPose(Axis.XP.rotationDegrees(-8));
        pose.mulPose(Axis.ZP.rotationDegrees(m.time() * .4F));
        p.voxels(pose, 23, 23, 1, -11, -11, 0, (x, y, z) -> {
            if (z != 0 || x < 0 || y < 0 || x > 22 || y > 22) return false;
            double r = Math.hypot(x - 11, y - 11);
            return r >= 9.6 && r <= 11;
        }, (x, y, z) -> UMBRA_GOLD, .1F);
        for (int i = 0; i < 12; i++) {
            pose.pushPose();
            pose.mulPose(Axis.ZP.rotationDegrees(i * 30));
            double length = i % 2 == 0 ? 4.4 : 2.6;
            pose.translate(0, 11.4, 0);
            p.solid(pose, 0, length / 2, 0, 1.1, length, .5, UMBRA_PLATE);
            p.solid(pose, 0, length + .4, 0, .5, .9, .4, UMBRA_GOLD);
            p.light(pose, 0, length / 2, .3, .5, length * .8, .1, haze(0x70));
            pose.popPose();
        }
        int pulse = (int) (40 + 25 * Mth.sin(m.time() * .09F));
        for (int i = 0; i < 24; i++) {
            pose.pushPose();
            pose.mulPose(Axis.ZP.rotationDegrees(i * 15));
            p.light(pose, 0, 10.3, .4, 2.8, 2.6, .1, haze(pulse));
            pose.popPose();
        }
        pose.popPose();
    }

    /** A strand of hair: chained segments that narrow to a violet point, swaying with time. */
    private static void strand(Pass p, PoseStack pose, int segments, double length, double width, double depth,
                               float bend, float sway, int tone) {
        pose.pushPose();
        for (int k = 0; k < segments; k++) {
            pose.mulPose(Axis.XP.rotationDegrees(bend + sway * Mth.sin(k * .9F)));
            double w = width * (1 - .55 * k / segments);
            int color = k == segments - 1 && segments > 2 ? UMBRA_HAIR_TIP : (tone + k) % 4 == 0 ? UMBRA_HAIR_LIGHT : UMBRA_HAIR;
            p.hair(pose, 0, -length / 2, 0, w, length + .15, depth, color);
            pose.translate(0, -length, 0);
        }
        p.hair(pose, 0, -.6, 0, width * .3, 1.2, depth * .7, segments > 2 ? UMBRA_HAIR_TIP : UMBRA_HAIR);
        pose.popPose();
    }

    private static void umbraHead(Pass p, PoseStack pose, float time) {
        p.grain(pose, 0, 4, 0, 8, 8, 8, UMBRA_SKIN, .02F, NO_FRONT);
        p.hair(pose, 0, 8.4, -.4, 8.8, 1.2, 9, UMBRA_HAIR);
        p.hair(pose, 0, 4.2, -4.4, 9, 9, 1.2, UMBRA_HAIR);
        for (int side = -1; side <= 1; side += 2) {
            p.hair(pose, side * 4.4, 4.6, -.9, 1, 7.8, 7.4, UMBRA_HAIR);
            p.hair(pose, side * 4.3, 2.4, -3, 1.6, 7, 3.6, UMBRA_HAIR_LIGHT);
            p.light(pose, side * 1.875, 3.5, 4.06, 1.8, 1.4, .1, 0x30ffc860);
            for (int lock = 0; lock < 2; lock++) {
                pose.pushPose();
                pose.translate(side * (3.75 + lock * .6), 6.5, 3.6 - lock * 1.3);
                pose.mulPose(Axis.ZP.rotationDegrees(side * (3 + lock * 6)));
                strand(p, pose, 4 - lock, 3, 1.4, 1, 2 * Mth.sin(time * .07F + lock + side), 3, lock);
                pose.popPose();
            }
            for (int k = 0; k < 3; k++) {
                pose.pushPose();
                pose.translate(side * 4.6, 6 - k * 1.8, -1.6 - k * .8);
                pose.mulPose(Axis.ZP.rotationDegrees(side * (22 + k * 8)));
                strand(p, pose, 2, 2.2 + k * .4, 1.3, 1.1, 5, 2, k);
                pose.popPose();
            }
        }
        for (int i = 0; i < 8; i++) {
            double length = 1.6 + (i * 5 % 3) * .5;
            p.hair(pose, -3.5 + i, 8 - length / 2, 4.2, 1.05, length, .6, i % 3 == 0 ? UMBRA_HAIR_LIGHT : UMBRA_HAIR);
        }
        double[][] fringe = {{-3, 14, 2.4}, {-1.6, 6, 2.9}, {-.3, -4, 2.6}, {1.1, -10, 3}, {2.6, -16, 2.3}};
        for (int i = 0; i < fringe.length; i++) {
            pose.pushPose();
            pose.translate(fringe[i][0], 8.3, 4.6);
            pose.mulPose(Axis.ZP.rotationDegrees((float) fringe[i][1]));
            strand(p, pose, 2, fringe[i][2] / 2, 1.5, .7, -6, 2, i);
            pose.popPose();
        }
        for (int layer = 0; layer < 2; layer++) {
            int strands = layer == 0 ? 9 : 7;
            for (int s = 0; s < strands; s++) {
                double spread = (s - (strands - 1) / 2.0) / ((strands - 1) / 2.0);
                pose.pushPose();
                pose.translate(spread * (3.8 + layer * .8), 6.5 - layer * .8, -4.7 - layer * .9);
                pose.mulPose(Axis.ZP.rotationDegrees((float) (spread * (4 + layer * 6))));
                float sway = 3 * Mth.sin(time * .08F + s * .4F + layer);
                strand(p, pose, 5 + layer, 3.2 + (s * 3 % 4) * .2, 1.8 - layer * .2, 1.1, 3 + layer + sway * .3F, 2 + sway, s + layer);
                pose.popPose();
            }
        }
        // Gold circlet with a black jewel, and a corona of rays standing behind it.
        p.solid(pose, 0, 7.4, 4.6, 8.8, .6, .3, UMBRA_GOLD);
        for (int side = -1; side <= 1; side += 2) p.solid(pose, side * 4.95, 7.4, 0, .3, .6, 9.2, UMBRA_GOLD);
        p.solid(pose, 0, 7.4, -4.95, 8.8, .6, .3, UMBRA_GOLD);
        p.solid(pose, 0, 7.4, 4.85, 1.8, 1.8, .3, UMBRA_GOLD);
        p.solid(pose, 0, 7.4, 5.05, 1, 1, .2, MOON);
        p.light(pose, 0, 7.4, 5.2, 1.4, 1.4, .05, haze(0x80));
        for (int i = -3; i <= 3; i++) {
            pose.pushPose();
            pose.translate(i * 1.25, 8.8, -1.6);
            pose.mulPose(Axis.ZP.rotationDegrees(-i * 10));
            pose.mulPose(Axis.XP.rotationDegrees(-18));
            double length = 2.2 + (3 - Math.abs(i)) * .8;
            p.armor(pose, 0, length / 2, 0, .5, length, .5, UMBRA_GOLD);
            pose.popPose();
        }
    }

    /**
     * The veil: hinged over the brow, a top panel covering the face and a lower drape to the chest. Revealed, it
     * swings forward and up over the crown, and the drape falls down her back.
     */
    private static void umbraVeil(Pass p, PoseStack pose, Motion m) {
        float lift = 1 - m.veil();
        if (lift > .999F) lift = 1;
        float sway = Mth.sin(m.time() * .06F);
        pose.pushPose();
        pose.translate(0, 9.6, 5.3);
        pose.mulPose(Axis.XP.rotationDegrees(-270 * lift + 2 * sway));
        // Top panel: vertical folds, alternately raised, so the sheer cloth catches the light.
        for (int i = 0; i < 7; i++) {
            double x = -3.9 + i * 1.3;
            p.cloth(pose, x, -4.6, i % 2 == 0 ? .12 : -.04, 1.35, 9.2, .3, i % 3 == 1 ? UMBRA_CLOTH_LIGHT : UMBRA_VEIL);
        }
        p.solid(pose, 0, -.3, .2, 9.4, .5, .45, UMBRA_GOLD);
        p.solid(pose, 0, -2.9, .3, 2.2, 2.2, .3, UMBRA_GOLD);
        p.solid(pose, 0, -2.9, .45, 1.4, 1.4, .1, MOON);
        p.light(pose, 0, -2.9, .55, 2.6, 2.6, .05, haze(0x70));
        for (int k = 0; k < 3; k++) p.solid(pose, 0, -4.6 - k * 1.3, .3, .3, .7, .2, UMBRA_GOLD);
        pose.translate(0, -9.2, 0);
        pose.mulPose(Axis.XP.rotationDegrees(-90 * lift + 4 * sway));
        // Drape: strips flaring outward, each a different length, ending in gold-tipped points.
        for (int i = 0; i < 8; i++) {
            double x = -4.55 + i * 1.3, length = 4.6 + (i * 5 % 4) * .7 - Math.abs(i - 3.5) * .3;
            pose.pushPose();
            pose.translate(x, 0, i % 2 == 0 ? .12 : -.04);
            pose.mulPose(Axis.ZP.rotationDegrees((float) ((i - 3.5) * -2.5)));
            pose.mulPose(Axis.XP.rotationDegrees(2 * Mth.sin(m.time() * .08F + i)));
            p.cloth(pose, 0, -length / 2, 0, 1.35, length, .3, i % 3 == 1 ? UMBRA_CLOTH_LIGHT : UMBRA_VEIL);
            p.cloth(pose, 0, -length - .4, 0, .8, .8, .3, UMBRA_VEIL);
            p.solid(pose, 0, -length - 1, .05, .35, .5, .35, UMBRA_GOLD);
            pose.popPose();
        }
        pose.popPose();
    }

    /** A black moon in eclipse: a voxel sphere with a gold crescent of light, a tilted orbiting ring and a violet corona. */
    private static void umbraMoon(Pass p, PoseStack pose, Motion m, int side) {
        float time = m.time(), bob = Mth.sin(time * .05F + side * 1.7F);
        if (p.manifest < .02F) return;
        pose.pushPose();
        pose.translate(side * (19 + 2 * m.combat()), 30 + 1.4 * bob, -4);
        pose.scale(p.manifest, p.manifest, p.manifest);
        pose.mulPose(Axis.YP.rotationDegrees(m.headYaw() * .5F + time * .5F * side));
        p.voxels(pose, 11, 11, 11, -5, -5, -5, (x, y, z) -> sphere(x, y, z, 4.7, 5), (x, y, z) -> MOON, .12F);
        // The crescent: shell of a slightly larger sphere, left only where the dark body does not cover it.
        p.voxels(pose, 13, 13, 13, -6, -6, -6,
                (x, y, z) -> sphere(x, y, z, 5.2, 6) && !sphere(x + 1, y, z - 1, 5.2, 6) && !sphere(x, y, z, 4.6, 6),
                (x, y, z) -> UMBRA_GOLD, .1F);
        pose.pushPose();
        pose.mulPose(Axis.ZP.rotationDegrees(24 * side));
        pose.mulPose(Axis.XP.rotationDegrees(72));
        pose.mulPose(Axis.ZP.rotationDegrees(time * 2.2F));
        p.voxels(pose, 19, 19, 1, -9, -9, 0, (x, y, z) -> {
            if (z != 0 || x < 0 || y < 0 || x > 18 || y > 18) return false;
            double r = Math.hypot(x - 9, y - 9);
            return r >= 7.6 && r <= 8.8;
        }, (x, y, z) -> (x + y) % 5 == 0 ? UMBRA_GOLD : UMBRA_EDGE, .1F);
        pose.popPose();
        if (p.glow) {
            for (int k = 0; k < 16; k++) {
                float rise = (time * .2F + k * 2.37F) % 10;
                float fade = 1 - rise / 10;
                double angle = k * 2.4 + time * .02;
                double radius = 5.4 + (k * 7 % 5) * .3;
                double size = 1.4 * fade + .3;
                box(p.out, pose, Math.sin(angle) * radius, -3 + rise * 1.2, Math.cos(angle) * radius,
                        size, size * 1.3, size, (int) (110 * fade) << 24 | 0x8a4be0);
            }
        }
        pose.popPose();
    }

    private static void manta(PoseStack pose, MultiBufferSource buffers, float time) {
        VertexConsumer translucent = buffers.getBuffer(FirmamentRenderTypes.SMOKE);
        int membrane = 0x76d8c7f2;
        box(translucent, pose, 0, .11, .12, .76, .28, 1.44, 0xbad7caef);
        for (int side : new int[]{-1, 1}) {
            Vec3 lastFront = new Vec3(side * .28, .16, .63);
            Vec3 lastBack = new Vec3(side * .28, .13, -.66);
            for (int i = 1; i <= 9; i++) {
                double span = i / 9.0;
                double y = .16 + Mth.sin(time * .11F - i * .42F) * span * .74;
                Vec3 front = new Vec3(side * (.28 + span * 2.65), y, .62 - span * .92);
                Vec3 back = new Vec3(front.x, y - .07 * (1 - span), front.z - 1.34 * (1 - span) - .05);
                quad(translucent, pose.last().pose(), lastFront, front, back, lastBack, membrane);
                Vec3 highlight = new Vec3(0, .013, -.052);
                quad(translucent, pose.last().pose(), lastFront, front, front.add(highlight), lastFront.add(highlight), 0xb8fff1dc);
                lastFront = front;
                lastBack = back;
            }
            box(translucent, pose, side * .22, .15, .84, .1, .075, .084, 0xe8fff3cd);
        }
        for (int i = 0; i < 12; i++) {
            double taper = 1 - i / 13.0;
            box(translucent, pose, .19 * Mth.sin(time * .10F - i * .43F) * (1 - taper),
                    .1 + .16 * Mth.sin(time * .11F - i * .48F), -.61 - i * .13,
                    .16 * taper, .087 * taper, .16, 0xabcbbce9);
        }
    }

}
