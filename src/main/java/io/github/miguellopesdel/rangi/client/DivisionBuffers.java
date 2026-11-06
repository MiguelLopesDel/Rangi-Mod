package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A divided body, drawn in pieces by any renderer: every quad of the model is given to the piece
 * its middle falls in (legs, torso, head, by height on the body) and moved with that piece.
 * Vertices arrive in view space; the render pose's inverse takes them back to the body's frame.
 */
public final class DivisionBuffers {
    private DivisionBuffers() {
    }

    /**
     * @param view    the render pose at the dispatcher (holds the camera rotation)
     * @param origin  the body's feet, camera-relative
     * @param height  the body's height
     * @param offsets world-axis offset of each piece: legs, torso, head
     */
    public static MultiBufferSource wrap(MultiBufferSource base, Matrix4f view, Vector3f origin, float height, Vector3f[] offsets) {
        Matrix4f inverse = new Matrix4f(view).invert();
        Vector3f[] viewOffsets = new Vector3f[offsets.length];
        for (int i = 0; i < offsets.length; i++) {
            viewOffsets[i] = view.transformDirection(new Vector3f(offsets[i]));
        }
        return type -> type.mode() == VertexFormat.Mode.QUADS
                ? new Split(base.getBuffer(type), inverse, origin, height, viewOffsets)
                : base.getBuffer(type);
    }

    private static final class Split implements VertexConsumer {
        private final VertexConsumer d;
        private final Matrix4f inverse;
        private final Vector3f origin;
        private final float height;
        private final Vector3f[] offsets;
        // the quad being collected: x y z r g b a u v overlay light nx ny nz per vertex
        private final float[][] quad = new float[4][14];
        private int count;
        private final float[] cur = new float[14];
        private int r = 255, g = 255, b = 255, a = 255;
        private boolean defaultColor;

        Split(VertexConsumer d, Matrix4f inverse, Vector3f origin, float height, Vector3f[] offsets) {
            this.d = d;
            this.inverse = inverse;
            this.origin = origin;
            this.height = height;
            this.offsets = offsets;
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            cur[0] = (float) x;
            cur[1] = (float) y;
            cur[2] = (float) z;
            if (defaultColor) {
                cur[3] = r / 255F; cur[4] = g / 255F; cur[5] = b / 255F; cur[6] = a / 255F;
            }
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            cur[3] = r / 255F; cur[4] = g / 255F; cur[5] = b / 255F; cur[6] = a / 255F;
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            cur[7] = u;
            cur[8] = v;
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            cur[9] = Float.intBitsToFloat(u & 0xFFFF | v << 16);
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            cur[10] = Float.intBitsToFloat(u & 0xFFFF | v << 16);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            cur[11] = x; cur[12] = y; cur[13] = z;
            return this;
        }

        @Override
        public void endVertex() {
            System.arraycopy(cur, 0, quad[count], 0, 14);
            if (++count == 4) {
                flush();
            }
        }

        @Override
        public void vertex(float x, float y, float z, float red, float green, float blue, float alpha, float u, float v,
                           int overlay, int light, float nx, float ny, float nz) {
            float[] q = quad[count];
            q[0] = x; q[1] = y; q[2] = z; q[3] = red; q[4] = green; q[5] = blue; q[6] = alpha; q[7] = u; q[8] = v;
            q[9] = Float.intBitsToFloat(overlay); q[10] = Float.intBitsToFloat(light); q[11] = nx; q[12] = ny; q[13] = nz;
            if (++count == 4) {
                flush();
            }
        }

        /** The whole quad goes with the piece its middle belongs to. */
        private void flush() {
            count = 0;
            float cx = 0, cy = 0, cz = 0;
            for (float[] q : quad) {
                cx += q[0] / 4; cy += q[1] / 4; cz += q[2] / 4;
            }
            Vector3f body = inverse.transformPosition(new Vector3f(cx, cy, cz)).sub(origin);
            float h = body.y / Math.max(0.1F, height);
            int piece = h >= 0.78F ? 0 : h < 0.42F ? (body.x < 0 ? 4 : 5)
                    : Math.abs(body.x) > height * .15F ? (body.x < 0 ? 2 : 3) : 1;
            Vector3f o = offsets[piece];
            for (float[] q : quad) {
                d.vertex(q[0] + o.x, q[1] + o.y, q[2] + o.z, q[3], q[4], q[5], q[6], q[7], q[8],
                        Float.floatToRawIntBits(q[9]), Float.floatToRawIntBits(q[10]), q[11], q[12], q[13]);
            }
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
            this.r = r; this.g = g; this.b = b; this.a = a;
            defaultColor = true;
        }

        @Override
        public void unsetDefaultColor() {
            defaultColor = false;
        }
    }
}
