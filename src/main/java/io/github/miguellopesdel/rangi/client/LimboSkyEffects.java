package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The Limbo's sky: an endless void where star layers and light streaks drift upwards and
 * downwards at the same time, at different speeds, so you can never tell whether you are
 * falling or rising. No ground, no clouds, no sun.
 */
public class LimboSkyEffects extends DimensionSpecialEffects {
    private static final ResourceLocation STARS = Rangi.id("textures/entity/cosmic_sky_stars.png");
    private static final ResourceLocation STREAKS = Rangi.id("textures/environment/limbo_streaks.png");
    private static final float R = 100.0F;

    public LimboSkyEffects() {
        super(Float.NaN, false, SkyType.NONE, false, false);
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 fogColor, float brightness) {
        return fogColor.scale(0.35);
    }

    @Override
    public boolean isFoggyAt(int x, int y) {
        return false;
    }

    @Override
    public float[] getSunriseColor(float timeOfDay, float partialTicks) {
        return null;
    }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partialTick, PoseStack poseStack, Camera camera,
                             Matrix4f projectionMatrix, boolean isFoggy, Runnable setupFog) {
        float t = (ticks + partialTick) / 20.0F;
        Minecraft mc = Minecraft.getInstance();
        mc.getTextureManager().getTexture(STARS).setFilter(true, false);
        mc.getTextureManager().getTexture(STREAKS).setFilter(true, false);
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        Matrix4f m = poseStack.last().pose();

        RenderSystem.setShaderTexture(0, STARS);
        cube(m, 1.0F, t * 0.012F, 0.95F);        // drifting up, slowly
        cube(m, 2.0F, -t * 0.021F, 0.55F);       // drifting down, faster, finer
        RenderSystem.setShaderTexture(0, STREAKS);
        cube(m, 1.0F, t * 0.22F, 0.22F);         // streaks rushing up...
        cube(m, 1.5F, -t * 0.17F, 0.16F);        // ...and others rushing down

        RenderSystem.enableCull();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        return true;
    }

    /** Sky cube; side faces scroll vertically by {@code scroll} (texture units). */
    private static void cube(Matrix4f m, float tiles, float scroll, float alpha) {
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        float[][][] sides = {
                {{-R, -R, -R}, {R, -R, -R}, {R, R, -R}, {-R, R, -R}},
                {{R, -R, R}, {-R, -R, R}, {-R, R, R}, {R, R, R}},
                {{-R, -R, R}, {-R, -R, -R}, {-R, R, -R}, {-R, R, R}},
                {{R, -R, -R}, {R, -R, R}, {R, R, R}, {R, R, -R}},
        };
        for (float[][] f : sides) {
            quad(bb, m, f, tiles, scroll, alpha);
        }
        float[][] top = {{-R, R, -R}, {R, R, -R}, {R, R, R}, {-R, R, R}};
        float[][] bottom = {{-R, -R, R}, {R, -R, R}, {R, -R, -R}, {-R, -R, -R}};
        quad(bb, m, top, tiles, 0.0F, alpha * 0.6F);
        quad(bb, m, bottom, tiles, 0.0F, alpha * 0.6F);
        BufferUploader.drawWithShader(bb.end());
    }

    private static void quad(BufferBuilder bb, Matrix4f m, float[][] f, float tiles, float scroll, float alpha) {
        float[][] uv = {{0, tiles}, {tiles, tiles}, {tiles, 0}, {0, 0}};
        for (int i = 0; i < 4; i++) {
            bb.vertex(m, f[i][0], f[i][1], f[i][2]).uv(uv[i][0], uv[i][1] + scroll).color(1.0F, 1.0F, 1.0F, alpha).endVertex();
        }
    }
}
