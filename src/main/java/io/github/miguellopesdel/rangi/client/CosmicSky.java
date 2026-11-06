package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.entity.CosmicEyeEntity;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * While an eye is open the whole sky fills with green/purple stars and is lit by the eye:
 * a star cube around the camera (two layers, one slowly turning and twinkling), a radial
 * glow behind the eye, and a tinted sky/fog colour.
 */
public final class CosmicSky {
    private static final ResourceLocation STARS = Rangi.id("textures/entity/cosmic_sky_stars.png");
    private static final ResourceLocation GLOW = Rangi.id("textures/entity/cosmic_sky_glow.png");
    private static final float SKY_RADIUS = 100.0F;
    /** Colour the sky and fog drift to: a deep teal lit by the eye, with a hint of purple. */
    private static final Vec3 LIT_SKY = new Vec3(0.09, 0.17, 0.20);
    private static final Vec3 LIT_FOG = new Vec3(0.05, 0.12, 0.13);

    private CosmicSky() {
    }

    /** Strongest sky effect affecting the camera, with the eye responsible for it. */
    private static CosmicEyeEntity strongest(Vec3 cameraPos, float partialTick, float[] out) {
        CosmicEyeEntity best = null;
        float strength = 0.0F;
        for (CosmicEyeEntity eye : ClientEyes.get()) {
            if (eye.position().distanceToSqr(cameraPos) > CosmicEyeEntity.NIGHT_RADIUS * CosmicEyeEntity.NIGHT_RADIUS) {
                continue;
            }
            float s = eye.skyStrength(partialTick);
            if (s > strength) {
                strength = s;
                best = eye;
            }
        }
        out[0] = strength;
        return best;
    }

    public static float strength(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (ClientEyes.get().isEmpty() || mc.gameRenderer == null) {
            return 0.0F;
        }
        float[] s = new float[1];
        strongest(mc.gameRenderer.getMainCamera().getPosition(), partialTick, s);
        return s[0];
    }

    public static Vec3 tintSky(Vec3 color, float partialTick) {
        float s = strength(partialTick);
        return s <= 0.0F ? color : color.lerp(LIT_SKY, s * 0.85);
    }

    public static Vec3 tintFog(Vec3 color, float partialTick) {
        float s = strength(partialTick);
        return s <= 0.0F ? color : color.lerp(LIT_FOG, s * 0.8);
    }

    public static void render(PoseStack poseStack, Camera camera, float partialTick) {
        if (ClientEyes.get().isEmpty()) {
            return;
        }
        float[] s = new float[1];
        CosmicEyeEntity eye = strongest(camera.getPosition(), partialTick, s);
        float strength = s[0];
        if (eye == null || strength <= 0.01F) {
            return;
        }
        float age = eye.getAge() + partialTick;
        Minecraft mc = Minecraft.getInstance();
        mc.getTextureManager().getTexture(STARS).setFilter(true, false);
        mc.getTextureManager().getTexture(GLOW).setFilter(true, false);

        RenderSystem.enableBlend();
        RenderSystem.blendFunc(com.mojang.blaze3d.platform.GlStateManager.SourceFactor.SRC_ALPHA,
                com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);

        // Star cube: a fixed layer and a slowly turning, twinkling one
        RenderSystem.setShaderTexture(0, STARS);
        starCube(poseStack.last().pose(), strength * 0.9F);
        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(age * 0.02F + 37.0F));
        poseStack.mulPose(Axis.XP.rotationDegrees(90.0F));
        starCube(poseStack.last().pose(), strength * (0.45F + 0.35F * Mth.sin(age * 0.11F)));
        poseStack.popPose();

        // Radial light behind the eye
        Vec3 dir = eye.renderAnchor(partialTick).subtract(camera.getPosition());
        if (dir.lengthSqr() > 1.0E-4) {
            RenderSystem.setShaderTexture(0, GLOW);
            Vec3 c = dir.normalize().scale(SKY_RADIUS * 0.9);
            Vector3f left = camera.getLeftVector();
            Vector3f up = camera.getUpVector();
            float size = 150.0F * (0.6F + 0.4F * strength) * (0.95F + 0.05F * Mth.sin(age * 0.2F));
            billboard(poseStack.last().pose(), c, left, up, size, 0.85F * strength);
        }

        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }

    private static void starCube(Matrix4f m, float alpha) {
        if (alpha <= 0.0F) {
            return;
        }
        float r = SKY_RADIUS;
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        float[][][] faces = {
                {{-r, -r, -r}, {r, -r, -r}, {r, r, -r}, {-r, r, -r}},
                {{r, -r, r}, {-r, -r, r}, {-r, r, r}, {r, r, r}},
                {{-r, -r, r}, {-r, -r, -r}, {-r, r, -r}, {-r, r, r}},
                {{r, -r, -r}, {r, -r, r}, {r, r, r}, {r, r, -r}},
                {{-r, r, -r}, {r, r, -r}, {r, r, r}, {-r, r, r}},
                {{-r, -r, r}, {r, -r, r}, {r, -r, -r}, {-r, -r, -r}},
        };
        float[][] uv = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
        for (float[][] face : faces) {
            for (int i = 0; i < 4; i++) {
                bb.vertex(m, face[i][0], face[i][1], face[i][2]).uv(uv[i][0], uv[i][1]).color(1.0F, 1.0F, 1.0F, alpha).endVertex();
            }
        }
        BufferUploader.drawWithShader(bb.end());
    }

    private static void billboard(Matrix4f m, Vec3 c, Vector3f left, Vector3f up, float size, float alpha) {
        float h = size / 2.0F;
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        corner(bb, m, c, left, up, -h, -h, 0, 1, alpha);
        corner(bb, m, c, left, up, h, -h, 1, 1, alpha);
        corner(bb, m, c, left, up, h, h, 1, 0, alpha);
        corner(bb, m, c, left, up, -h, h, 0, 0, alpha);
        BufferUploader.drawWithShader(bb.end());
    }

    private static void corner(BufferBuilder bb, Matrix4f m, Vec3 c, Vector3f left, Vector3f up,
                               float l, float u, float tu, float tv, float alpha) {
        bb.vertex(m, (float) (c.x + left.x() * l + up.x() * u), (float) (c.y + left.y() * l + up.y() * u),
                (float) (c.z + left.z() * l + up.z() * u)).uv(tu, tv).color(1.0F, 1.0F, 1.0F, alpha).endVertex();
    }
}
