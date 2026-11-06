package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.beyond.BeyondAtlas;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Place;
import io.github.miguellopesdel.rangi.beyond.BeyondLook;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.Comparator;
import java.util.List;

/**
 * The client's side of the worlds of the beyond: given the atlas seed, it finds the places of
 * the space itself (to draw them where they hang), and which place the world it stands in is
 * (to give that world its sky).
 */
public final class ClientBeyond {
    /** Places are drawn out to this far. */
    private static final double RANGE = 30000;
    /** Smaller than this on screen (radians across), a place is not worth drawing. */
    private static final double SMALLEST = 0.0025;
    private static long atlas;
    private static boolean known;
    private static ResourceKey<Level> lastKey;
    private static Place lastPlace;
    private static BeyondLook lastLook;

    private ClientBeyond() {
    }

    public static void atlas(long seed) {
        atlas = seed;
        known = true;
        lastKey = null;
    }

    /** The place the world is, or null if it is not one of the beyond (or the seed is not known yet). */
    public static Place place(Level level) {
        if (!known || level == null) return null;
        if (level.dimension() != lastKey) {
            lastKey = level.dimension();
            lastPlace = BeyondAtlas.placeOf(atlas, lastKey.location());
            lastLook = lastPlace == null ? null : BeyondLook.of(lastPlace);
        }
        return lastPlace;
    }

    /** The place a dimension of the beyond is, by its id; null for any other (or seed not known yet). */
    public static Place placeOf(net.minecraft.resources.ResourceLocation id) {
        return known && id != null ? BeyondAtlas.placeOf(atlas, id) : null;
    }

    public static BeyondLook look(Level level) {
        return place(level) == null ? null : lastLook;
    }

    // ------------------------------------------------------------------ names over the places

    /** The sky's last view (camera turn only) and projection, kept to put the names on screen. */
    private static final Matrix4f VIEW = new Matrix4f(), PROJECTION = new Matrix4f();
    private static Vec3 viewFrom = Vec3.ZERO;
    private static long viewAt = -1;
    /** Names are shown over at most this many places, the nearest. */
    private static final int LABELS = 8;
    /** Places smaller than this on screen (radians across) get no name. */
    private static final double LABEL_SMALLEST = 0.004;

    static void rememberView(Matrix4f view, Matrix4f projection, Vec3 cam) {
        VIEW.set(view);
        PROJECTION.set(projection);
        viewFrom = cam;
        viewAt = net.minecraft.Util.getMillis();
    }

    /**
     * Over each place in sight in the space, its name and how far its edge is: the strange ones
     * and the worlds alike, so one knows where to fly.
     */
    static void renderLabels(net.minecraft.client.gui.GuiGraphics g, int width, int height) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (!known || mc.level == null || mc.options.hideGui || !io.github.miguellopesdel.rangi.firmament.Hyperspace.isSpace(mc.level)) return;
        if (net.minecraft.Util.getMillis() - viewAt > 500) return; // the sky has not been drawn lately
        List<Place> places = BeyondAtlas.near(atlas, viewFrom.x, viewFrom.z, RANGE);
        places.sort(Comparator.comparingDouble((Place p) -> p.centre().distanceToSqr(viewFrom)));
        Matrix4f both = new Matrix4f(PROJECTION).mul(VIEW);
        float scaleY = Math.abs(PROJECTION.m11());
        int shown = 0;
        for (Place p : places) {
            if (shown >= LABELS) break;
            Vec3 rel = p.centre().subtract(viewFrom);
            double d = rel.length();
            if (d < 1 || p.radius() / d < LABEL_SMALLEST) continue;
            Vec3 dir = rel.scale(10 / d);
            org.joml.Vector4f clip = both.transform(new org.joml.Vector4f((float) dir.x, (float) dir.y, (float) dir.z, 1));
            if (clip.w <= 0) continue;
            float nx = clip.x / clip.w, ny = clip.y / clip.w;
            if (Math.abs(nx) > 1.05F || Math.abs(ny) > 1.05F) continue;
            int sx = (int) ((nx * 0.5F + 0.5F) * width), sy = (int) ((1 - (ny * 0.5F + 0.5F)) * height);
            // just over its top edge, as it looks from here
            float across = (float) Math.asin(Math.min(1, p.radius() / d)) * scaleY * height / 2;
            int top = Math.max(12, sy - (int) across - 14);
            net.minecraft.network.chat.Component kind = net.minecraft.network.chat.Component.translatable("rangi.beyond.kind." + p.kind().id());
            net.minecraft.network.chat.Component name = p.bizarre() ? net.minecraft.network.chat.Component.translatable("rangi.beyond.twisted", kind) : kind;
            int edge = (int) Math.max(0, d - p.captureRadius());
            String far = String.format(java.util.Locale.ROOT, "%,d m", edge);
            int colour = 0xFF000000 | brighten(BeyondLook.of(p).sky());
            int w = Math.max(mc.font.width(name), mc.font.width(far));
            g.fill(sx - w / 2 - 3, top - 2, sx + w / 2 + 3, top + 19, 0x90000000);
            g.fill(sx - w / 2 - 3, top - 2, sx + w / 2 + 3, top - 1, colour);
            g.drawString(mc.font, name, sx - mc.font.width(name) / 2, top, 0xFFFFFFFF, true);
            g.drawString(mc.font, far, sx - mc.font.width(far) / 2, top + 10, 0xFFB8A8D0, false);
            ClientRevelation.diamond(g, sx, Math.min(height - 4, top + 24), 2, colour);
            shown++;
        }
    }

    private static int brighten(int rgb) {
        int r = (rgb >> 16) & 0xFF, gr = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        int max = Math.max(1, Math.max(r, Math.max(gr, b)));
        float k = 230.0F / max;
        return Math.min(255, (int) (r * k)) << 16 | Math.min(255, (int) (gr * k)) << 8 | Math.min(255, (int) (b * k));
    }

    /** Every place near enough to see, far ones first, around the camera at cam. */
    static void renderPlaces(Matrix4f m, Vec3 cam, float time) {
        if (!known) return;
        List<Place> places = BeyondAtlas.near(atlas, cam.x, cam.z, RANGE);
        places.sort(Comparator.comparingDouble((Place p) -> -p.centre().distanceToSqr(cam)));
        for (Place p : places) {
            Vec3 rel = p.centre().subtract(cam);
            double d = rel.length();
            if (p.radius() / d < SMALLEST) continue;
            BeyondRenderer.place(m, p, rel, time);
        }
    }
}
