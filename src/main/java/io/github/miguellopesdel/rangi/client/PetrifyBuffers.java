package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;

/**
 * Renderer-agnostic stone, built like the erase effect: the buffers a body draws into are
 * wrapped, so this works for vanilla and any model library. Each vertex is
 * measured against the stone spheres (in camera space): its colour turns to stone-grey as it is
 * covered, and a copy of it goes to the petrified shader with the coverage as alpha.
 */
public final class PetrifyBuffers {
    private static final MultiBufferSource.BufferSource STONE_SOURCE = MultiBufferSource.immediate(new BufferBuilder(8192));
    private static boolean pending;

    private PetrifyBuffers() {
    }

    /**
     * @param spheres camera-relative stone spheres: x, y, z, radius per sphere
     */
    public static MultiBufferSource wrap(MultiBufferSource base, float[] spheres) {
        return renderType -> {
            Measure measure = new Measure(spheres);
            VertexConsumer body = new Body(base.getBuffer(renderType), measure);
            if (renderType.format() == DefaultVertexFormat.NEW_ENTITY) {
                pending = true;
                return VertexMultiConsumer.create(body, new Stone(STONE_SOURCE.getBuffer(PetrifyRenderTypes.PETRIFIED), measure));
            }
            return body;
        };
    }

    /** Draws the stone collected this frame, after the entity batches (it needs their depth). */
    public static void flush() {
        if (pending) {
            pending = false;
            STONE_SOURCE.endBatch();
        }
    }

    /** Coverage of the vertex being written, shared by the body and the stone copy. */
    private static final class Measure {
        final float[] spheres;
        float last;

        Measure(float[] spheres) {
            this.spheres = spheres;
        }

        float at(double x, double y, double z) {
            float best = 0;
            for (int i = 0; i + 3 < spheres.length; i += 4) {
                double dx = x - spheres[i], dy = y - spheres[i + 1], dz = z - spheres[i + 2];
                float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                // a soft 0.15-block rim, so the front reads as a gradient, not a cut
                float c = Mth.clamp((spheres[i + 3] - d) / 0.15F + 0.5F, 0, 1);
                if (c > best) {
                    best = c;
                }
            }
            last = best;
            return best;
        }
    }

    /** The body: colour fades to dull grey where covered; no hurt flash on stone. */
    private static final class Body implements VertexConsumer {
        private final VertexConsumer delegate;
        private final Measure measure;

        Body(VertexConsumer delegate, Measure measure) {
            this.delegate = delegate;
            this.measure = measure;
        }

        private int grey(int c, float k) {
            return (int) Mth.lerp(k, c, c * 0.25F + 30);
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            measure.at(x, y, z);
            delegate.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            float k = measure.last;
            delegate.color(grey(r, k), grey(g, k), grey(b, k), a);
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            delegate.uv(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            if (measure.last > 0.5F) {
                delegate.overlayCoords(OverlayTexture.NO_OVERLAY);
            } else {
                delegate.overlayCoords(u, v);
            }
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
            float k = measure.at(x, y, z);
            float s = Mth.lerp(k, 1.0F, 0.25F);
            float add = k * 30 / 255.0F;
            delegate.vertex(x, y, z, r * s + add, g * s + add, b * s + add, a, u, v,
                    k > 0.5F ? OverlayTexture.NO_OVERLAY : overlay, light, nx, ny, nz);
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
            delegate.defaultColor(r, g, b, a);
        }

        @Override
        public void unsetDefaultColor() {
            delegate.unsetDefaultColor();
        }
    }

    /** The copy for the petrified shader: model UVs onto the tiling stone, coverage as alpha. */
    private static final class Stone implements VertexConsumer {
        private final VertexConsumer delegate;
        private final Measure measure;

        Stone(VertexConsumer delegate, Measure measure) {
            this.delegate = delegate;
            this.measure = measure;
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            delegate.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            delegate.color(255, 255, 255, (int) (measure.last * 255));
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
            delegate.vertex(x, y, z, 1, 1, 1, measure.last, u, v, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
            delegate.defaultColor(r, g, b, a);
        }

        @Override
        public void unsetDefaultColor() {
            delegate.unsetDefaultColor();
        }
    }
}
