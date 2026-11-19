package io.github.miguellopesdel.rangi.client;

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
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class WorldHeartSkyEffects extends DimensionSpecialEffects {
    private static final Vec3 WHITE = new Vec3(1.0, 1.0, 1.0);
    private static final int PULSE_INTERVAL = 240;
    private static final int PULSE_DURATION = 84;
    private long moteTick;

    public WorldHeartSkyEffects() {
        super(Float.NaN, false, SkyType.NONE, false, false);
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 fogColor, float brightness) {
        return WHITE;
    }

    @Override
    public boolean isFoggyAt(int x, int y) {
        return false;
    }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partialTick, PoseStack poses, Camera camera,
                             Matrix4f projection, boolean foggy, Runnable setupFog) {
        float phase = (Math.floorMod(ticks, 2400) + partialTick) / 2400.0F;
        float breath = (float) Math.cos(phase * Math.PI * 2);
        Matrix4f matrix = poses.last().pose();
        FogRenderer.setupNoFog();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        try {
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            skyHalo(buffer, matrix, new Vec3(-54, 39, -84), 24 + breath, 1.0);
            skyHalo(buffer, matrix, new Vec3(84, 28, -45), 16 - breath, -0.6);
            skyHalo(buffer, matrix, new Vec3(34, 48, 89), 30 + breath, 0.3);
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            setupFog.run();
        }
        driftMotes(level, camera.getPosition());
        return true;
    }

    private static void skyHalo(BufferBuilder buffer, Matrix4f matrix, Vec3 center, double radius, double tilt) {
        Vec3 normal = center.normalize();
        Vec3 right = normal.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 up = right.cross(normal).normalize();
        Vec3 major = right.scale(Math.cos(tilt)).add(up.scale(Math.sin(tilt)));
        Vec3 minor = up.scale(Math.cos(tilt)).subtract(right.scale(Math.sin(tilt)));
        for (int ring = 0; ring < 3; ring++) {
            double r = radius + ring * 5;
            double width = ring == 0 ? 3.5 : 1.4;
            float alpha = ring == 0 ? 0.37F : 0.22F;
            for (int i = 0; i < 96; i++) {
                double a = i * Math.PI / 48;
                double b = (i + 1) * Math.PI / 48;
                Vec3 start = major.scale(Math.cos(a)).add(minor.scale(0.67 * Math.sin(a)));
                Vec3 end = major.scale(Math.cos(b)).add(minor.scale(0.67 * Math.sin(b)));
                haloVertex(buffer, matrix, center.add(start.scale(r - width)), 0);
                haloVertex(buffer, matrix, center.add(end.scale(r - width)), 0);
                haloVertex(buffer, matrix, center.add(end.scale(r)), alpha);
                haloVertex(buffer, matrix, center.add(start.scale(r)), alpha);
                haloVertex(buffer, matrix, center.add(start.scale(r)), alpha);
                haloVertex(buffer, matrix, center.add(end.scale(r)), alpha);
                haloVertex(buffer, matrix, center.add(end.scale(r + width)), 0);
                haloVertex(buffer, matrix, center.add(start.scale(r + width)), 0);
            }
        }
    }

    private static void haloVertex(BufferBuilder buffer, Matrix4f matrix, Vec3 position, float alpha) {
        buffer.vertex(matrix, (float) position.x, (float) position.y, (float) position.z)
                .color(0.79F, 0.76F, 0.91F, alpha).endVertex();
    }

    private void driftMotes(ClientLevel level, Vec3 camera) {
        long time = level.getGameTime();
        if (time % 8 != 0 || time == moteTick) return;
        moteTick = time;
        var random = level.random;
        double angle = random.nextDouble() * Math.PI * 2;
        double distance = 4 + random.nextDouble() * 12;
        double x = camera.x + Math.cos(angle) * distance;
        double y = camera.y + random.nextDouble() * 8 - 3;
        double z = camera.z + Math.sin(angle) * distance;
        level.addParticle(ParticleTypes.END_ROD, x, y, z, Math.sin(angle) * 0.012, 0.016, Math.cos(angle) * 0.012);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void fogColor(ViewportEvent.ComputeFogColor event) {
        if (!inWorldHeart()) return;
        double time = Minecraft.getInstance().level.getGameTime() % 480 + event.getPartialTick();
        float breath = (float) (0.5 - 0.5 * Math.cos(time * Math.PI / 240));
        event.setRed(0.984F + 0.016F * breath);
        event.setGreen(0.981F + 0.019F * breath);
        event.setBlue(1.0F);
    }

    public static void renderGlitch(GuiGraphics graphics, int width, int height, float partialTick) {
        if (!inWorldHeart()) return;
        long time = Minecraft.getInstance().level.getGameTime();
        float phase = Math.floorMod(time, PULSE_INTERVAL) + partialTick;
        if (phase >= PULSE_DURATION) return;

        float fade = (float) Math.sin(Math.PI * phase / PULSE_DURATION);
        float progress = phase / PULSE_DURATION;
        int glow = ((int) (fade * 22) << 24) | 0xFFF9F0;
        graphics.fillGradient(0, 0, width, height, glow, 0x00FFF9F0);

        int center = (int) ((1.15F - progress * 1.3F) * height);
        int spread = Math.max(1, height / 5);
        int peak = ((int) (fade * 37) << 24) | 0xFFFFFF;
        graphics.fillGradient(0, center - spread, width, center, 0x00FFFFFF, peak);
        graphics.fillGradient(0, center, width, center + spread, peak, 0x00FFFFFF);

        for (int i = 0; i < 3; i++) {
            int y = center + (i - 1) * Math.max(1, height / 20);
            int left = width * (1 + i * 2) / 12;
            int right = width * (9 + i) / 12;
            int alpha = (int) (fade * (i == 1 ? 50 : 27));
            graphics.fill(left, y, right, y + 1, (alpha << 24) | 0xFFFFFF);
        }
    }

    private static boolean inWorldHeart() {
        var level = Minecraft.getInstance().level;
        return level != null && level.dimension().location().equals(Rangi.id("world_heart"));
    }
}
