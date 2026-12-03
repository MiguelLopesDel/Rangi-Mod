package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import net.minecraft.client.Minecraft;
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
import org.slf4j.Logger;

/**
 * Amaya, the true owner of the arms: her model posed by {@link MistressFigure}, drawn with its texture and then, glowing, the
 * faces its glow texture lights (eyes, tears, halo); her arms of shadow, drawn with every other arm by
 * {@link ClientMistress}, come out of the tears behind her shoulders ({@link #rift}).
 */
public final class ArmsMistressRenderer extends EntityRenderer<ArmsMistress> {
    private static final Logger LOG = LogUtils.getLogger();
    private static final ResourceLocation GEOMETRY = id("geo/arms_mistress.geo.json");
    private static final ResourceLocation TEXTURE = id("textures/entity/arms_mistress.png");
    private static final ResourceLocation GLOW = id("textures/entity/arms_mistress_glow.png");
    /** Her rig, read when first drawn and again after every resource reload; null until then or if it failed. */
    private static MistressFigure.Rig rig;
    private static boolean failed;

    public ArmsMistressRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = .45F;
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Rangi.MOD_ID, path);
    }

    /** Forgets the model, so the next frame reads it again (the resources may have changed). */
    static void reload() {
        rig = null;
        failed = false;
    }

    private static MistressFigure.Rig rig() {
        if (rig == null && !failed) {
            try {
                rig = new MistressFigure.Rig(GeoModel.load(Minecraft.getInstance().getResourceManager(), GEOMETRY, GLOW));
            } catch (Exception e) {
                failed = true;
                LOG.error("Could not read the model {}", GEOMETRY, e);
            }
        }
        return rig;
    }

    @Override
    public ResourceLocation getTextureLocation(ArmsMistress mistress) {
        return TEXTURE;
    }

    @Override
    public boolean shouldRender(ArmsMistress mistress, Frustum frustum, double x, double y, double z) {
        return mistress.shouldRender(x, y, z) && frustum.isVisible(mistress.getBoundingBox().inflate(1.5));
    }

    @Override
    public void render(ArmsMistress mistress, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        MistressFigure.Rig rig = rig();
        if (rig != null) {
            float head = Mth.rotLerp(partial, mistress.yHeadRotO, mistress.yHeadRot);
            float body = Mth.rotLerp(partial, mistress.yBodyRotO, mistress.yBodyRot);
            MistressFigure.face = mistress.face();
            MistressFigure.pose(rig, new MistressFigure.State(mistress.tickCount + partial, mistress.fury(partial),
                    Mth.clamp(Mth.wrapDegrees(body - head), -50, 50), mistress.getXRot(), mistress.walkAnimation.position(partial),
                    mistress.walkAnimation.speed(partial), mistress.sit(partial),
                    Math.max(ClientMistress.strike(mistress.getId(), mistress.level().getGameTime() + partial), mistress.pointing(partial)), mistress.halo(partial),
                    mistress.bow(partial), mistress.scorn(partial), mistress.scornYaw(partial), mistress.boredWith(), mistress.bored(partial),
                    mistress.carry(partial), mistress.asleep(partial), mistress.squint(partial), mistress.tuck(partial), mistress.shelter(partial),
                    mistress.snowPhase(), mistress.snowTime(partial), mistress.cover(partial), mistress.lean(partial)));
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(-body));
            pose.scale(MistressFigure.SCALE, MistressFigure.SCALE, MistressFigure.SCALE);
            // each buffer is finished when the next is asked for, so the solid pass is complete before the glow
            int right = rig.model.bone("right_forearm"), left = rig.model.bone("left_forearm");
            rig.model.capture(right, left);
            rig.model.render(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE)), light, OverlayTexture.NO_OVERLAY, false);
            float ball = MistressFigure.ball(mistress.snowPhase(), mistress.snowTime(partial));
            if (ball > 0) snowball(rig.model, right, left, MistressFigure.ballBetweenHands(mistress.snowPhase()), ball, buffers, light);
            // what glows burns brighter as she is roused
            // (and in the dark: by night or in a dim place her eyes shine out)
            float lit = Math.max(LightTexture.block(light), LightTexture.sky(light) * (1 - mistress.level().getSkyDarken() / 11F)) / 15F;
            int bright = (int) Math.min(255, 150 + 85 * mistress.fury(partial) + 60 * (1 - lit));
            rig.model.render(pose, buffers.getBuffer(RenderType.eyes(GLOW)), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, true, bright);
            pose.popPose();
        }
        pebbles(pose, Mth.rotLerp(partial, mistress.yBodyRotO, mistress.yBodyRot), mistress.pebbles(), buffers, light);
        super.render(mistress, yaw, partial, pose, buffers, light);
    }

    private static final ResourceLocation STONE = ResourceLocation.fromNamespaceAndPath("minecraft", "textures/block/cobblestone.png");

    /** The pebbles she has stacked on the ground beside her, sitting long: each a little smaller, each turned its own way. */
    private static void pebbles(PoseStack pose, float body, int count, MultiBufferSource buffers, int light) {
        if (count <= 0) return;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        org.joml.Matrix4f m = pose.last().pose();
        var out = buffers.getBuffer(RenderType.entityCutoutNoCull(STONE));
        float y = 0;
        for (int i = 0; i < count; i++) {
            float h = .055F - .006F * i, w = h * (1.5F - .1F * i), turn = i * 1.3F;
            org.joml.Vector3f x = m.transformDirection(new org.joml.Vector3f(Mth.cos(turn) * w, 0, Mth.sin(turn) * w), new org.joml.Vector3f());
            org.joml.Vector3f up = m.transformDirection(new org.joml.Vector3f(0, h, 0), new org.joml.Vector3f());
            org.joml.Vector3f z = m.transformDirection(new org.joml.Vector3f(-Mth.sin(turn) * w, 0, Mth.cos(turn) * w), new org.joml.Vector3f());
            org.joml.Vector3f at = m.transformPosition(new org.joml.Vector3f(.8F + .01F * (i % 2), y + h, .45F), new org.joml.Vector3f());
            cube(out, at, x, up, z, light);
            y += 2 * h;
        }
        pose.popPose();
    }

    private static final ResourceLocation SNOW = ResourceLocation.fromNamespaceAndPath("minecraft", "textures/block/snow.png");
    /** A whole snowball's half width, in her model's pixels. */
    private static final float BALL = 1.8F;

    /**
     * The snowball in her hands: at her right hand, or between both; drawn as three blocks of snow, two of them
     * turned an eighth round on the first about different axes, so it reads round from every side.
     */
    private static void snowball(GeoModel model, int right, int left, boolean between, float size, MultiBufferSource buffers, int light) {
        org.joml.Matrix4f r = model.captured(right), l = model.captured(left);
        if (r == null || between && l == null) return;
        org.joml.Vector3f at = r.transformPosition(model.lowest(right), new org.joml.Vector3f());
        if (between) at.add(l.transformPosition(model.lowest(left), new org.joml.Vector3f())).mul(.5F);
        var out = buffers.getBuffer(RenderType.entityCutoutNoCull(SNOW));
        float h = BALL * size;
        float c = Mth.cos(Mth.PI / 4), sn = Mth.sin(Mth.PI / 4), k = .84F;
        // square; turned about its upright; turned about its width
        float[][][] turns = {{{1, 0, 0}, {0, 1, 0}, {0, 0, 1}}, {{c * k, 0, sn * k}, {0, 1.05F * k, 0}, {-sn * k, 0, c * k}},
                {{1.05F * k, 0, 0}, {0, c * k, sn * k}, {0, -sn * k, c * k}}};
        for (float[][] t : turns) {
            org.joml.Vector3f[] axes = new org.joml.Vector3f[3];
            for (int i = 0; i < 3; i++) axes[i] = r.transformDirection(new org.joml.Vector3f(t[i][0] * h, t[i][1] * h, t[i][2] * h), new org.joml.Vector3f());
            cube(out, at, axes[0], axes[1], axes[2], light);
        }
    }

    /** A cube about {@code c} with these half axes, each face the whole texture. */
    private static void cube(com.mojang.blaze3d.vertex.VertexConsumer out, org.joml.Vector3f c, org.joml.Vector3f x, org.joml.Vector3f y, org.joml.Vector3f z, int light) {
        org.joml.Vector3f[] axes = {x, y, z};
        for (int f = 0; f < 6; f++) {
            org.joml.Vector3f n = new org.joml.Vector3f(axes[f / 2]).mul(f % 2 == 0 ? 1 : -1);
            org.joml.Vector3f u = axes[(f / 2 + 1) % 3], v = axes[(f / 2 + 2) % 3];
            org.joml.Vector3f centre = new org.joml.Vector3f(c).add(n);
            org.joml.Vector3f normal = new org.joml.Vector3f(n).normalize();
            float[][] corners = f % 2 == 0 ? new float[][]{{-1, -1}, {1, -1}, {1, 1}, {-1, 1}} : new float[][]{{-1, -1}, {-1, 1}, {1, 1}, {1, -1}};
            for (float[] k : corners) {
                org.joml.Vector3f q = new org.joml.Vector3f(centre).add(new org.joml.Vector3f(u).mul(k[0])).add(new org.joml.Vector3f(v).mul(k[1]));
                out.vertex(q.x, q.y, q.z, 1, 1, 1, 1, (k[0] + 1) / 2, (k[1] + 1) / 2, OverlayTexture.NO_OVERLAY, light, normal.x, normal.y, normal.z);
            }
        }
    }

    /** Where a tear hangs behind her, in blocks from her feet, before her turn (side -1 or 1). */
    static Vec3 rift(int side, float time) {
        return MistressFigure.rift(side);
    }
}
