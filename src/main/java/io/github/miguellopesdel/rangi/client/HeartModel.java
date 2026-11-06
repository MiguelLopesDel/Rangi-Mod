package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Procedural 3D heart mesh: the classic parametric heart (the 2D heart curve swept with a
 * sin/cos profile for volume), built once as a quad grid with smooth per-vertex normals.
 * Unit sized: about 1 block wide, lobes up, tip down, front facing +Z.
 */
public final class HeartModel {
    private static final int U = 24;   // front -> back
    private static final int V = 48;   // around the outline
    private static final float SCALE = 1.0F / 32.0F;
    private static final float DEPTH = 0.75F;

    private static final float[][][] POS = new float[U + 1][V + 1][];
    private static final float[][][] NORMAL = new float[U + 1][V + 1][];

    static {
        for (int i = 0; i <= U; i++) {
            for (int j = 0; j <= V; j++) {
                POS[i][j] = point(Math.PI * i / U, 2.0 * Math.PI * j / V);
            }
        }
        for (int i = 0; i <= U; i++) {
            for (int j = 0; j <= V; j++) {
                NORMAL[i][j] = normal(i, j);
            }
        }
    }

    private HeartModel() {
    }

    private static float[] point(double u, double v) {
        double s = Math.sin(u);
        double x = s * (15 * Math.sin(v) - 4 * Math.sin(3 * v));
        double y = s * (15 * Math.cos(v) - 5 * Math.cos(2 * v) - 2 * Math.cos(3 * v) - Math.cos(4 * v));
        double z = 8 * Math.cos(u);
        return new float[]{(float) x * SCALE, (float) y * SCALE, (float) z * SCALE * DEPTH};
    }

    /** Smooth normal from neighbouring grid points, pointed away from the heart's centre. */
    private static float[] normal(int i, int j) {
        float[] a = POS[Math.min(i + 1, U)][j];
        float[] b = POS[Math.max(i - 1, 0)][j];
        float[] c = POS[i][(j + 1) % V];
        float[] d = POS[i][(j - 1 + V) % V];
        Vector3f du = new Vector3f(a[0] - b[0], a[1] - b[1], a[2] - b[2]);
        Vector3f dv = new Vector3f(c[0] - d[0], c[1] - d[1], c[2] - d[2]);
        Vector3f n = du.cross(dv);
        float[] p = POS[i][j];
        if (n.lengthSquared() < 1.0E-12F) {
            n.set(0, 0, p[2] >= 0 ? 1 : -1); // poles: front/back
        }
        n.normalize();
        if (n.x * p[0] + n.y * (p[1] - 0.05F) + n.z * p[2] < 0) {
            n.negate();
        }
        return new float[]{n.x, n.y, n.z};
    }

    /** Draws the heart into an entity-format buffer (NEW_ENTITY). */
    public static void render(PoseStack poseStack, VertexConsumer vc, int light, float r, float g, float b, float a) {
        Matrix4f m = poseStack.last().pose();
        Matrix3f n = poseStack.last().normal();
        for (int i = 0; i < U; i++) {
            for (int j = 0; j < V; j++) {
                vertex(vc, m, n, i, j, light, r, g, b, a);
                vertex(vc, m, n, i + 1, j, light, r, g, b, a);
                vertex(vc, m, n, i + 1, j + 1, light, r, g, b, a);
                vertex(vc, m, n, i, j + 1, light, r, g, b, a);
            }
        }
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n, int i, int j, int light,
                               float r, float g, float b, float a) {
        float[] p = POS[i][j];
        float[] q = NORMAL[i][j % V];
        vc.vertex(m, p[0], p[1], p[2]).color(r, g, b, a)
                .uv((float) j / V, (float) i / U)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                .normal(n, q[0], q[1], q[2]).endVertex();
    }

    /** Heartbeat squash and stretch (two quick beats, then a pause). */
    public static float[] beat(float ticks) {
        float phase = (ticks % 18.0F) / 18.0F;
        float pulse = (float) (Math.exp(-Math.pow((phase - 0.08) / 0.05, 2)) + 0.7 * Math.exp(-Math.pow((phase - 0.3) / 0.05, 2)));
        return new float[]{1.0F + 0.14F * pulse, 1.0F + 0.10F * pulse, 1.0F - 0.06F * pulse};
    }

    public static float clamp01(float v) {
        return Mth.clamp(v, 0.0F, 1.0F);
    }
}
