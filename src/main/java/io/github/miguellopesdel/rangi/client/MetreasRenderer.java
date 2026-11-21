package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.metreas.Metreas;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.slf4j.Logger;

/**
 * Metreas: her model posed by {@link MetreasFigure} for the part of the move the server runs (so what is seen is the
 * tell), drawn with its texture and then what glows (her eyes, Tenente's fuller). She falls to her side when she dies.
 */
public final class MetreasRenderer extends EntityRenderer<Metreas> {
    private static final Logger LOG = LogUtils.getLogger();
    private static final ResourceLocation GEOMETRY = Rangi.id("geo/metreas.geo.json");
    private static final ResourceLocation TEXTURE = Rangi.id("textures/entity/metreas.png");
    private static final ResourceLocation GLOW = Rangi.id("textures/entity/metreas_glow.png");
    /** Her model, read when first drawn and again after every resource reload; null until then or if it failed. */
    private static GeoModel model;
    private static boolean failed;

    public MetreasRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = .45F;
    }

    /** Forgets the model, so the next frame reads it again (the resources may have changed). */
    static void reload() {
        model = null;
        failed = false;
    }

    private static GeoModel model() {
        if (model == null && !failed) {
            try {
                model = GeoModel.load(Minecraft.getInstance().getResourceManager(), GEOMETRY, GLOW);
            } catch (Exception e) {
                failed = true;
                LOG.error("Could not read the model {}", GEOMETRY, e);
            }
        }
        return model;
    }

    @Override
    public ResourceLocation getTextureLocation(Metreas metreas) {
        return TEXTURE;
    }

    @Override
    public void render(Metreas m, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        GeoModel rig = model();
        if (rig != null) {
            float head = Mth.rotLerp(partial, m.yHeadRotO, m.yHeadRot);
            float body = Mth.rotLerp(partial, m.yBodyRotO, m.yBodyRot);
            MetreasFigure.apply(rig, MetreasFigure.angles(new MetreasFigure.State(m.move(), m.part(), m.progress(partial), m.cut(),
                    m.walkAnimation.position(partial), m.walkAnimation.speed(partial), m.tickCount + partial,
                    Mth.clamp(Mth.wrapDegrees(head - body), -60, 60), Mth.lerp(partial, m.xRotO, m.getXRot()))));
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(180 - body));
            if (m.deathTime > 0) {
                // she falls to her side, as every creature does
                float fall = Math.min(1, Mth.sqrt((m.deathTime + partial - 1) / 20F * 1.6F));
                pose.mulPose(Axis.ZP.rotationDegrees(fall * 90));
            }
            pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.scale(MetreasFigure.SCALE, MetreasFigure.SCALE, MetreasFigure.SCALE);
            int overlay = LivingEntityRenderer.getOverlayCoords(m, 0);
            // each buffer is finished when the next is asked for, so the solid pass is complete before the glow
            rig.render(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE)), light, overlay, false);
            rig.render(pose, buffers.getBuffer(RenderType.eyes(GLOW)), LightTexture.FULL_BRIGHT, overlay, true, 200);
            pose.popPose();
        }
        super.render(m, yaw, partial, pose, buffers, light);
    }
}
