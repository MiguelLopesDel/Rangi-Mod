package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;

/**
 * Renderer-agnostic erase effect. The buffers an erased entity's renderer draws into are
 * wrapped: every vertex comes out darkened towards black (no red death overlay), and is also
 * copied, with the model's own UVs, into a cracks pass. Works for vanilla models and those of
 * any model library, since they all end up writing vertices here.
 *
 * <p>The cracks go to a private buffer that is drawn after the entity batches (they need the
 * body's depth to already be there), see {@link #flush()}.
 */
public final class EraseBuffers {
    private static final MultiBufferSource.BufferSource CRACK_SOURCE = MultiBufferSource.immediate(new BufferBuilder(4096));
    private static boolean pending;

    private EraseBuffers() {
    }

    public static MultiBufferSource wrap(MultiBufferSource base, float eraseTicks) {
        float brightness = ClientErase.bodyBrightness(eraseTicks);
        float crackAlpha = ClientErase.crackAlpha(eraseTicks);
        RenderType cracks = RenderType.entityTranslucentEmissive(ClientErase.cracks(eraseTicks));
        return renderType -> {
            VertexConsumer body = new Tinted(base.getBuffer(renderType), brightness);
            if (crackAlpha > 0.0F && renderType.format() == DefaultVertexFormat.NEW_ENTITY) {
                pending = true;
                return VertexMultiConsumer.create(body, new Cracks(CRACK_SOURCE.getBuffer(cracks), crackAlpha));
            }
            return body;
        };
    }

    /** Draws the cracks collected this frame (call after the entity batches are drawn). */
    public static void flush() {
        if (pending) {
            pending = false;
            CRACK_SOURCE.endBatch();
        }
    }

    /** Darkens colour and drops the hurt/death overlay. */
    private record Tinted(VertexConsumer delegate, float k) implements VertexConsumer {
        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            delegate.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            delegate.color((int) (r * k), (int) (g * k), (int) (b * k), a);
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            delegate.uv(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            delegate.overlayCoords(OverlayTexture.NO_OVERLAY);
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            delegate.uv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            delegate.normal(x, y, z);
            return this;
        }

        @Override
        public void endVertex() {
            delegate.endVertex();
        }

        @Override
        public void vertex(float x, float y, float z, float r, float g, float b, float a, float u, float v,
                           int overlay, int light, float nx, float ny, float nz) {
            delegate.vertex(x, y, z, r * k, g * k, b * k, a, u, v, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
            delegate.defaultColor((int) (r * k), (int) (g * k), (int) (b * k), a);
        }

        @Override
        public void unsetDefaultColor() {
            delegate.unsetDefaultColor();
        }
    }

    /** Copy of the geometry into the glowing cracks pass: full bright, white, fading in. */
    private record Cracks(VertexConsumer delegate, float alpha) implements VertexConsumer {
        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            delegate.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            delegate.color(255, 255, 255, (int) (alpha * 255.0F));
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            delegate.uv(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            delegate.overlayCoords(OverlayTexture.NO_OVERLAY);
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            delegate.uv2(LightTexture.FULL_BRIGHT);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            delegate.normal(x, y, z);
            return this;
        }

        @Override
        public void endVertex() {
            delegate.endVertex();
        }

        @Override
        public void vertex(float x, float y, float z, float r, float g, float b, float a, float u, float v,
                           int overlay, int light, float nx, float ny, float nz) {
            delegate.vertex(x, y, z, 1.0F, 1.0F, 1.0F, alpha, u, v, OverlayTexture.NO_OVERLAY, LightTexture.FULL_BRIGHT,
                    nx, ny, nz);
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
            delegate.defaultColor(255, 255, 255, (int) (alpha * 255.0F));
        }

        @Override
        public void unsetDefaultColor() {
            delegate.unsetDefaultColor();
        }
    }
}
