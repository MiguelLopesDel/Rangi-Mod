package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas;
import io.github.miguellopesdel.rangi.client.BeyondTextures.Kind;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Deep space as seen through the rift, drawn around the camera (sky space: the camera sits at the
 * origin) inside the rift's stencil. Everything is fixed in the directions around where the rift
 * was first seen, and shifts a little with the viewer's movement by its depth, so the tear reads
 * as a hole onto something far away. Worlds are lit spheres turning on their axes, with atmospheres,
 * clouds and rings; a black hole and its disc; an eyeball the size of a moon; thousands of stars,
 * nebulae, galaxies, streams of stars passing and comets.
 */
final class BeyondRenderer {
    private static final int LAT = 28, LON = 56;
    /** The unit sphere: positions (also normals) and texture coordinates, shared by every world. */
    private static final float[][] SPHERE_P = new float[(LAT + 1) * (LON + 1)][];
    private static final float[][] SPHERE_UV = new float[(LAT + 1) * (LON + 1)][];

    static {
        for (int j = 0; j <= LAT; j++) {
            double lat = (j / (double) LAT - 0.5) * Math.PI;
            for (int i = 0; i <= LON; i++) {
                double lon = i / (double) LON * Math.PI * 2;
                SPHERE_P[j * (LON + 1) + i] = new float[]{(float) (Math.cos(lat) * Math.cos(lon)), (float) Math.sin(lat), (float) (Math.cos(lat) * Math.sin(lon))};
                SPHERE_UV[j * (LON + 1) + i] = new float[]{i / (float) LON, j / (float) LAT};
            }
        }
    }

    /**
     * The projection's horizontal and vertical scale while a whole sky is drawn, so what lies
     * outside the view can be skipped; zero when the beyond is seen through a tear (whose window
     * is small, and whose things are all near the middle of it), and nothing is skipped.
     */
    private static float viewX, viewY;
    /** Drawn without skipping, the scale a world's size on screen is judged by. */
    private static final float DEFAULT_VIEW = 1.5F;

    private BeyondRenderer() {
    }

    /** Skip what lies outside a view with this projection, until {@link #endCulling()}. */
    static void cullTo(Matrix4f projection) {
        viewX = Math.abs(projection.m00());
        viewY = Math.abs(projection.m11());
    }

    static void endCulling() {
        viewX = 0;
        viewY = 0;
    }

    /**
     * Whether a sphere around c (sky space, drawn with m) can be on screen: in front of the
     * camera and within the four sides of the view.
     */
    private static boolean seen(Matrix4f m, Vec3 c, float radius) {
        if (viewX == 0) return true;
        Vector3f v = m.transformPosition((float) c.x, (float) c.y, (float) c.z, new Vector3f());
        float r = radius * 1.1F + 0.5F;
        if (v.z > r) return false; // behind
        if ((viewX * Math.abs(v.x) + v.z) / Mth.sqrt(viewX * viewX + 1) > r) return false;
        return (viewY * Math.abs(v.y) + v.z) / Mth.sqrt(viewY * viewY + 1) <= r;
    }

    /**
     * How coarse a world's mesh may be: every step-th line of latitude and longitude. A world a
     * few pixels across needs a handful of faces, not thousands.
     */
    private static int stride(Body b) {
        float onScreen = b.radius() / (float) Math.max(1.0E-3, b.centre().length()) * (viewY == 0 ? DEFAULT_VIEW : viewY);
        if (onScreen > 0.3F) return 1;
        if (onScreen > 0.12F) return 2;
        if (onScreen > 0.05F) return 4;
        return 7;
    }

    /** The frame the beyond is fixed in: d toward the rift as first seen, r and s across it. */
    record Frame(Vec3 d, Vec3 r, Vec3 s, Vec3 moved, long seed) {
        Vec3 place(float u, float v, float radius, float depth) {
            return d.add(r.scale(u)).add(s.scale(v)).normalize().scale(radius).subtract(moved.scale(depth));
        }
    }

    private enum World { TERRA, GAS, ICE, LAVA, MOON, MARS, RINGED, EYE, HOLE }

    private record Body(World kind, Vec3 centre, float radius, Quaternionf turn, float[] air, float airStrength) { }

    static void render(Matrix4f m, Frame f, float time, float o) {
        render(m, f, time, o, true);
    }

    /**
     * One view of deep space. With {@code whole} it also lays the dark backdrop and the star field
     * all around (which a sky drawn from several views needs only once).
     */
    static void render(Matrix4f m, Frame f, float time, float o, boolean whole) {
        render(m, f, time, o, whole, whole);
    }

    /** As above; without dark, the backdrop is left to the caller (a sky that has a colour of its own). */
    static void render(Matrix4f m, Frame f, float time, float o, boolean whole, boolean dark) {
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        if (dark) {
            // the dark of space, hiding whatever sky is behind
            normal();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            box(bb, m, 95, 0.006F, 0.004F, 0.016F);
            BufferUploader.drawWithShader(bb.end());
        }
        if (!BeyondTextures.ready()) return; // still being painted: only the dark for now
        Vector3f light = f.r().scale(0.75).add(f.s().scale(0.35)).subtract(f.d().scale(0.45)).normalize().toVector3f();

        additive();
        nebulae(m, f, time, o);
        galaxies(m, f, time, o);
        if (whole) stars(m, f, time, o);
        flows(m, f, time, o);
        oddities(m, f, time, o);

        List<Body> bodies = bodies(f, time);
        bodies.sort(Comparator.comparingDouble((Body b) -> -b.centre().length())); // far first: nothing else hides them
        for (Body b : bodies) {
            // rings and discs reach well past the world itself
            float reach = b.radius() * (b.kind() == World.HOLE ? 4.5F : b.kind() == World.RINGED ? 2.6F : 1.7F);
            if (seen(m, b.centre(), reach)) body(m, b, light, time, o);
        }
        normal();
    }

    // ------------------------------------------------------------------ what is out there

    private static List<Body> bodies(Frame f, float time) {
        List<Body> out = new ArrayList<>();
        float t = time * 0.02F;
        out.add(new Body(World.GAS, f.place(-0.62F, 0.12F, 80, 0.04F), 17, spin(0.15F, t * 0.6F), new float[]{0.7F, 1.0F, 0.4F}, 0.5F));
        out.add(new Body(World.RINGED, f.place(0.55F, -0.16F, 76, 0.07F), 7.5F, spin(0.45F, t * 0.8F), new float[]{1.0F, 0.5F, 0.4F}, 0.35F));
        Vec3 terra = f.place(0.06F, 0.2F, 68, 0.1F);
        out.add(new Body(World.TERRA, terra, 5.5F, spin(0.4F, t), new float[]{0.4F, 1.0F, 0.8F}, 0.9F));
        // its moon, going round it
        float orbit = time * 0.004F;
        Vec3 moon = terra.add(f.r().scale(Mth.cos(orbit) * 11)).add(f.d().scale(Mth.sin(orbit) * 11)).add(f.s().scale(Mth.sin(orbit) * 2));
        out.add(new Body(World.MOON, moon, 1.5F, spin(0.1F, t * 0.3F), null, 0));
        out.add(new Body(World.LAVA, f.place(-0.24F, -0.26F, 71, 0.09F), 3.6F, spin(0.2F, t * 1.4F), new float[]{0.3F, 0.6F, 1.0F}, 0.45F));
        out.add(new Body(World.ICE, f.place(0.95F, 0.24F, 82, 0.05F), 6.2F, spin(0.6F, t * 0.7F), new float[]{0.75F, 0.6F, 1.0F}, 0.7F));
        out.add(new Body(World.MARS, f.place(-0.98F, -0.18F, 74, 0.08F), 3.2F, spin(0.3F, t * 0.9F), new float[]{1.0F, 0.35F, 0.35F}, 0.35F));
        out.add(new Body(World.MOON, f.place(0.3F, 0.02F, 64, 0.12F), 2.3F, spin(0.05F, t * 0.2F), null, 0));
        out.add(new Body(World.HOLE, f.place(-0.06F, -0.04F, 84, 0.04F), 2.8F, spin(0.3F, 0), null, 0));
        out.add(new Body(World.EYE, f.place(0.8F, -0.3F, 70, 0.1F), 4.6F, gaze(f, f.place(0.8F, -0.3F, 70, 0.1F), time), null, 0));
        // small worlds far off, scattered
        RandomSource r = RandomSource.create(f.seed() ^ 0x77L);
        World[] small = {World.MOON, World.MARS, World.ICE, World.GAS, World.LAVA, World.TERRA};
        for (int i = 0; i < 9; i++) {
            World k = small[r.nextInt(small.length)];
            out.add(new Body(k, f.place((r.nextFloat() - 0.5F) * 2.6F, (r.nextFloat() - 0.5F) * 0.9F, 88, 0.02F), 0.5F + r.nextFloat() * 1.0F,
                    spin(r.nextFloat(), t * (0.5F + r.nextFloat())), null, 0));
        }
        return out;
    }

    private static Quaternionf spin(float tilt, float angle) {
        return new Quaternionf().rotateZ(tilt).rotateY(angle);
    }

    /** The eye turns to look about, and every so often it stares straight at whoever is looking in. */
    private static Quaternionf gaze(Frame f, Vec3 centre, float time) {
        Vec3 toViewer = centre.scale(-1).normalize();
        boolean stare = (time % 420F) > 300F;
        Vec3 look = stare ? toViewer : toViewer.add(f.r().scale(0.7 * Mth.sin(time * 0.011F))).add(f.s().scale(0.35 * Mth.cos(time * 0.017F))).normalize();
        return new Quaternionf().rotationTo(1, 0, 0, (float) look.x, (float) look.y, (float) look.z);
    }

    // ------------------------------------------------------------------ the places of the space

    /** How far away a place is drawn: nearer than the far plane, among the near things. */
    private static final float PLACE_SKY = 60;
    /** The places are all lit from the same side of the space. */
    private static final Vector3f PLACE_LIGHT = new Vector3f(0.6F, 0.35F, -0.72F).normalize();

    /**
     * A place of the space, rel away from the camera, drawn at its true size for that distance.
     * Since the sky has no depth, a picture scaled toward the camera looks just the same, so
     * each is drawn nearer, scaled down to match, and stays inside the far plane however far it is.
     */
    static void place(Matrix4f m, BeyondAtlas.Place p, Vec3 rel, float time) {
        double dist = rel.length();
        if (dist < 1) return;
        RandomSource r = RandomSource.create(p.seed());
        float tilt = (r.nextFloat() - 0.5F) * 1.2F, rate = 0.2F + r.nextFloat() * 0.8F;
        Frame f = placeFrame(p);
        if (p.kind().ordinal() <= BeyondAtlas.Kind.HOLE.ordinal()) {
            // a world, drawn as a body at its scaled distance
            float k = (float) (PLACE_SKY / dist);
            Vec3 c = rel.scale(k);
            float radius = p.radius() * k;
            World kind = World.valueOf(p.kind().name());
            Quaternionf turn = kind == World.EYE ? gaze(f, c, time) : spin(tilt, time * 0.02F * rate);
            float[] air = switch (kind) {
                case TERRA -> new float[]{0.4F, 1.0F, 0.8F};
                case GAS -> new float[]{0.7F, 1.0F, 0.4F};
                case ICE -> new float[]{0.75F, 0.6F, 1.0F};
                case LAVA -> new float[]{0.3F, 0.6F, 1.0F};
                case MARS -> new float[]{1.0F, 0.35F, 0.35F};
                case RINGED -> new float[]{1.0F, 0.5F, 0.4F};
                default -> null;
            };
            Body b = new Body(kind, c, radius, turn, air, air == null ? 0 : 0.6F);
            float reach = radius * (kind == World.HOLE ? 4.5F : kind == World.RINGED ? 2.6F : 1.7F);
            if (seen(m, c, reach)) body(m, b, PLACE_LIGHT, time, 1.0F);
            normal();
            return;
        }
        // the strange ones are drawn at their own size: shift them so they look as large as they are
        float nominal = switch (p.kind()) {
            case TESSERACT -> 9;
            case TREE -> 22;
            case CHAINS -> 16;
            case SKELETON -> 23;
            default -> 8;
        };
        Vec3 c = rel.scale(nominal / p.radius());
        double far = c.length();
        Matrix4f mm = far > PLACE_SKY ? new Matrix4f(m).scale((float) (PLACE_SKY / far)) : m;
        if (!seen(mm, c, nominal * 1.6F)) return;
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        switch (p.kind()) {
            case TESSERACT -> {
                additive();
                bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                tesseract(bb, mm, f, c, 6.5F, time, 1.0F);
                BufferUploader.drawWithShader(bb.end());
            }
            case TREE -> {
                additive();
                bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                tree(bb, mm, f, c.subtract(f.s().scale(13)), 26, time, 1.0F);
                BufferUploader.drawWithShader(bb.end());
            }
            case CHAINS -> {
                normal();
                bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                chains(bb, mm, f, c.subtract(f.r().scale(16)).subtract(f.s().scale(4)), time, 1.0F);
                BufferUploader.drawWithShader(bb.end());
            }
            case SKELETON -> {
                normal();
                bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                skeleton(bb, mm, f, c, time, 1.0F);
                BufferUploader.drawWithShader(bb.end());
            }
            default -> {
                normal();
                bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                ruinsSolid(bb, mm, f, c, time, 1.0F);
                BufferUploader.drawWithShader(bb.end());
                additive();
                bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                ruinsLights(bb, mm, f, c, time, 1.0F);
                BufferUploader.drawWithShader(bb.end());
            }
        }
        normal();
    }

    /** A place's own fixed bearings in the space, so it keeps its shape as one flies around it. */
    private static Frame placeFrame(BeyondAtlas.Place p) {
        double a = (p.seed() >>> 40) / (double) (1L << 24) * Math.PI * 2;
        Vec3 r = new Vec3(Math.cos(a), 0, Math.sin(a)), s = new Vec3(0, 1, 0);
        return new Frame(r.cross(s), r, s, Vec3.ZERO, p.seed());
    }

    /** A plain colour all around, behind everything else of a sky. */
    static void backdrop(Matrix4f m, float r, float g, float b) {
        normal();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        box(bb, m, 95, r, g, b);
        BufferUploader.drawWithShader(bb.end());
    }

    /** A sun in that direction: its disc, and the glare around it. */
    static void sun(Matrix4f m, Vec3 dir, float size, float r, float g, float b, float a) {
        if (a <= 0) return;
        additive();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        Vec3 c = dir.normalize().scale(90);
        filled(bb, m, c, size * 0.5F, r, g, b, a);
        halo(bb, m, c, size * 1.6F, r, g, b, a * 0.5F);
        halo(bb, m, c, size * 4.0F, r, g, b, a * 0.15F);
        BufferUploader.drawWithShader(bb.end());
        normal();
    }

    // ------------------------------------------------------------------ worlds

    private static void body(Matrix4f m, Body b, Vector3f light, float time, float o) {
        switch (b.kind()) {
            case HOLE -> blackHole(m, b, time, o);
            case RINGED -> {
                ring(m, b, light, true, o);
                sphere(m, b, Kind.RINGED, light, 0.04F, o);
                atmosphere(m, b, light, o);
                ring(m, b, light, false, o);
            }
            case TERRA -> {
                sphere(m, b, Kind.TERRA, light, 0.03F, o);
                Body clouds = new Body(b.kind(), b.centre(), b.radius() * 1.012F, new Quaternionf(b.turn()).rotateY(time * 0.004F), b.air(), b.airStrength());
                blend();
                sphere(m, clouds, Kind.CLOUDS, light, 0.02F, o);
                atmosphere(m, b, light, o);
            }
            case LAVA -> {
                sphere(m, b, Kind.LAVA, light, 0.05F, o);
                additive();
                sphere(m, b, Kind.LAVA_GLOW, null, 1.0F, o * (0.8F + 0.2F * Mth.sin(time * 0.08F)));
                atmosphere(m, b, light, o);
            }
            case EYE -> {
                sphere(m, b, Kind.EYE, light, 0.35F, o);
                RenderSystem.setShader(GameRenderer::getPositionColorShader);
                additive();
                BufferBuilder bb = Tesselator.getInstance().getBuilder();
                bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                halo(bb, m, b.centre(), b.radius() * 1.6F, 0.9F, 0.12F, 0.18F, 0.22F * o);
                BufferUploader.drawWithShader(bb.end());
            }
            default -> {
                Kind tex = switch (b.kind()) {
                    case GAS -> Kind.GAS;
                    case ICE -> Kind.ICE;
                    case MARS -> Kind.MARS;
                    default -> Kind.MOON;
                };
                sphere(m, b, tex, light, 0.03F, o);
                if (b.air() != null) atmosphere(m, b, light, o);
            }
        }
    }

    /**
     * A textured sphere lit by the far sun, only its faces turned toward the viewer (the sky has no
     * depth test, so the far side would show through). A null light draws it unlit, as a glow.
     */
    private static void sphere(Matrix4f m, Body b, Kind kind, Vector3f light, float ambient, float alpha) {
        ResourceLocation tex = BeyondTextures.get(kind);
        if (tex == null) return;
        if (light != null && kind != Kind.CLOUDS) normal();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, tex);
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        int s = stride(b);
        // the turned unit sphere, only at the lines this mesh uses
        Vector3f[] n = new Vector3f[SPHERE_P.length];
        float[] l = new float[SPHERE_P.length];
        for (int j = 0; j <= LAT; j += s) {
            for (int i = 0; i <= LON; i += s) {
                int k = j * (LON + 1) + i;
                n[k] = b.turn().transform(new Vector3f(SPHERE_P[k][0], SPHERE_P[k][1], SPHERE_P[k][2]));
                l[k] = light == null ? 1.0F : lit(n[k], light, ambient);
            }
        }
        float cx = (float) b.centre().x, cy = (float) b.centre().y, cz = (float) b.centre().z, r = b.radius();
        Vector3f mid = new Vector3f();
        for (int j = 0; j < LAT; j += s) {
            for (int i = 0; i < LON; i += s) {
                int a = j * (LON + 1) + i, bI = a + s, d = a + s * (LON + 1), c = d + s;
                mid.set(n[a]).add(n[c]).normalize();
                // seen from the origin: skip the faces turned away
                if (mid.x * (cx + mid.x * r) + mid.y * (cy + mid.y * r) + mid.z * (cz + mid.z * r) > 0) continue;
                vertex(bb, m, n, l, a, cx, cy, cz, r, alpha);
                vertex(bb, m, n, l, bI, cx, cy, cz, r, alpha);
                vertex(bb, m, n, l, c, cx, cy, cz, r, alpha);
                vertex(bb, m, n, l, d, cx, cy, cz, r, alpha);
            }
        }
        BufferUploader.drawWithShader(bb.end());
    }

    private static void vertex(BufferBuilder bb, Matrix4f m, Vector3f[] n, float[] l, int v, float cx, float cy, float cz, float r, float alpha) {
        bb.vertex(m, cx + n[v].x * r, cy + n[v].y * r, cz + n[v].z * r).uv(SPHERE_UV[v][0], SPHERE_UV[v][1]).color(l[v], l[v], l[v], alpha).endVertex();
    }

    /** Light on a surface: a soft terminator between the day side and the night side. */
    private static float lit(Vector3f normal, Vector3f light, float ambient) {
        float d = normal.dot(light);
        float day = (float) Mth.clamp(d * 1.3 + 0.12, 0.0, 1.0);
        return ambient + (1 - ambient) * day;
    }

    /** The thin air around a world: brightest at its rim, on the sunlit side. */
    private static void atmosphere(Matrix4f m, Body b, Vector3f light, float o) {
        if (b.air() == null) return;
        additive();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float r = b.radius() * 1.07F;
        Vec3 c = b.centre();
        int s = stride(b);
        int[] q = new int[4];
        for (int j = 0; j < LAT; j += s) {
            for (int i = 0; i < LON; i += s) {
                int a = j * (LON + 1) + i;
                q[0] = a;
                q[1] = a + s;
                q[2] = a + s * (LON + 1) + s;
                q[3] = a + s * (LON + 1);
                float[] mid = SPHERE_P[a];
                if (mid[0] * (c.x + mid[0] * r) + mid[1] * (c.y + mid[1] * r) + mid[2] * (c.z + mid[2] * r) > 0) continue;
                for (int v : q) {
                    float[] p = SPHERE_P[v];
                    double px = c.x + p[0] * r, py = c.y + p[1] * r, pz = c.z + p[2] * r;
                    double len = Math.sqrt(px * px + py * py + pz * pz);
                    float facing = (float) -((p[0] * px + p[1] * py + p[2] * pz) / len);
                    float rim = (float) Math.pow(Mth.clamp(1 - facing, 0, 1), 3.2);
                    float sun = Mth.clamp(p[0] * light.x + p[1] * light.y + p[2] * light.z + 0.35F, 0, 1);
                    float a2 = rim * sun * b.airStrength() * o;
                    bb.vertex(m, (float) px, (float) py, (float) pz).color(b.air()[0], b.air()[1], b.air()[2], a2).endVertex();
                }
            }
        }
        BufferUploader.drawWithShader(bb.end());
    }

    /** A ring in the world's equator plane: the far half drawn before the world, the near half after. */
    private static void ring(Matrix4f m, Body b, Vector3f light, boolean far, float o) {
        ResourceLocation tex = BeyondTextures.get(Kind.RING);
        if (tex == null) return;
        blend();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, tex);
        Vector3f e1 = b.turn().transform(new Vector3f(1, 0, 0)), e2 = b.turn().transform(new Vector3f(0, 0, 1)), axis = b.turn().transform(new Vector3f(0, 1, 0));
        float shade = 0.3F + 0.7F * Math.abs(axis.dot(light));
        annulus(m, b.centre(), e1, e2, b.radius() * 1.35F, b.radius() * 2.5F, far, shade, o, 0);
    }

    private static void annulus(Matrix4f m, Vec3 c, Vector3f e1, Vector3f e2, float inner, float outer, boolean far, float shade, float alpha, float turn) {
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        int seg = 96;
        double centre = c.length();
        for (int i = 0; i < seg; i++) {
            float a0 = i * Mth.TWO_PI / seg, a1 = (i + 1) * Mth.TWO_PI / seg;
            Vec3 midp = c.add(dir(e1, e2, (a0 + a1) / 2).scale((inner + outer) / 2));
            if ((midp.length() > centre) != far) continue;
            Vec3 i0 = c.add(dir(e1, e2, a0).scale(inner)), i1 = c.add(dir(e1, e2, a1).scale(inner));
            Vec3 o0 = c.add(dir(e1, e2, a0).scale(outer)), o1 = c.add(dir(e1, e2, a1).scale(outer));
            float v0 = (a0 + turn) / Mth.TWO_PI, v1 = (a1 + turn) / Mth.TWO_PI;
            bb.vertex(m, (float) i0.x, (float) i0.y, (float) i0.z).uv(0, v0).color(shade, shade, shade, alpha).endVertex();
            bb.vertex(m, (float) i1.x, (float) i1.y, (float) i1.z).uv(0, v1).color(shade, shade, shade, alpha).endVertex();
            bb.vertex(m, (float) o1.x, (float) o1.y, (float) o1.z).uv(1, v1).color(shade, shade, shade, alpha).endVertex();
            bb.vertex(m, (float) o0.x, (float) o0.y, (float) o0.z).uv(1, v0).color(shade, shade, shade, alpha).endVertex();
        }
        BufferUploader.drawWithShader(bb.end());
    }

    private static Vec3 dir(Vector3f e1, Vector3f e2, float a) {
        return new Vec3(e1.x * Mth.cos(a) + e2.x * Mth.sin(a), e1.y * Mth.cos(a) + e2.y * Mth.sin(a), e1.z * Mth.cos(a) + e2.z * Mth.sin(a));
    }

    /** A black hole: its disc of fire turning around a perfect dark, light bent into a ring around it. */
    private static void blackHole(Matrix4f m, Body b, float time, float o) {
        ResourceLocation tex = BeyondTextures.get(Kind.ACCRETION);
        Vector3f e1 = new Quaternionf(b.turn()).rotateX(1.2F).transform(new Vector3f(1, 0, 0));
        Vector3f e2 = new Quaternionf(b.turn()).rotateX(1.2F).transform(new Vector3f(0, 0, 1));
        float spin = time * 0.03F;
        if (tex != null) {
            additive();
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, tex);
            disc(m, b.centre(), e1, e2, b.radius() * 4.2F, spin, true, o);
        }
        normal();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        filled(bb, m, b.centre(), b.radius(), 0, 0, 0, o);
        BufferUploader.drawWithShader(bb.end());
        if (tex != null) {
            additive();
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, tex);
            disc(m, b.centre(), e1, e2, b.radius() * 4.2F, spin, false, o);
        }
        additive();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        ringGlow(bb, m, b.centre(), b.radius() * 1.02F, b.radius() * 1.35F, 1.0F, 0.85F, 0.6F, 0.9F * o);
        halo(bb, m, b.centre(), b.radius() * 3.0F, 1.0F, 0.55F, 0.25F, 0.18F * o);
        BufferUploader.drawWithShader(bb.end());
    }

    /** A flat disc textured with a square image, turned by spin, its far or near half. */
    private static void disc(Matrix4f m, Vec3 c, Vector3f e1, Vector3f e2, float radius, float spin, boolean far, float o) {
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        int seg = 64;
        double centre = c.length();
        for (int i = 0; i < seg; i++) {
            float a0 = i * Mth.TWO_PI / seg, a1 = (i + 1) * Mth.TWO_PI / seg;
            if ((c.add(dir(e1, e2, (a0 + a1) / 2).scale(radius * 0.6)).length() > centre) != far) continue;
            Vec3 p0 = c.add(dir(e1, e2, a0).scale(radius)), p1 = c.add(dir(e1, e2, a1).scale(radius));
            float u0 = 0.5F + 0.5F * Mth.cos(a0 + spin), w0 = 0.5F + 0.5F * Mth.sin(a0 + spin);
            float u1 = 0.5F + 0.5F * Mth.cos(a1 + spin), w1 = 0.5F + 0.5F * Mth.sin(a1 + spin);
            bb.vertex(m, (float) c.x, (float) c.y, (float) c.z).uv(0.5F, 0.5F).color(1, 1, 1, o).endVertex();
            bb.vertex(m, (float) p0.x, (float) p0.y, (float) p0.z).uv(u0, w0).color(1, 1, 1, o).endVertex();
            bb.vertex(m, (float) p1.x, (float) p1.y, (float) p1.z).uv(u1, w1).color(1, 1, 1, o).endVertex();
            bb.vertex(m, (float) c.x, (float) c.y, (float) c.z).uv(0.5F, 0.5F).color(1, 1, 1, o).endVertex();
        }
        BufferUploader.drawWithShader(bb.end());
    }

    // ------------------------------------------------------------------ deep space

    private static void nebulae(Matrix4f m, Frame f, float time, float o) {
        Kind[] kinds = {Kind.NEBULA_A, Kind.NEBULA_B, Kind.NEBULA_C};
        RandomSource r = RandomSource.create(f.seed() ^ 0xABCDEFL);
        for (int i = 0; i < 14; i++) {
            Kind k = kinds[i % kinds.length];
            float u = (r.nextFloat() - 0.5F) * 2.8F, v = (r.nextFloat() - 0.5F) * 1.0F;
            Vec3 c = f.place(u, v, 92, 0.001F);
            float size = 22 + r.nextFloat() * 40;
            float roll = r.nextFloat() * Mth.TWO_PI + time * 0.0004F * (i % 2 == 0 ? 1 : -1);
            float alpha = (0.55F + 0.25F * r.nextFloat()) * o;
            // (every draw of the random above is taken first, so skipping one changes no other)
            if (seen(m, c, size * 0.75F)) sprite(m, BeyondTextures.get(k), c, size, roll, 1, 1, 1, alpha);
        }
    }

    private static void galaxies(Matrix4f m, Frame f, float time, float o) {
        ResourceLocation tex = BeyondTextures.get(Kind.GALAXY);
        if (tex == null) return;
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, tex);
        RandomSource r = RandomSource.create(f.seed() ^ 0x6A1AL);
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int i = 0; i < 9; i++) {
            Vec3 c = f.place((r.nextFloat() - 0.5F) * 2.6F, (r.nextFloat() - 0.5F) * 0.95F, 90, 0.001F);
            float size = 3 + r.nextFloat() * 9;
            // each lies in its own plane, seen at its own slant
            Vector3f n = new Vector3f((float) r.nextGaussian(), (float) r.nextGaussian(), (float) r.nextGaussian()).normalize();
            Vector3f a = new Vector3f(n).cross(0, 1, 0).normalize();
            Vector3f b = new Vector3f(a).cross(n).normalize();
            Quaternionf spin = new Quaternionf().rotateAxis(time * 0.0008F * (i % 2 == 0 ? 1 : -1), n.x, n.y, n.z);
            spin.transform(a);
            spin.transform(b);
            float bright = (0.6F + 0.4F * r.nextFloat()) * o;
            if (seen(m, c, size * 0.75F)) quadTex(bb, m, c, a, b, size, bright);
        }
        BufferUploader.drawWithShader(bb.end());
    }

    private static final float[][] STAR_COLORS = {
            {1, 1, 1}, {0.72F, 0.82F, 1}, {1, 0.88F, 0.68F}, {1, 0.7F, 0.55F}, {0.85F, 0.9F, 1}};

    /** Thousands of stars at three depths: the nearer, the more they shift as the viewer moves. */
    private static void stars(Matrix4f m, Frame f, float time, float o) {
        ResourceLocation tex = BeyondTextures.get(Kind.GLOW);
        if (tex == null) return;
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, tex);
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int layer = 0; layer < 3; layer++) {
            RandomSource r = RandomSource.create(f.seed() + layer * 7919L);
            float depth = 0.003F * (layer + 1) * (layer + 1), radius = 90 - layer * 7;
            int count = layer == 0 ? 3200 : layer == 1 ? 1800 : 900;
            for (int i = 0; i < count; i++) {
                Vec3 dir = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).normalize();
                float mag = (float) Math.pow(r.nextFloat(), 6); // most are faint, a few are bright
                float size = (0.18F + mag * 1.1F) * (1 + layer * 0.35F);
                float twinkle = 0.7F + 0.3F * Mth.sin(time * (0.05F + r.nextFloat() * 0.25F) + i);
                float[] col = STAR_COLORS[r.nextInt(STAR_COLORS.length)];
                Vec3 c = dir.scale(radius).subtract(f.moved().scale(depth));
                float a = (0.35F + 0.65F * mag) * twinkle * o;
                billboard(bb, m, c, size, 0, col[0] * a, col[1] * a, col[2] * a, 1);
            }
        }
        BufferUploader.drawWithShader(bb.end());
    }

    /** Streams of stars sliding past, and a comet now and then. */
    private static void flows(Matrix4f m, Frame f, float time, float o) {
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        RandomSource r = RandomSource.create(f.seed() ^ 0x51L);
        for (int i = 0; i < 160; i++) {
            float speed = 0.002F + r.nextFloat() * 0.009F;
            float phase = r.nextFloat(), v = (r.nextFloat() - 0.5F) * 1.0F;
            float p = (phase + time * speed) % 1.0F;
            float u = (p - 0.5F) * 3.0F, len = speed * 26;
            streak(bb, m, f.place(u, v, 72, 0.03F), f.place(u - len, v + len * 0.12F, 72, 0.03F), 0.12F + speed * 10, Mth.sin(p * Mth.PI) * o * 0.8F);
        }
        for (int k = 0; k < 2; k++) {
            float period = k == 0 ? 170F : 260F;
            float cycle = ((time + k * 90) % period) / period;
            if (cycle >= 0.5F) continue;
            float g = cycle / 0.5F;
            float sign = k == 0 ? 1 : -1;
            float u = sign * (1.5F - g * 3.0F), v = (k == 0 ? 0.3F : -0.35F) - 0.25F * g * g * sign;
            for (int s = 0; s < 12; s++) {
                float f0 = s / 12F, f1 = (s + 1) / 12F;
                streak(bb, m, f.place(u + sign * f0 * 0.4F, v + f0 * 0.05F, 72, 0.02F), f.place(u + sign * f1 * 0.4F, v + f1 * 0.05F, 72, 0.02F),
                        1.2F * (1 - f0), 0.85F * o * (1 - f0));
            }
            halo(bb, m, f.place(u, v, 72, 0.02F), 2.6F, 0.7F, 0.95F, 1, o);
        }
        BufferUploader.drawWithShader(bb.end());
    }

    // ------------------------------------------------------------------ things no ordinary space holds

    private static void oddities(Matrix4f m, Frame f, float time, float o) {
        RandomSource r = RandomSource.create(f.seed() ^ 0x0DD1L);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        // what is lit by itself
        additive();
        // each is skipped when out of view (the bounds are generous: they sway and reach out)
        Vec3 tesseract = f.place(-0.35F + r.nextFloat() * 0.1F, 0.32F, 70, 0.08F), tree = f.place(1.18F, -0.05F, 82, 0.03F);
        Vec3 chains = f.place(-1.22F, -0.3F, 74, 0.06F), skeleton = f.place(0.22F, -0.42F, 79, 0.04F), ruins = f.place(-0.86F, 0.3F, 72, 0.09F);
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        if (seen(m, tesseract, 14)) tesseract(bb, m, f, tesseract, 6.5F, time, o);
        // the tree grows up from its root: its middle is above it
        if (seen(m, tree.add(f.s().scale(14)), 34)) tree(bb, m, f, tree, 26, time, o);
        BufferUploader.drawWithShader(bb.end());
        // and what is solid, lit by the far sun
        normal();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        if (seen(m, chains, 36)) chains(bb, m, f, chains, time, o);
        if (seen(m, skeleton, 30)) skeleton(bb, m, f, skeleton, time, o);
        boolean ruinsSeen = seen(m, ruins, 20);
        if (ruinsSeen) ruinsSolid(bb, m, f, ruins, time, o);
        BufferUploader.drawWithShader(bb.end());
        additive();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        if (ruinsSeen) ruinsLights(bb, m, f, ruins, time, o);
        BufferUploader.drawWithShader(bb.end());
    }

    /** A line of some width, turned toward the viewer at the origin. */
    private static void line(BufferBuilder bb, Matrix4f m, Vec3 a, Vec3 b, float width, float r, float g, float bl, float al) {
        Vec3 side = b.subtract(a).cross(a);
        if (side.lengthSqr() < 1.0E-10) return;
        side = side.normalize().scale(width * 0.5F);
        bb.vertex(m, (float) (a.x - side.x), (float) (a.y - side.y), (float) (a.z - side.z)).color(r, g, bl, al).endVertex();
        bb.vertex(m, (float) (a.x + side.x), (float) (a.y + side.y), (float) (a.z + side.z)).color(r, g, bl, al).endVertex();
        bb.vertex(m, (float) (b.x + side.x), (float) (b.y + side.y), (float) (b.z + side.z)).color(r, g, bl, al).endVertex();
        bb.vertex(m, (float) (b.x - side.x), (float) (b.y - side.y), (float) (b.z - side.z)).color(r, g, bl, al).endVertex();
    }

    private static Vec3 at(Frame f, Vec3 c, double x, double y, double z) {
        return c.add(f.r().scale(x)).add(f.s().scale(y)).add(f.d().scale(z));
    }

    /** A cube of four dimensions turning through the fourth, seen as its shadow in three. */
    private static void tesseract(BufferBuilder bb, Matrix4f m, Frame f, Vec3 c, float size, float time, float o) {
        float a = time * 0.012F, b = time * 0.007F;
        Vec3[] pts = new Vec3[16];
        for (int i = 0; i < 16; i++) {
            double x = (i & 1) == 0 ? -1 : 1, y = (i & 2) == 0 ? -1 : 1, z = (i & 4) == 0 ? -1 : 1, w = (i & 8) == 0 ? -1 : 1;
            double x1 = x * Math.cos(a) - w * Math.sin(a), w1 = x * Math.sin(a) + w * Math.cos(a);
            double y1 = y * Math.cos(b) - z * Math.sin(b), z1 = y * Math.sin(b) + z * Math.cos(b);
            double k = 1.0 / (2.6 - w1);
            pts[i] = at(f, c, x1 * k * size, y1 * k * size, z1 * k * size);
        }
        for (int i = 0; i < 16; i++) {
            for (int bit = 1; bit < 16; bit <<= 1) {
                int j = i ^ bit;
                if (j < i) continue;
                float hue = 0.5F + 0.5F * Mth.sin(time * 0.02F + i);
                line(bb, m, pts[i], pts[j], 0.55F, 0.3F + 0.6F * hue, 0.6F, 1.0F, 0.85F * o);
                line(bb, m, pts[i], pts[j], 1.6F, 0.4F, 0.3F, 1.0F, 0.18F * o);
            }
            halo(bb, m, pts[i], 0.9F, 0.85F, 0.9F, 1.0F, 0.8F * o);
        }
    }

    /** A tree of light rooted in nothing, its leaves stars. */
    private static void tree(BufferBuilder bb, Matrix4f m, Frame f, Vec3 root, float size, float time, float o) {
        RandomSource r = RandomSource.create(f.seed() ^ 0x7EEL);
        branch(bb, m, f, root, new Vec3(0, 1, 0), size * 0.32F, 7, r, time, o);
    }

    private static void branch(BufferBuilder bb, Matrix4f m, Frame f, Vec3 from, Vec3 dir, float length, int depth, RandomSource r, float time, float o) {
        float sway = 0.04F * Mth.sin(time * 0.01F + depth);
        Vec3 local = dir.add(sway, 0, 0).normalize();
        Vec3 to = from.add(f.r().scale(local.x * length)).add(f.s().scale(local.y * length)).add(f.d().scale(local.z * length));
        float w = 0.12F + depth * 0.18F;
        line(bb, m, from, to, w * 2.5F, 0.35F, 0.9F, 0.75F, 0.18F * o);
        line(bb, m, from, to, w, 0.75F, 1.0F, 0.9F, 0.75F * o);
        if (depth == 0) {
            halo(bb, m, to, 0.9F + r.nextFloat(), 0.7F, 1.0F, 0.85F, (0.6F + 0.4F * Mth.sin(time * 0.05F + r.nextFloat() * 9)) * o);
            return;
        }
        int kids = depth > 4 ? 2 : 3;
        for (int k = 0; k < kids; k++) {
            Vec3 d = local.add((r.nextFloat() - 0.5F) * 1.3F, r.nextFloat() * 0.3F, (r.nextFloat() - 0.5F) * 1.0F).normalize();
            branch(bb, m, f, to, d, length * (0.62F + r.nextFloat() * 0.15F), depth - 1, r, time, o);
        }
    }

    /** Links of a chain longer than worlds, drifting. */
    private static void chains(BufferBuilder bb, Matrix4f m, Frame f, Vec3 start, float time, float o) {
        float drift = 0.15F * Mth.sin(time * 0.003F);
        for (int i = 0; i < 9; i++) {
            Vec3 c = at(f, start, i * 3.6, i * 0.9 + drift * i, 0);
            boolean turned = i % 2 == 1;
            int seg = 24;
            for (int k = 0; k < seg; k++) {
                float a0 = k * Mth.TWO_PI / seg, a1 = (k + 1) * Mth.TWO_PI / seg;
                Vec3 p0 = turned ? at(f, c, Mth.cos(a0) * 2.4, 0, Mth.sin(a0) * 1.2) : at(f, c, Mth.cos(a0) * 2.4, Mth.sin(a0) * 1.2, 0);
                Vec3 p1 = turned ? at(f, c, Mth.cos(a1) * 2.4, 0, Mth.sin(a1) * 1.2) : at(f, c, Mth.cos(a1) * 2.4, Mth.sin(a1) * 1.2, 0);
                float shade = 0.18F + 0.22F * Math.max(0, Mth.sin(a0 + 0.8F));
                line(bb, m, p0, p1, 0.55F, shade, shade * 0.95F, shade * 1.1F, o);
            }
        }
    }

    /** The bones of something that died out here: a spine curving through the dark, ribs, a skull. */
    private static void skeleton(BufferBuilder bb, Matrix4f m, Frame f, Vec3 start, float time, float o) {
        int vertebrae = 30;
        Vec3 prev = null;
        float[] bone = {0.78F, 0.74F, 0.66F};
        for (int i = 0; i < vertebrae; i++) {
            double t = i / (double) vertebrae;
            Vec3 p = at(f, start, t * 46 - 23, Math.sin(t * 5 + time * 0.002) * 4, Math.cos(t * 3) * 3);
            float size = (float) (0.55 + 0.6 * Math.sin(Math.PI * Math.min(1, t * 1.3)));
            disc(bb, m, p, size, bone, 0.45F, o);
            if (prev != null) line(bb, m, prev, p, size * 0.5F, bone[0] * 0.7F, bone[1] * 0.7F, bone[2] * 0.7F, o);
            if (i > 6 && i < 22) {
                for (int side = -1; side <= 1; side += 2) {
                    Vec3 a = p;
                    for (int k = 1; k <= 6; k++) {
                        double ang = k / 6.0 * 2.4;
                        Vec3 b = at(f, p, Math.sin(ang * 0.3) * 0.8, side * Math.sin(ang) * 5.5 * size, (1 - Math.cos(ang)) * 3.5 * size);
                        line(bb, m, a, b, 0.32F, bone[0] * 0.85F, bone[1] * 0.85F, bone[2] * 0.85F, o);
                        a = b;
                    }
                }
            }
            prev = p;
        }
        Vec3 head = at(f, start, 25.5, Math.sin(5 + time * 0.002) * 4, Math.cos(3) * 3);
        disc(bb, m, head, 3.0F, bone, 0.5F, o);
        disc(bb, m, at(f, head, 0.9, 0.7, -0.5), 0.75F, new float[]{0.02F, 0.01F, 0.02F}, 1, o);
        disc(bb, m, at(f, head, 0.9, -0.7, -0.5), 0.75F, new float[]{0.02F, 0.01F, 0.02F}, 1, o);
    }

    /** A round facing the viewer, shaded darker toward one side. */
    private static void disc(BufferBuilder bb, Matrix4f m, Vec3 c, float radius, float[] col, float shadow, float a) {
        Vec3 n = c.normalize();
        Vec3 ax = Math.abs(n.y) > 0.98 ? new Vec3(1, 0, 0) : n.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 ay = ax.cross(n).normalize();
        int seg = 16;
        for (int i = 0; i < seg; i++) {
            float a0 = i * Mth.TWO_PI / seg, a1 = (i + 1) * Mth.TWO_PI / seg;
            float l0 = 1 - shadow * Math.max(0, -Mth.cos(a0)), l1 = 1 - shadow * Math.max(0, -Mth.cos(a1));
            Vec3 p0 = c.add(ax.scale(Mth.cos(a0) * radius)).add(ay.scale(Mth.sin(a0) * radius));
            Vec3 p1 = c.add(ax.scale(Mth.cos(a1) * radius)).add(ay.scale(Mth.sin(a1) * radius));
            bb.vertex(m, (float) c.x, (float) c.y, (float) c.z).color(col[0], col[1], col[2], a).endVertex();
            bb.vertex(m, (float) p0.x, (float) p0.y, (float) p0.z).color(col[0] * l0, col[1] * l0, col[2] * l0, a).endVertex();
            bb.vertex(m, (float) p1.x, (float) p1.y, (float) p1.z).color(col[0] * l1, col[1] * l1, col[2] * l1, a).endVertex();
            bb.vertex(m, (float) c.x, (float) c.y, (float) c.z).color(col[0], col[1], col[2], a).endVertex();
        }
    }

    private static final float[][] RUINS = {
            // x, y, z, width, height, depth, tilt
            {0, 0, 0, 1.6F, 9, 1.6F, 0.05F}, {2.6F, -1.5F, 1, 1.2F, 6, 1.2F, -0.12F}, {-2.4F, 0.8F, -0.6F, 1.4F, 7.5F, 1.1F, 0.18F},
            {1.2F, 4.5F, -1.5F, 2.4F, 1.2F, 2.0F, 0.3F}, {-1.0F, -4.0F, 0.6F, 3.2F, 1.0F, 2.2F, -0.2F}, {4.2F, 2.0F, -0.4F, 0.9F, 4.5F, 0.9F, 0.4F},
            {-4.0F, -2.2F, 1.2F, 1.0F, 3.5F, 1.0F, -0.35F}};

    /** Monoliths and slabs of a city that broke away from somewhere, its windows still lit. */
    private static void ruinsSolid(BufferBuilder bb, Matrix4f m, Frame f, Vec3 c, float time, float o) {
        float turn = time * 0.0015F;
        for (float[] b : RUINS) box3(bb, m, f, c, b, turn, o, false);
    }

    private static void ruinsLights(BufferBuilder bb, Matrix4f m, Frame f, Vec3 c, float time, float o) {
        float turn = time * 0.0015F;
        for (float[] b : RUINS) box3(bb, m, f, c, b, turn, o * (0.75F + 0.25F * Mth.sin(time * 0.04F + b[0])), true);
    }

    /** A tilted box of dark stone; or, with lights, the lit windows on its faces turned to the viewer. */
    private static void box3(BufferBuilder bb, Matrix4f m, Frame f, Vec3 c, float[] b, float turn, float o, boolean lights) {
        float ct = Mth.cos(b[6] + turn), st = Mth.sin(b[6] + turn);
        Vec3 ex = f.r().scale(ct).add(f.s().scale(st)), ey = f.s().scale(ct).subtract(f.r().scale(st)), ez = f.d();
        Vec3 o0 = at(f, c, b[0], b[1], b[2]);
        float hx = b[3] / 2, hy = b[4] / 2, hz = b[5] / 2;
        Vec3[] normals = {ex, ex.scale(-1), ey, ey.scale(-1), ez, ez.scale(-1)};
        float[] halves = {hx, hx, hy, hy, hz, hz};
        for (int k = 0; k < 6; k++) {
            Vec3 n = normals[k];
            Vec3 fc = o0.add(n.scale(halves[k]));
            if (n.dot(fc) > 0) continue; // turned away from the viewer
            Vec3 u, v;
            float hu, hv;
            if (k < 2) { u = ey; v = ez; hu = hy; hv = hz; } else if (k < 4) { u = ex; v = ez; hu = hx; hv = hz; } else { u = ex; v = ey; hu = hx; hv = hy; }
            if (!lights) {
                float shade = 0.10F + 0.10F * (k % 3);
                Vec3 p0 = fc.subtract(u.scale(hu)).subtract(v.scale(hv)), p1 = fc.add(u.scale(hu)).subtract(v.scale(hv));
                Vec3 p2 = fc.add(u.scale(hu)).add(v.scale(hv)), p3 = fc.subtract(u.scale(hu)).add(v.scale(hv));
                for (Vec3 p : new Vec3[]{p0, p1, p2, p3}) bb.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(shade, shade * 0.95F, shade * 1.15F, o).endVertex();
            } else {
                int cols = Math.max(1, (int) (hu * 2)), rows = Math.max(1, (int) (hv * 2));
                for (int i = 0; i < cols; i++) {
                    for (int j = 0; j < rows; j++) {
                        if (((i * 7 + j * 13 + k) % 3) == 0) continue; // some windows are dark
                        double cu = -hu + (i + 0.5) * (2 * hu / cols), cv = -hv + (j + 0.5) * (2 * hv / rows);
                        Vec3 w = fc.add(n.scale(0.02)).add(u.scale(cu)).add(v.scale(cv));
                        double s = Math.min(hu / cols, hv / rows) * 0.45;
                        Vec3 a = w.subtract(u.scale(s)).subtract(v.scale(s)), b2 = w.add(u.scale(s)).subtract(v.scale(s));
                        Vec3 cc = w.add(u.scale(s)).add(v.scale(s)), d = w.subtract(u.scale(s)).add(v.scale(s));
                        for (Vec3 p : new Vec3[]{a, b2, cc, d}) bb.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(1.0F, 0.78F, 0.4F, 0.9F * o).endVertex();
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ drawing helpers

    private static void normal() {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    private static void blend() {
        normal();
    }

    private static void additive() {
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
    }

    /** A camera-facing textured square, turned by roll. */
    private static void sprite(Matrix4f m, ResourceLocation tex, Vec3 c, float size, float roll, float r, float g, float b, float a) {
        if (tex == null) return;
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, tex);
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        billboard(bb, m, c, size, roll, r, g, b, a);
        BufferUploader.drawWithShader(bb.end());
    }

    private static void billboard(BufferBuilder bb, Matrix4f m, Vec3 c, float size, float roll, float r, float g, float b, float a) {
        Vec3 n = c.normalize();
        Vec3 ax = Math.abs(n.y) > 0.98 ? new Vec3(1, 0, 0) : n.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 ay = ax.cross(n).normalize();
        if (roll != 0) {
            Vec3 rx = ax.scale(Mth.cos(roll)).add(ay.scale(Mth.sin(roll)));
            ay = ay.scale(Mth.cos(roll)).subtract(ax.scale(Mth.sin(roll)));
            ax = rx;
        }
        float h = size / 2;
        Vec3[] p = {c.subtract(ax.scale(h)).subtract(ay.scale(h)), c.add(ax.scale(h)).subtract(ay.scale(h)), c.add(ax.scale(h)).add(ay.scale(h)), c.subtract(ax.scale(h)).add(ay.scale(h))};
        float[][] uv = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
        for (int i = 0; i < 4; i++) bb.vertex(m, (float) p[i].x, (float) p[i].y, (float) p[i].z).uv(uv[i][0], uv[i][1]).color(r, g, b, a).endVertex();
    }

    private static void quadTex(BufferBuilder bb, Matrix4f m, Vec3 c, Vector3f a, Vector3f b, float size, float bright) {
        float h = size / 2;
        float[][] k = {{-1, -1, 0, 1}, {1, -1, 1, 1}, {1, 1, 1, 0}, {-1, 1, 0, 0}};
        for (float[] q : k) {
            bb.vertex(m, (float) (c.x + (a.x * q[0] + b.x * q[1]) * h), (float) (c.y + (a.y * q[0] + b.y * q[1]) * h), (float) (c.z + (a.z * q[0] + b.z * q[1]) * h))
                    .uv(q[2], q[3]).color(bright, bright, bright, 1).endVertex();
        }
    }

    /** A soft glow facing the camera: bright at the middle, nothing at the rim. */
    private static void halo(BufferBuilder bb, Matrix4f m, Vec3 c, float radius, float r, float g, float b, float a) {
        Vec3 n = c.normalize();
        Vec3 ax = Math.abs(n.y) > 0.98 ? new Vec3(1, 0, 0) : n.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 ay = ax.cross(n).normalize();
        int seg = 24;
        for (int i = 0; i < seg; i++) {
            float a0 = i * Mth.TWO_PI / seg, a1 = (i + 1) * Mth.TWO_PI / seg;
            Vec3 p0 = c.add(ax.scale(Mth.cos(a0) * radius)).add(ay.scale(Mth.sin(a0) * radius));
            Vec3 p1 = c.add(ax.scale(Mth.cos(a1) * radius)).add(ay.scale(Mth.sin(a1) * radius));
            bb.vertex(m, (float) c.x, (float) c.y, (float) c.z).color(r, g, b, a).endVertex();
            bb.vertex(m, (float) p0.x, (float) p0.y, (float) p0.z).color(r, g, b, 0).endVertex();
            bb.vertex(m, (float) p1.x, (float) p1.y, (float) p1.z).color(r, g, b, 0).endVertex();
            bb.vertex(m, (float) c.x, (float) c.y, (float) c.z).color(r, g, b, a).endVertex();
        }
    }

    /** A filled round facing the camera. */
    private static void filled(BufferBuilder bb, Matrix4f m, Vec3 c, float radius, float r, float g, float b, float a) {
        Vec3 n = c.normalize();
        Vec3 ax = Math.abs(n.y) > 0.98 ? new Vec3(1, 0, 0) : n.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 ay = ax.cross(n).normalize();
        int seg = 40;
        for (int i = 0; i < seg; i++) {
            float a0 = i * Mth.TWO_PI / seg, a1 = (i + 1) * Mth.TWO_PI / seg;
            Vec3 p0 = c.add(ax.scale(Mth.cos(a0) * radius)).add(ay.scale(Mth.sin(a0) * radius));
            Vec3 p1 = c.add(ax.scale(Mth.cos(a1) * radius)).add(ay.scale(Mth.sin(a1) * radius));
            for (Vec3 p : new Vec3[]{c, p0, p1, c}) bb.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, a).endVertex();
        }
    }

    /** A ring of light facing the camera, bright inside and fading outward. */
    private static void ringGlow(BufferBuilder bb, Matrix4f m, Vec3 c, float inner, float outer, float r, float g, float b, float a) {
        Vec3 n = c.normalize();
        Vec3 ax = Math.abs(n.y) > 0.98 ? new Vec3(1, 0, 0) : n.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 ay = ax.cross(n).normalize();
        int seg = 48;
        for (int i = 0; i < seg; i++) {
            float a0 = i * Mth.TWO_PI / seg, a1 = (i + 1) * Mth.TWO_PI / seg;
            Vec3 i0 = c.add(ax.scale(Mth.cos(a0) * inner)).add(ay.scale(Mth.sin(a0) * inner)), i1 = c.add(ax.scale(Mth.cos(a1) * inner)).add(ay.scale(Mth.sin(a1) * inner));
            Vec3 o0 = c.add(ax.scale(Mth.cos(a0) * outer)).add(ay.scale(Mth.sin(a0) * outer)), o1 = c.add(ax.scale(Mth.cos(a1) * outer)).add(ay.scale(Mth.sin(a1) * outer));
            bb.vertex(m, (float) i0.x, (float) i0.y, (float) i0.z).color(r, g, b, a).endVertex();
            bb.vertex(m, (float) i1.x, (float) i1.y, (float) i1.z).color(r, g, b, a).endVertex();
            bb.vertex(m, (float) o1.x, (float) o1.y, (float) o1.z).color(r, g, b, 0).endVertex();
            bb.vertex(m, (float) o0.x, (float) o0.y, (float) o0.z).color(r, g, b, 0).endVertex();
        }
    }

    private static void streak(BufferBuilder bb, Matrix4f m, Vec3 a, Vec3 b, float width, float alpha) {
        if (alpha <= 0) return;
        Vec3 side = b.subtract(a).cross(a);
        if (side.lengthSqr() < 1.0E-8) return;
        side = side.normalize().scale(width * 0.5F);
        bb.vertex(m, (float) (a.x - side.x), (float) (a.y - side.y), (float) (a.z - side.z)).color(0.85F, 0.92F, 1, alpha).endVertex();
        bb.vertex(m, (float) (a.x + side.x), (float) (a.y + side.y), (float) (a.z + side.z)).color(0.85F, 0.92F, 1, alpha).endVertex();
        bb.vertex(m, (float) b.x, (float) b.y, (float) b.z).color(0.5F, 0.6F, 1, 0).endVertex();
        bb.vertex(m, (float) b.x, (float) b.y, (float) b.z).color(0.5F, 0.6F, 1, 0).endVertex();
    }

    /** A box of one colour around the camera. */
    private static void box(BufferBuilder bb, Matrix4f m, float r, float red, float green, float blue) {
        float[][][] faces = {
                {{-r, -r, -r}, {r, -r, -r}, {r, r, -r}, {-r, r, -r}}, {{r, -r, r}, {-r, -r, r}, {-r, r, r}, {r, r, r}},
                {{-r, -r, r}, {-r, -r, -r}, {-r, r, -r}, {-r, r, r}}, {{r, -r, -r}, {r, -r, r}, {r, r, r}, {r, r, -r}},
                {{-r, r, -r}, {r, r, -r}, {r, r, r}, {-r, r, r}}, {{-r, -r, r}, {r, -r, r}, {r, -r, -r}, {-r, -r, -r}}};
        for (float[][] f : faces) for (float[] v : f) bb.vertex(m, v[0], v[1], v[2]).color(red, green, blue, 1).endVertex();
    }
}
