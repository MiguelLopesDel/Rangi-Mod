package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Hand-built figures drawn vertex by vertex: boxes split into one quad per skin pixel, lit by direction and height,
 * voxel solids, and the passes that draw solid and glowing geometry from one set of poses. Render thread only.
 */
public final class VoxelFigure {
    private VoxelFigure() {
    }

    /** Sets the frame lighting is measured in (the figure's own world-aligned frame) and how bright its surroundings are. */
    public static void light(Matrix4f figureRoot, int packedLight) {
        root = figureRoot;
        env = .5F + .5F * Math.max(LightTexture.block(packedLight), LightTexture.sky(packedLight)) / 15F;
    }

    /** A solid made of one-pixel cells, addressed from 0. */
    public interface Voxels {
        boolean at(int x, int y, int z);
    }

    /** A voxel's colour. */
    public interface VoxelTint {
        int at(int x, int y, int z);
    }

    /**
     * Draws solid geometry on the first pass and glowing geometry on the second, so both passes share one set of
     * poses. Solid boxes are split into one quad per skin pixel, lit by direction and height, with a little tonal grain.
     */
    public static final class Pass {
        public final VertexConsumer out;
        public final boolean glow;
        /** The mist pass: dark, translucent wisps that darken what is behind them (drawn after the glow). */
        public final boolean mist;
        /** The violet of the glow armour gives off while it forms (RGB). */
        public int glowTint = 0x7a3fd0;
        private int seed;

        public Pass(VertexConsumer out, boolean glow) {
            this(out, glow, false);
        }

        /** A mist pass counts as a glow pass for solid geometry (none is drawn), but draws only {@link #mist}. */
        public Pass(VertexConsumer out, boolean glow, boolean mist) {
            this.out = out;
            this.glow = glow || mist;
            this.mist = mist;
        }

        /** Whether this is the glow pass proper (not the mist). */
        public boolean lit() {
            return glow && !mist;
        }

        public void mist(PoseStack pose, double x, double y, double z, double w, double h, double d, int color) {
            if (mist) box(out, pose, x, y, z, w, h, d, color);
        }

        public void solid(PoseStack pose, double x, double y, double z, double w, double h, double d, int color) {
            grain(pose, x, y, z, w, h, d, color, .08F, ALL_FACES);
        }

        public void cloth(PoseStack pose, double x, double y, double z, double w, double h, double d, int color) {
            grain(pose, x, y, z, w, h, d, color, .05F, ALL_FACES);
        }

        public void hair(PoseStack pose, double x, double y, double z, double w, double h, double d, int color) {
            grain(pose, x, y, z, w, h, d, color, .12F, ALL_FACES);
        }

        public void grain(PoseStack pose, double x, double y, double z, double w, double h, double d, int color, float grain, int faces) {
            int s = seed++;
            if (!glow) texturedBox(out, pose, x, y, z, w, h, d, color, grain, s, faces);
        }

        public void light(PoseStack pose, double x, double y, double z, double w, double h, double d, int color) {
            if (lit()) box(out, pose, x, y, z, w, h, d, color);
        }

        /** How far her armour has manifested, 0 (veiled, plain clothes) to 1. */
        public float manifest = 1;

        public void reseed(int base) {
            seed = base;
        }

        /** Armour: grows from its own centre as she manifests, flaring violet while it forms. */
        public void armor(PoseStack pose, double x, double y, double z, double w, double h, double d, int color) {
            float k = manifest;
            if (k < .02F) {
                seed++;
                return;
            }
            grain(pose, x, y, z, w * k, h * k, d * k, color, .08F, ALL_FACES);
            if (lit() && k < 1) box(out, pose, x, y, z, w * k + .3, h * k + .3, d * k + .3, (int) (200 * Mth.sin(k * Mth.PI)) << 24 | glowTint);
        }

        public void armorLight(PoseStack pose, double x, double y, double z, double w, double h, double d, int color) {
            float k = manifest;
            if (lit() && k >= .02F) box(out, pose, x, y, z, w * k, h * k, d * k, color);
        }

        /** Draws the exposed faces of a voxel solid whose cell (0,0,0) is centred on (ox, oy, oz). */
        public void voxels(PoseStack pose, int nx, int ny, int nz, double ox, double oy, double oz, Voxels shape, VoxelTint tint, float grain) {
            int s = seed++;
            if (glow) return;
            for (int x = 0; x < nx; x++) {
                for (int y = 0; y < ny; y++) {
                    for (int z = 0; z < nz; z++) {
                        if (!shape.at(x, y, z)) continue;
                        int faces = (shape.at(x, y - 1, z) ? 0 : 1) | (shape.at(x, y + 1, z) ? 0 : 2)
                                | (shape.at(x, y, z - 1) ? 0 : 4) | (shape.at(x + 1, y, z) ? 0 : 8)
                                | (shape.at(x, y, z + 1) ? 0 : 16) | (shape.at(x - 1, y, z) ? 0 : 32);
                        if (faces != 0) texturedBox(out, pose, ox + x, oy + y, oz + z, 1, 1, 1, tint.at(x, y, z),
                                grain, s * 4099 + x * 961 + y * 31 + z, faces);
                    }
                }
            }
        }
    }

    public static final int ALL_FACES = 63;

    public static final int NO_FRONT = 47;

    /** Maps the current pose back to the entity's own world-aligned frame, for lighting by direction and height. */
    private static Matrix4f root = new Matrix4f();

    private static float env = 1;

    private static final Vector3f LIGHT_A = new Vector3f(.2F, 1, -.7F).normalize();

    private static final Vector3f LIGHT_B = new Vector3f(-.2F, 1, .7F).normalize();

    public static boolean sphere(int x, int y, int z, double radius, double centre) {
        double dx = x - centre, dy = y - centre, dz = z - centre;
        return x >= 0 && y >= 0 && z >= 0 && dx * dx + dy * dy + dz * dz <= radius * radius;
    }

    /** A box whose faces are split into one quad per pixel, lit by face direction and height, with tonal grain and a darker rim. */
    public static void texturedBox(VertexConsumer out, PoseStack pose, double x, double y, double z,
                                    double width, double height, double depth, int color, float grain, int seed, int faces) {
        double a = width / 2, b = height / 2, c = depth / 2;
        Vec3 p = new Vec3(x - a, y - b, z - c), q = p.add(width, 0, 0);
        Vec3 r = p.add(width, 0, depth), s = p.add(0, 0, depth);
        Vec3 u = p.add(0, height, 0), v = q.add(0, height, 0);
        Vec3 w = r.add(0, height, 0), t = s.add(0, height, 0);
        Matrix4f matrix = pose.last().pose();
        Matrix4f rel = new Matrix4f(root).mul(matrix);
        int base = seed * 7;
        if ((faces & 1) != 0) grid(out, matrix, rel, p, q, s, color, faceLight(rel, 0, -1, 0), grain, base);
        if ((faces & 2) != 0) grid(out, matrix, rel, u, t, v, color, faceLight(rel, 0, 1, 0), grain, base + 1);
        if ((faces & 4) != 0) grid(out, matrix, rel, p, u, q, color, faceLight(rel, 0, 0, -1), grain, base + 2);
        if ((faces & 8) != 0) grid(out, matrix, rel, q, v, r, color, faceLight(rel, 1, 0, 0), grain, base + 3);
        if ((faces & 16) != 0) grid(out, matrix, rel, r, w, s, color, faceLight(rel, 0, 0, 1), grain, base + 4);
        if ((faces & 32) != 0) grid(out, matrix, rel, s, t, p, color, faceLight(rel, -1, 0, 0), grain, base + 5);
    }

    /** Two fixed lights from above, the way vanilla lights its mobs, so turned and tilted parts shade correctly. */
    public static float faceLight(Matrix4f rel, float nx, float ny, float nz) {
        Vector3f normal = rel.transformDirection(new Vector3f(nx, ny, nz)).normalize();
        return Math.min(1, (Math.max(0, normal.dot(LIGHT_A)) + Math.max(0, normal.dot(LIGHT_B))) * .6F + .4F) * env;
    }

    public static void grid(VertexConsumer out, Matrix4f matrix, Matrix4f rel, Vec3 origin, Vec3 alongU, Vec3 alongV,
                             int color, float light, float grain, int seed) {
        Vec3 du = alongU.subtract(origin), dv = alongV.subtract(origin);
        int nu = Mth.clamp((int) Math.round(du.length()), 1, 24), nv = Mth.clamp((int) Math.round(dv.length()), 1, 24);
        Vec3 su = du.scale(1.0 / nu), sv = dv.scale(1.0 / nv);
        Vector3f centre = new Vector3f();
        for (int i = 0; i < nu; i++) {
            for (int j = 0; j < nv; j++) {
                Vec3 corner = origin.add(su.scale(i)).add(sv.scale(j));
                // Occlusion: the lower a cell sits on the figure, the less light reaches it.
                rel.transformPosition(centre.set(corner.x + (su.x + sv.x) / 2, corner.y + (su.y + sv.y) / 2, corner.z + (su.z + sv.z) / 2));
                double tone = light * (.7 + .3 * Mth.clamp(centre.y / 2.2F, 0, 1)) * (1 + grain * (hash(seed * 961 + i * 31 + j) * 2 - 1));
                if (nu > 2 && nv > 2 && (i == 0 || j == 0 || i == nu - 1 || j == nv - 1)) tone *= .88;
                quad(out, matrix, corner, corner.add(su), corner.add(su).add(sv), corner.add(sv), shade(color, tone));
            }
        }
    }

    public static float hash(int n) {
        n = (n ^ 61) ^ (n >>> 16);
        n *= 9;
        n ^= n >>> 4;
        n *= 0x27d4eb2d;
        n ^= n >>> 15;
        return (n & 0xffff) / 65536F;
    }

    /** A thin glowing segment drawn as two crossed quads. */
    public static void beam(VertexConsumer out, Matrix4f matrix, Vec3 a, Vec3 b, double width, int color) {
        Vec3 dir = b.subtract(a);
        Vec3 axis = Math.abs(dir.y) > .9 * dir.length() ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 side = dir.cross(axis).normalize().scale(width);
        Vec3 up = dir.cross(side).normalize().scale(width);
        quad(out, matrix, a.subtract(side), a.add(side), b.add(side), b.subtract(side), color);
        quad(out, matrix, a.subtract(up), a.add(up), b.add(up), b.subtract(up), color);
    }

    public static void faceVertex(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, float u, float v) {
        out.vertex(pose.pose(), x, y, z).color(255, 255, 255, 255).uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(pose.normal(), 0, 0, 1).endVertex();
    }

    public static void box(VertexConsumer out, PoseStack pose, double x, double y, double z,
                            double width, double height, double depth, int color) {
        box(out, pose, x, y, z, width, height, depth, color, true);
    }

    public static void box(VertexConsumer out, PoseStack pose, double x, double y, double z,
                            double width, double height, double depth, int color, boolean front) {
        double a = width / 2, b = height / 2, c = depth / 2;
        Vec3 p = new Vec3(x - a, y - b, z - c), q = p.add(width, 0, 0);
        Vec3 r = p.add(width, 0, depth), s = p.add(0, 0, depth);
        Vec3 u = p.add(0, height, 0), v = q.add(0, height, 0);
        Vec3 w = r.add(0, height, 0), t = s.add(0, height, 0);
        Matrix4f matrix = pose.last().pose();
        quad(out, matrix, p, q, r, s, shade(color, .72));
        quad(out, matrix, u, t, w, v, color);
        quad(out, matrix, p, u, v, q, shade(color, .80));
        quad(out, matrix, q, v, w, r, shade(color, .88));
        if (front) quad(out, matrix, r, w, t, s, shade(color, .96));
        quad(out, matrix, s, t, u, p, shade(color, .85));
    }

    public static int shade(int color, double brightness) {
        return color & 0xff000000 | Math.min(255, (int) ((color >>> 16 & 255) * brightness)) << 16
                | Math.min(255, (int) ((color >>> 8 & 255) * brightness)) << 8 | Math.min(255, (int) ((color & 255) * brightness));
    }

    public static void quad(VertexConsumer out, Matrix4f matrix, Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color) {
        vertex(out, matrix, a, color);
        vertex(out, matrix, b, color);
        vertex(out, matrix, c, color);
        vertex(out, matrix, d, color);
    }

    public static void vertex(VertexConsumer out, Matrix4f matrix, Vec3 point, int color) {
        out.vertex(matrix, (float) point.x, (float) point.y, (float) point.z)
                .color(color >>> 16 & 255, color >>> 8 & 255, color & 255, color >>> 24).endVertex();
    }
}
