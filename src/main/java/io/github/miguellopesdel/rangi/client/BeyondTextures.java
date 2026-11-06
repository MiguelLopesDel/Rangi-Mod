package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The surfaces of what lies beyond the rift, painted from noise once, on a background thread,
 * then handed to the GPU: worlds (continents and oceans, banded giants, ice, lava, deserts,
 * cratered moons, a ringed giant), their rings and clouds, a black hole's disc, an eyeball, and
 * the glows, nebulae and galaxies of deep space. Planet maps are equirectangular (longitude
 * across, latitude down).
 */
public final class BeyondTextures {
    public enum Kind {
        TERRA, CLOUDS, GAS, ICE, LAVA, LAVA_GLOW, MOON, MARS, RINGED, EYE,
        RING, ACCRETION, GLOW, NEBULA_A, NEBULA_B, NEBULA_C, GALAXY
    }

    private static final int W = 512, H = 256;
    private static final Map<Kind, ResourceLocation> READY = new EnumMap<>(Kind.class);
    private static CompletableFuture<Map<Kind, NativeImage>> pending;
    private static boolean failed;

    private BeyondTextures() {
    }

    /** The texture, or null while it is still being painted. */
    public static ResourceLocation get(Kind kind) {
        ensure();
        return READY.get(kind);
    }

    public static boolean ready() {
        ensure();
        return !READY.isEmpty();
    }

    private static void ensure() {
        if (failed || !READY.isEmpty()) return;
        if (pending == null) pending = CompletableFuture.supplyAsync(BeyondTextures::paintAll, Util.backgroundExecutor());
        if (!pending.isDone()) return;
        try {
            Map<Kind, NativeImage> images = pending.join();
            for (Map.Entry<Kind, NativeImage> e : images.entrySet()) {
                DynamicTexture texture = new DynamicTexture(e.getValue());
                texture.setFilter(true, false);
                ResourceLocation id = Rangi.id("dynamic/beyond_" + e.getKey().name().toLowerCase(java.util.Locale.ROOT));
                Minecraft.getInstance().getTextureManager().register(id, texture);
                READY.put(e.getKey(), id);
            }
        } catch (RuntimeException e) {
            failed = true;
            Rangi.LOGGER.warn("The beyond could not be painted: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------ painting

    private static Map<Kind, NativeImage> paintAll() {
        Map<Kind, NativeImage> out = new EnumMap<>(Kind.class);
        out.put(Kind.TERRA, sphere((p, lat) -> terra(p, lat)));
        out.put(Kind.CLOUDS, sphere(BeyondTextures::clouds));
        out.put(Kind.GAS, sphere((p, lat) -> gas(p, lat, GAS_BANDS, true)));
        out.put(Kind.ICE, sphere((p, lat) -> gas(p, lat, ICE_BANDS, false)));
        out.put(Kind.LAVA, sphere(BeyondTextures::lava));
        out.put(Kind.LAVA_GLOW, sphere(BeyondTextures::lavaGlow));
        out.put(Kind.MOON, sphere(BeyondTextures::moon));
        out.put(Kind.MARS, sphere(BeyondTextures::mars));
        out.put(Kind.RINGED, sphere((p, lat) -> gas(p, lat, RINGED_BANDS, false)));
        out.put(Kind.EYE, sphere(BeyondTextures::eye));
        out.put(Kind.RING, strip(BeyondTextures::ring));
        out.put(Kind.ACCRETION, square(256, BeyondTextures::accretion));
        out.put(Kind.GLOW, square(64, BeyondTextures::glow));
        out.put(Kind.NEBULA_A, square(256, (x, y) -> nebula(x, y, 11, new float[]{0.55F, 0.15F, 0.85F}, new float[]{0.15F, 0.55F, 0.95F})));
        out.put(Kind.NEBULA_B, square(256, (x, y) -> nebula(x, y, 23, new float[]{0.95F, 0.35F, 0.25F}, new float[]{0.85F, 0.15F, 0.55F})));
        out.put(Kind.NEBULA_C, square(256, (x, y) -> nebula(x, y, 37, new float[]{0.15F, 0.75F, 0.70F}, new float[]{0.35F, 0.35F, 0.95F})));
        out.put(Kind.GALAXY, square(256, BeyondTextures::galaxy));
        return out;
    }

    private interface SpherePaint {
        /** RGBA (0..1) of the surface at unit direction p, latitude in radians. */
        float[] at(double[] p, double lat);
    }

    private interface FlatPaint {
        /** RGBA of the image at x, y in -1..1. */
        float[] at(double x, double y);
    }

    private static NativeImage sphere(SpherePaint paint) {
        NativeImage img = new NativeImage(NativeImage.Format.RGBA, W, H, false);
        for (int y = 0; y < H; y++) {
            double lat = ((y + 0.5) / H - 0.5) * Math.PI;
            for (int x = 0; x < W; x++) {
                double lon = (x + 0.5) / W * Math.PI * 2;
                double[] p = {Math.cos(lat) * Math.cos(lon), Math.sin(lat), Math.cos(lat) * Math.sin(lon)};
                img.setPixelRGBA(x, y, abgr(paint.at(p, lat)));
            }
        }
        return img;
    }

    private static NativeImage square(int size, FlatPaint paint) {
        NativeImage img = new NativeImage(NativeImage.Format.RGBA, size, size, false);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                img.setPixelRGBA(x, y, abgr(paint.at((x + 0.5) / size * 2 - 1, (y + 0.5) / size * 2 - 1)));
            }
        }
        return img;
    }

    /** A radial strip: x runs from the inner edge to the outer one. */
    private static NativeImage strip(java.util.function.DoubleFunction<float[]> paint) {
        NativeImage img = new NativeImage(NativeImage.Format.RGBA, 512, 4, false);
        for (int x = 0; x < 512; x++) {
            int c = abgr(paint.apply((x + 0.5) / 512));
            for (int y = 0; y < 4; y++) img.setPixelRGBA(x, y, c);
        }
        return img;
    }

    private static int abgr(float[] c) {
        int r = (int) (Mth.clamp(c[0], 0, 1) * 255), g = (int) (Mth.clamp(c[1], 0, 1) * 255), b = (int) (Mth.clamp(c[2], 0, 1) * 255);
        int a = (int) (Mth.clamp(c.length > 3 ? c[3] : 1, 0, 1) * 255);
        return a << 24 | b << 16 | g << 8 | r;
    }

    // ------------------------------------------------------------------ noise

    private static final SimplexNoise N1 = new SimplexNoise(RandomSource.create(1)), N2 = new SimplexNoise(RandomSource.create(2)),
            N3 = new SimplexNoise(RandomSource.create(3));

    private static double fbm(SimplexNoise n, double x, double y, double z, int octaves) {
        double sum = 0, amp = 0.5, f = 1;
        for (int i = 0; i < octaves; i++) {
            sum += amp * n.getValue(x * f, y * f, z * f);
            f *= 2.03;
            amp *= 0.5;
        }
        return sum;
    }

    private static double ridged(SimplexNoise n, double x, double y, double z, int octaves) {
        double sum = 0, amp = 0.5, f = 1;
        for (int i = 0; i < octaves; i++) {
            sum += amp * (1 - Math.abs(n.getValue(x * f, y * f, z * f)));
            f *= 2.1;
            amp *= 0.5;
        }
        return sum;
    }

    private static float[] mix(float[] a, float[] b, double t) {
        float k = (float) Mth.clamp(t, 0, 1);
        return new float[]{Mth.lerp(k, a[0], b[0]), Mth.lerp(k, a[1], b[1]), Mth.lerp(k, a[2], b[2]), 1};
    }

    private static double smooth(double e0, double e1, double x) {
        double t = Mth.clamp((x - e0) / (e1 - e0), 0, 1);
        return t * t * (3 - 2 * t);
    }

    // ------------------------------------------------------------------ worlds

    private static float[] terra(double[] p, double lat) {
        double h = fbm(N1, p[0] * 1.4, p[1] * 1.4, p[2] * 1.4, 6) + 0.08;
        double moist = fbm(N2, p[0] * 2.2 + 30, p[1] * 2.2, p[2] * 2.2, 4);
        double polar = Math.abs(Math.sin(lat)) + 0.06 * fbm(N3, p[0] * 4, p[1] * 4, p[2] * 4, 3);
        float[] c;
        if (h < 0) {
            // seas of violet, darkening to indigo in the deeps
            c = mix(new float[]{0.30F, 0.10F, 0.52F}, new float[]{0.05F, 0.01F, 0.14F}, -h * 3);
        } else {
            // land that glows: teal growth and magenta spore-fields, obsidian ridges, crystal peaks
            float[] glow = {0.10F, 0.62F, 0.55F}, spore = {0.62F, 0.16F, 0.50F}, rock = {0.12F, 0.10F, 0.16F};
            c = mix(glow, spore, smooth(-0.05, 0.25, -moist + 0.1));
            c = mix(c, rock, smooth(0.22, 0.38, h));
            c = mix(c, new float[]{0.70F, 1.0F, 0.95F}, smooth(0.42, 0.5, h));
            c = mix(new float[]{0.85F, 0.72F, 0.35F}, c, smooth(0.0, 0.02, h)); // shores of gold
        }
        return mix(c, new float[]{0.96F, 0.74F, 0.90F}, smooth(0.86, 0.9, polar));
    }

    private static float[] clouds(double[] p, double lat) {
        double c = fbm(N3, p[0] * 2.4 + 7, p[1] * 3.4, p[2] * 2.4, 6) + 0.25 * ridged(N2, p[0] * 6, p[1] * 6, p[2] * 6, 3) - 0.12;
        return new float[]{0.82F, 1.0F, 0.86F, (float) (smooth(0.0, 0.32, c) * 0.85)};
    }

    /** A poisoned giant: bands of sickly green and black. */
    private static final float[][] GAS_BANDS = {{0.35F, 0.60F, 0.15F}, {0.12F, 0.18F, 0.08F}, {0.60F, 0.85F, 0.25F}, {0.07F, 0.10F, 0.06F}, {0.45F, 0.70F, 0.20F}};
    /** A world of crystal, violet and cyan. */
    private static final float[][] ICE_BANDS = {{0.55F, 0.35F, 0.95F}, {0.30F, 0.85F, 0.95F}, {0.75F, 0.60F, 1.0F}, {0.20F, 0.60F, 0.85F}};
    /** A crimson and gold giant. */
    private static final float[][] RINGED_BANDS = {{0.75F, 0.25F, 0.20F}, {0.55F, 0.15F, 0.18F}, {0.90F, 0.55F, 0.30F}, {0.45F, 0.10F, 0.15F}};

    private static float[] gas(double[] p, double lat, float[][] bands, boolean storm) {
        double turb = fbm(N1, p[0] * 1.6, p[1] * 1.6, p[2] * 1.6, 5);
        double v = lat * 9 + turb * 1.7 + 0.35 * fbm(N2, p[0] * 7, p[1] * 3, p[2] * 7, 3);
        double t = (Math.sin(v) * 0.5 + 0.5) * (bands.length - 1);
        int i = (int) Math.floor(t);
        float[] c = mix(bands[Mth.clamp(i, 0, bands.length - 1)], bands[Mth.clamp(i + 1, 0, bands.length - 1)], t - i);
        if (storm) {
            // a great storm: an oval of red, swirling
            double slat = -0.38, slon = 1.2;
            double lon = Math.atan2(p[2], p[0]);
            double dl = Mth.wrapDegrees(Math.toDegrees(lon - slon)) / 57.3, dt = lat - slat;
            double e = (dl * dl) / 0.05 + (dt * dt) / 0.012;
            if (e < 1) c = mix(c, mix(new float[]{0.80F, 0.12F, 0.70F}, new float[]{1.0F, 0.60F, 0.95F}, e + 0.2 * Math.sin(e * 18)), smooth(1, 0.5, e));
        }
        return c;
    }

    private static float[] lava(double[] p, double lat) {
        double crust = fbm(N2, p[0] * 3, p[1] * 3, p[2] * 3, 5);
        float[] c = mix(new float[]{0.06F, 0.07F, 0.10F}, new float[]{0.16F, 0.18F, 0.24F}, crust + 0.5);
        return mix(c, new float[]{0.06F, 0.20F, 0.45F}, lavaVein(p));
    }

    private static double lavaVein(double[] p) {
        double r = ridged(N1, p[0] * 2.6, p[1] * 2.6, p[2] * 2.6, 4);
        return smooth(0.80, 0.93, r);
    }

    /** What glows on its own: the molten veins, bright even on the night side. */
    private static float[] lavaGlow(double[] p, double lat) {
        double g = lavaVein(p);
        // cold fire: it burns blue
        return new float[]{(float) (g * 0.3), (float) (g * 0.7), (float) g, 1};
    }

    private static final double[][] CRATERS = craters();

    private static double[][] craters() {
        RandomSource r = RandomSource.create(99);
        double[][] out = new double[90][4];
        for (double[] c : out) {
            double x = r.nextGaussian(), y = r.nextGaussian(), z = r.nextGaussian(), l = Math.sqrt(x * x + y * y + z * z);
            c[0] = x / l;
            c[1] = y / l;
            c[2] = z / l;
            c[3] = 0.03 + Math.pow(r.nextDouble(), 3) * 0.22;
        }
        return out;
    }

    private static float[] moon(double[] p, double lat) {
        double shade = 0.52 + 0.14 * fbm(N1, p[0] * 3, p[1] * 3, p[2] * 3, 5) - 0.1 * smooth(0.3, 0.6, fbm(N2, p[0], p[1], p[2], 3) + 0.4);
        for (double[] c : CRATERS) {
            double ang = Math.acos(Mth.clamp(p[0] * c[0] + p[1] * c[1] + p[2] * c[2], -1, 1));
            double k = ang / c[3];
            if (k < 1.0) shade -= 0.16 * (1 - k * k);
            else if (k < 1.25) shade += 0.12 * (1 - (k - 1) / 0.25);
        }
        float s = (float) shade * 0.42F;
        return new float[]{s * 1.05F, s * 0.92F, s * 1.25F, 1}; // obsidian, faintly purple
    }

    private static float[] mars(double[] p, double lat) {
        // a world of bone, split by red fissures
        double h = fbm(N3, p[0] * 2, p[1] * 2, p[2] * 2, 5);
        float[] c = mix(new float[]{0.90F, 0.87F, 0.78F}, new float[]{0.66F, 0.62F, 0.55F}, smooth(-0.1, 0.3, h));
        double fissure = ridged(N1, p[0] * 3.2, p[1] * 3.2, p[2] * 3.2, 4);
        return mix(c, new float[]{0.62F, 0.04F, 0.07F}, smooth(0.86, 0.95, fissure));
    }

    /** An eyeball: veined white, and around the +X pole an iris of fibres with a black pupil. */
    private static float[] eye(double[] p, double lat) {
        double ang = Math.acos(Mth.clamp(p[0], -1, 1));
        double theta = Math.atan2(p[2], p[1]);
        if (ang < 0.15) return new float[]{0.01F, 0.0F, 0.01F, 1};
        if (ang < 0.46) {
            double radial = (ang - 0.15) / 0.31;
            double fibre = 0.5 + 0.5 * Math.sin(theta * 70 + 6 * N1.getValue(theta * 3, radial * 4, 0));
            float[] c = mix(new float[]{0.95F, 0.62F, 0.12F}, new float[]{0.18F, 0.62F, 0.32F}, radial);
            float k = (float) (0.55 + 0.45 * fibre);
            c = new float[]{c[0] * k, c[1] * k, c[2] * k, 1};
            return mix(c, new float[]{0.05F, 0.05F, 0.03F}, smooth(0.85, 1.0, radial));
        }
        float[] white = mix(new float[]{0.93F, 0.88F, 0.84F}, new float[]{0.80F, 0.62F, 0.60F}, (ang - 0.46) / 2.6);
        double vein = ridged(N2, p[0] * 5, p[1] * 5, p[2] * 5, 4);
        return mix(white, new float[]{0.62F, 0.08F, 0.10F}, smooth(0.86, 0.95, vein) * smooth(0.5, 1.2, ang));
    }

    private static float[] ring(double x) {
        double bands = 0.55 + 0.45 * N1.getValue(x * 40, 0.5, 0.5) + 0.2 * Math.sin(x * 120);
        double alpha = bands * smooth(0.0, 0.06, x) * smooth(1.0, 0.92, x);
        if (x > 0.6 && x < 0.66) alpha *= 0.08; // a gap
        float[] c = mix(new float[]{0.80F, 0.70F, 1.0F}, new float[]{0.45F, 0.35F, 0.80F}, x);
        return new float[]{c[0], c[1], c[2], (float) Mth.clamp(alpha, 0, 1)};
    }

    private static float[] accretion(double x, double y) {
        double r = Math.sqrt(x * x + y * y), a = Math.atan2(y, x);
        if (r > 1 || r < 0.32) return new float[]{0, 0, 0, 0};
        double t = (r - 0.32) / 0.68;
        double swirl = 0.55 + 0.45 * Math.sin(a * 3 - Math.log(r) * 9 + 3 * N1.getValue(x * 6, y * 6, 0));
        double heat = (1 - t) * (1 - t);
        float[] c = mix(new float[]{1.0F, 0.95F, 0.85F}, new float[]{0.95F, 0.35F, 0.08F}, t);
        float k = (float) ((0.25 + 0.75 * heat) * swirl);
        return new float[]{c[0] * k, c[1] * k, c[2] * k, 1};
    }

    private static float[] glow(double x, double y) {
        double r2 = x * x + y * y;
        double core = Math.exp(-r2 * 28) + 0.35 * Math.exp(-r2 * 6);
        double spikes = 0.25 * (Math.exp(-Math.abs(x) * 40) + Math.exp(-Math.abs(y) * 40)) * Math.max(0, 1 - Math.sqrt(r2));
        float v = (float) Mth.clamp(core + spikes, 0, 1);
        return new float[]{v, v, v, 1};
    }

    private static float[] nebula(double x, double y, int seed, float[] a, float[] b) {
        double r = Math.sqrt(x * x + y * y);
        double cloud = fbm(N1, x * 1.7 + seed, y * 1.7, seed * 0.37, 6) + 0.5 * ridged(N3, x * 2.5, y * 2.5 + seed, seed, 4) - 0.25;
        double density = Math.max(0, cloud) * smooth(1.0, 0.35, r);
        float[] c = mix(a, b, 0.5 + fbm(N2, x * 1.2, y * 1.2 + seed, 3, 3));
        float k = (float) Mth.clamp(density * 1.6, 0, 1);
        return new float[]{c[0] * k, c[1] * k, c[2] * k, 1};
    }

    private static float[] galaxy(double x, double y) {
        double r = Math.sqrt(x * x + y * y), a = Math.atan2(y, x);
        if (r > 1) return new float[]{0, 0, 0, 1};
        double arm = Math.cos(2 * (a - Math.log(r + 0.04) * 2.4));
        double dust = 0.7 + 0.3 * fbm(N1, x * 6, y * 6, 5, 4);
        double d = Math.exp(-r * 3.4) * (0.35 + 0.65 * Math.pow(Math.max(0, arm), 2)) * dust + Math.exp(-r * r * 70) * 1.2;
        float[] c = mix(new float[]{1.0F, 0.88F, 0.65F}, new float[]{0.6F, 0.75F, 1.0F}, smooth(0.05, 0.5, r));
        float k = (float) Mth.clamp(d, 0, 1) * (float) smooth(1.0, 0.8, r);
        return new float[]{c[0] * k, c[1] * k, c[2] * k, 1};
    }
}
