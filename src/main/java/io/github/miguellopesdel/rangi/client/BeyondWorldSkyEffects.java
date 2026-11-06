package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.beyond.BeyondLook;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The sky of a world of the beyond: by day its own colour, its suns (one or two, of their own
 * hue) crossing it; as the light goes, the space it hangs in shows through, with every star,
 * cloud of gas and stranger thing that the space holds.
 */
public class BeyondWorldSkyEffects extends DimensionSpecialEffects {
    private static final float[] NIGHT = {0.01F, 0.008F, 0.02F};

    public BeyondWorldSkyEffects() {
        super(192.0F, true, SkyType.NORMAL, false, false);
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 fogColor, float brightness) {
        BeyondLook look = ClientBeyond.look(Minecraft.getInstance().level);
        Vec3 base = look == null ? fogColor : rgb(look.fog());
        float day = brightness * 0.94F + 0.06F;
        return new Vec3(base.x * day + NIGHT[0] * (1 - day), base.y * day + NIGHT[1] * (1 - day), base.z * day + NIGHT[2] * (1 - day));
    }

    @Override
    public boolean isFoggyAt(int x, int y) {
        return false;
    }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partialTick, PoseStack poseStack, Camera camera,
                             Matrix4f projectionMatrix, boolean isFoggy, Runnable setupFog) {
        BeyondLook look = ClientBeyond.look(level);
        if (look == null) return false;
        float time = ticks + partialTick;
        float angle = level.getTimeOfDay(partialTick) * Mth.TWO_PI;
        float day = Mth.clamp(Mth.cos(angle) * 2.0F + 0.5F, 0.0F, 1.0F);
        Matrix4f m = poseStack.last().pose();
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        Vec3 sky = rgb(look.sky());
        BeyondRenderer.backdrop(m, (float) sky.x * day + NIGHT[0] * (1 - day), (float) sky.y * day + NIGHT[1] * (1 - day),
                (float) sky.z * day + NIGHT[2] * (1 - day));
        // the space beyond the sky: faint by day, all of it by night
        float through = 1.0F - day * 0.88F;
        long seed = level.dimension().location().hashCode();
        BeyondRenderer.cullTo(projectionMatrix);
        try {
            for (int i = 0; i < HyperspaceSkyEffects.VIEWS.length; i++) {
                Vec3[] v = HyperspaceSkyEffects.VIEWS[i];
                BeyondRenderer.render(m, new BeyondRenderer.Frame(v[0], v[1], v[2], Vec3.ZERO, seed * 31 + 0x5EEDL * (i + 1)), time, through, i == 0, false);
            }
        } finally {
            BeyondRenderer.endCulling();
        }
        Vec3 sun = rgb(look.sun());
        for (int i = 0; i < look.suns(); i++) {
            // a second sun a little behind the first, off its path
            float a = angle + i * 0.45F;
            Vec3 dir = new Vec3(Mth.sin(a), Mth.cos(a), i * 0.25F);
            float up = Mth.clamp((float) dir.normalize().y * 6 + 0.6F, 0, 1);
            BeyondRenderer.sun(m, dir, look.sunSize() * (i == 0 ? 1 : 0.6F), (float) sun.x, (float) sun.y, (float) sun.z, up);
        }
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        return true;
    }

    private static Vec3 rgb(int c) {
        return new Vec3(((c >> 16) & 0xFF) / 255.0, ((c >> 8) & 0xFF) / 255.0, (c & 0xFF) / 255.0);
    }
}
