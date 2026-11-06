package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** An excluded entity, drawn as a flickering grey ghost of itself (any renderer). */
public final class GhostBuffers {
    private GhostBuffers() {
    }

    public static MultiBufferSource wrap(MultiBufferSource base, float time) {
        float k = 0.55F + 0.15F * (float) Math.sin(time * 0.7);
        return type -> new Ghost(base.getBuffer(type), k);
    }

    private record Ghost(VertexConsumer d, float k) implements VertexConsumer {
        private int grey(int r, int g, int b) {
            return (int) ((r * 0.3F + g * 0.59F + b * 0.11F) * k);
        }

        @Override public VertexConsumer vertex(double x, double y, double z) { d.vertex(x, y, z); return this; }
        @Override public VertexConsumer color(int r, int g, int b, int a) { int v = grey(r, g, b); d.color(v, v, (int) (v * 1.1F), a); return this; }
        @Override public VertexConsumer uv(float u, float v) { d.uv(u, v); return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { d.overlayCoords(OverlayTexture.NO_OVERLAY); return this; }
        @Override public VertexConsumer uv2(int u, int v) { d.uv2(u, v); return this; }
        @Override public VertexConsumer normal(float x, float y, float z) { d.normal(x, y, z); return this; }
        @Override public void endVertex() { d.endVertex(); }
        @Override public void vertex(float x, float y, float z, float r, float g, float b, float a, float u, float v,
                                     int overlay, int light, float nx, float ny, float nz) {
            float grey = (r * 0.3F + g * 0.59F + b * 0.11F) * k;
            d.vertex(x, y, z, grey, grey, Math.min(1, grey * 1.1F), a, u, v, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        }
        @Override public void defaultColor(int r, int g, int b, int a) { d.defaultColor(r, g, b, a); }
        @Override public void unsetDefaultColor() { d.unsetDefaultColor(); }
    }
}
