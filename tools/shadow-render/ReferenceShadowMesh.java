package io.github.miguellopesdel.rangi.client;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
/** Frozen pre-optimization CPU path, used only as a geometry and benchmark reference. */
final class ReferenceShadowMesh {
    static void pass(BufferBuilder buffer, ClientArms.Frame frame, double width, float fade, boolean core) {
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        Matrix4f identity = new Matrix4f();
        for (ClientArms.SurfacePath t : frame.tubes) tube(buffer, identity, t, width, fade, core);
        for (ClientArms.Palm p : frame.palms) palm(buffer, identity, p, width, fade, core);
    }
    static void build(BufferBuilder buffer, ClientArms.Frame frame) {
        for (int p = 0; p < 3; p++) {
            pass(buffer, frame, p == 0 ? 1.9 : p == 1 ? 1.4 : 1, p == 0 ? .14F : p == 1 ? .3F : 1, p == 2);
            buffer.end().release();
        }
    }
    private static void colour(BufferBuilder bb, Matrix4f m, Vec3 p, Vec3 normal, float alpha, boolean core) {
        if (core) {
            double toward = Math.abs(normal.dot(p.normalize()));
            double rim = Math.pow(1 - toward, 5);
            float r = (float) (0.010 + 0.05 * rim), g = (float) (0.004 + 0.012 * rim), b = (float) (0.018 + 0.09 * rim);
            bb.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, alpha).endVertex();
        } else {
            // the haze thins toward its own edge, so it reads as smoke rather than an outline
            double facing = Math.abs(normal.dot(p.normalize()));
            float soft = (float) (alpha * facing * facing);
            bb.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(0.03F, 0.0F, 0.06F, soft).endVertex();
        }
    }

    private static void tube(BufferBuilder bb, Matrix4f m, ClientArms.SurfacePath t, double widen, float fade, boolean core) {
        Vec3[] pts = t.points();
        int n = pts.length, sides = t.sides();
        Vec3 first = pts[Math.min(1, n - 1)].subtract(pts[0]);
        Vec3 ref = Math.abs(first.normalize().y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        Vec3 right = first.cross(ref).normalize();
        Vec3[] prev = null, prevN = null;
        float prevA = 0;
        for (int i = 0; i < n; i++) {
            Vec3 tangent = pts[Math.min(n - 1, i + 1)].subtract(pts[Math.max(0, i - 1)]);
            if (tangent.lengthSqr() < 1e-12) tangent = first;
            tangent = tangent.normalize();
            // carried along the path, so the ring never flips where the arm turns upright
            right = right.subtract(tangent.scale(right.dot(tangent)));
            if (right.lengthSqr() < 1e-10) right = tangent.cross(ref);
            right = right.normalize();
            Vec3 up = right.cross(tangent).normalize();
            // the haze hugs a finger closely, or the fingers swell into one another
            double r = t.radius()[i] * (t.fine() ? 1 + (widen - 1) * 0.3 : widen);
            Vec3[] ring = new Vec3[sides], normals = new Vec3[sides];
            for (int k = 0; k < sides; k++) {
                double ang = k * Math.PI * 2 / sides;
                normals[k] = right.scale(Math.cos(ang)).add(up.scale(Math.sin(ang)));
                ring[k] = pts[i].add(normals[k].scale(r));
            }
            float a = t.alpha()[i] * fade;
            if (prev != null && (a > 0.002F || prevA > 0.002F)) {
                for (int k = 0; k < sides; k++) {
                    int k2 = (k + 1) % sides;
                    colour(bb, m, prev[k], prevN[k], prevA, core);
                    colour(bb, m, ring[k], normals[k], a, core);
                    colour(bb, m, ring[k2], normals[k2], a, core);
                    colour(bb, m, prev[k2], prevN[k2], prevA, core);
                }
            }
            prev = ring;
            prevN = normals;
            prevA = a;
        }
    }

    private static void palm(BufferBuilder bb, Matrix4f m, ClientArms.Palm p, double widen, float fade, boolean core) {
        int sides = 14, rings = 8;
        Vec3[] prev = null, prevN = null;
        float a = p.alpha() * fade;
        for (int j = 0; j <= rings; j++) {
            double lat = -Math.PI / 2 + Math.PI * j / rings;
            Vec3[] ring = new Vec3[sides], normals = new Vec3[sides];
            double edge = 1 + (widen - 1) * 0.3, flat = 1 + (widen - 1) * 0.15;
            for (int k = 0; k < sides; k++) {
                double lon = k * Math.PI * 2 / sides;
                // squarer than an egg: a flat palm with rounded edges
                double x = soft(Math.cos(lat)) * soft(Math.cos(lon)), y = soft(Math.cos(lat)) * soft(Math.sin(lon)), z = soft(Math.sin(lat));
                double taper = 0.72 + 0.28 * (z + 1) / 2; // narrow at the wrist, widest at the knuckles
                ring[k] = p.centre().add(p.across().scale(x * taper * edge)).add(p.thick().scale(y * flat)).add(p.along().scale(z * edge));
                normals[k] = p.across().normalize().scale(Math.cos(lat) * Math.cos(lon)).add(p.thick().normalize().scale(Math.cos(lat) * Math.sin(lon)))
                        .add(p.along().normalize().scale(Math.sin(lat))).normalize();
            }
            if (prev != null) {
                for (int k = 0; k < sides; k++) {
                    int k2 = (k + 1) % sides;
                    colour(bb, m, prev[k], prevN[k], a, core);
                    colour(bb, m, ring[k], normals[k], a, core);
                    colour(bb, m, ring[k2], normals[k2], a, core);
                    colour(bb, m, prev[k2], prevN[k2], a, core);
                }
            }
            prev = ring;
            prevN = normals;
        }
    }

    /** A cosine pulled toward ±1: rounds become rounded boxes. */
    private static double soft(double c) {
        return Math.signum(c) * Math.pow(Math.abs(c), 0.55);
    }

}
