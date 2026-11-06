package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Measures rendered body surfaces at the grip bands, including armour and animated models. */
public final class GripContact {
    static final class Profile {
        final double span;
        final double samplingHalf;
        final double bodyHeight;
        final double handWidth;
        final double lift;
        final double[][] bands = new double[4][4];
        Profile(double width, double height) {
            bodyHeight = height;
            span = Math.max(3.2, height * 1.05);
            handWidth = Math.max(1.8, width * 1.65);
            lift = span * .4 - height * .35 + Math.max(0, .8 - height) * .35;
            samplingHalf = Math.max(span * .1, fingerRadius());
            for (int i = 0; i < 4; i++) {
                double w = Math.abs(band(i)) > height * .5 + samplingHalf ? 0 : width;
                bands[i][0] = bands[i][2] = -w * .5;
                bands[i][1] = bands[i][3] = w * .5;
            }
        }
        double width() {
            double width = .05;
            for (double[] b : bands) width = Math.max(width, b[1] - b[0]);
            return width;
        }
        double back() {
            double back = -Double.MAX_VALUE;
            for (double[] b : bands) back = Math.max(back, b[3]);
            return back;
        }
        double fingerRadius() { return Math.max(span * .078, handWidth * .12); }
        double band(int finger) { return span * (.32 - finger * .215) - lift; }
        double palmThickness() { return handWidth * .13; }
    }

    private static final Map<Entity, Profile> PROFILES = new WeakHashMap<>();
    private static final Map<Entity, Sample> ACTIVE = new IdentityHashMap<>();
    private GripContact() { }
    public static void clear() { PROFILES.clear(); ACTIVE.clear(); }
    static Profile profile(Entity entity) {
        return PROFILES.computeIfAbsent(entity, e -> new Profile(e.getBbWidth(), e.getBbHeight()));
    }
    public static void begin(Entity entity, Matrix4f handToView) {
        ACTIVE.put(entity, new Sample(entity, new Matrix4f(handToView).invert()));
    }
    public static void end(Entity entity) {
        FistGrip.end(entity);
        Sample sample = ACTIVE.remove(entity);
        if (sample != null) sample.finish(entity);
    }
    public static MultiBufferSource wrap(Entity entity, MultiBufferSource buffers) {
        // a creature held in a fist is measured as it is drawn, for the fist to close on its body
        MultiBufferSource fist = FistGrip.wrap(entity, buffers);
        if (fist != null) return fist;
        Sample sample = ACTIVE.get(entity);
        if (sample == null) return buffers;
        return type -> type.format() == DefaultVertexFormat.NEW_ENTITY
                ? new Measuring(buffers.getBuffer(type), sample) : buffers.getBuffer(type);
    }

    static final class Sample {
        final Matrix4f inverse;
        final Profile profile;
        final boolean[] found = new boolean[4];
        Sample(Entity entity, Matrix4f inverse) { this(new Profile(entity.getBbWidth(), entity.getBbHeight()), inverse); }
        Sample(Profile profile, Matrix4f inverse) {
            this.profile = profile; this.inverse = inverse;
            for (double[] b : profile.bands) { b[0] = b[2] = Double.POSITIVE_INFINITY; b[1] = b[3] = Double.NEGATIVE_INFINITY; }
        }
        void point(int band, double x, double z) {
            double[] b = profile.bands[band];
            b[0] = Math.min(b[0], x); b[1] = Math.max(b[1], x);
            b[2] = Math.min(b[2], -z); b[3] = Math.max(b[3], -z);
            found[band] = true;
        }
        void edge(Vector3f a, Vector3f b) {
            double half = profile.samplingHalf;
            for (int i = 0; i < 4; i++) {
                double lo = profile.band(i) - half, hi = profile.band(i) + half;
                if (Math.max(a.y, b.y) < lo || Math.min(a.y, b.y) > hi) continue;
                if (a.y >= lo && a.y <= hi) point(i, a.x, a.z);
                if (Math.abs(b.y - a.y) < 1e-8) continue;
                for (int boundary = 0; boundary < 2; boundary++) {
                    double y = boundary == 0 ? lo : hi;
                    double t = (y - a.y) / (b.y - a.y);
                    if (t >= 0 && t <= 1) point(i, a.x + (b.x - a.x) * t, a.z + (b.z - a.z) * t);
                }
            }
        }
        void finish(Entity entity) {
            Profile fallback = new Profile(entity.getBbWidth(), entity.getBbHeight());
            for (int i = 0; i < 4; i++) if (!found[i]) profile.bands[i] = fallback.bands[i];
            PROFILES.put(entity, profile);
        }
    }

    private static final class Measuring implements VertexConsumer {
        final VertexConsumer delegate;
        final Sample sample;
        final Vector3f[] quad = {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
        int used;
        Measuring(VertexConsumer delegate, Sample sample) { this.delegate = delegate; this.sample = sample; }
        void measure(double x, double y, double z) {
            sample.inverse.transformPosition(quad[used].set((float)x, (float)y, (float)z));
            if (++used == 4) {
                for (int i = 0; i < 4; i++) sample.edge(quad[i], quad[(i + 1) % 4]);
                used = 0;
            }
        }
        public VertexConsumer vertex(double x,double y,double z) { measure(x,y,z); delegate.vertex(x,y,z); return this; }
        public VertexConsumer color(int r,int g,int b,int a) { delegate.color(r,g,b,a); return this; }
        public VertexConsumer uv(float u,float v) { delegate.uv(u,v); return this; }
        public VertexConsumer overlayCoords(int u,int v) { delegate.overlayCoords(u,v); return this; }
        public VertexConsumer uv2(int u,int v) { delegate.uv2(u,v); return this; }
        public VertexConsumer normal(float x,float y,float z) { delegate.normal(x,y,z); return this; }
        public void endVertex() { delegate.endVertex(); }
        public void defaultColor(int r,int g,int b,int a) { delegate.defaultColor(r,g,b,a); }
        public void unsetDefaultColor() { delegate.unsetDefaultColor(); }
        public void vertex(float x,float y,float z,float r,float g,float b,float a,float u,float v,int overlay,int light,float nx,float ny,float nz) {
            measure(x,y,z); delegate.vertex(x,y,z,r,g,b,a,u,v,overlay,light,nx,ny,nz);
        }
    }
}
