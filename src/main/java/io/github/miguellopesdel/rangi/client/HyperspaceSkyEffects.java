package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The hyperversal space's sky: nothing but the beyond, in every direction. It is drawn as several
 * views of deep space around the camera, each with worlds and stranger things of its own, which
 * drift past as one travels through it.
 */
public class HyperspaceSkyEffects extends DimensionSpecialEffects {
    /** How far the far things shift for each block travelled. */
    private static final double DRIFT = 0.1;
    static final Vec3[][] VIEWS = {
            {new Vec3(1, 0, 0), new Vec3(0, 0, 1), new Vec3(0, 1, 0)},
            {new Vec3(-1, 0, 0), new Vec3(0, 0, -1), new Vec3(0, 1, 0)},
            {new Vec3(0, 0, 1), new Vec3(-1, 0, 0), new Vec3(0, 1, 0)},
            {new Vec3(0, 0, -1), new Vec3(1, 0, 0), new Vec3(0, 1, 0)},
            {new Vec3(0, 1, 0), new Vec3(1, 0, 0), new Vec3(0, 0, 1)},
            {new Vec3(0, -1, 0), new Vec3(1, 0, 0), new Vec3(0, 0, -1)}};

    public HyperspaceSkyEffects() {
        super(Float.NaN, false, SkyType.NONE, false, false);
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 fogColor, float brightness) {
        return new Vec3(0.01, 0.005, 0.02);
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
        float time = ticks + partialTick;
        Vec3 moved = camera.getPosition().scale(DRIFT);
        Matrix4f m = poseStack.last().pose();
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        // all around the camera, so most of it is behind or beside the view: skip that
        BeyondRenderer.cullTo(projectionMatrix);
        try {
            for (int i = 0; i < VIEWS.length; i++) {
                Vec3[] v = VIEWS[i];
                BeyondRenderer.render(m, new BeyondRenderer.Frame(v[0], v[1], v[2], moved, 0x5EEDL * (i + 1)), time, 1.0F, i == 0);
            }
            // and the places one can fly to, where they truly hang
            ClientBeyond.renderPlaces(m, camera.getPosition(), time);
            ClientBeyond.rememberView(m, projectionMatrix, camera.getPosition());
        } finally {
            BeyondRenderer.endCulling();
        }
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        return true;
    }

    @Override
    public boolean renderClouds(ClientLevel level, int ticks, float partialTick, PoseStack poseStack, double camX, double camY, double camZ,
                                Matrix4f projectionMatrix) {
        return true;
    }
}
