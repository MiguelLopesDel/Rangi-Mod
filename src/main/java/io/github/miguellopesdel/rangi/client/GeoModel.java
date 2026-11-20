package io.github.miguellopesdel.rangi.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A model in the Bedrock geometry format (what the usual block-model editor saves for entities), drawn with its
 * texture. Every bone can be posed each frame on top of its rest pose: a rotation that replaces the rest one, a turn
 * after it, an offset, a scale, and whether it is drawn.
 *
 * <p>Read in the model's own frame: front +z, positions (x, y, -z) of the file's, and a file rotation [x, y, z] is
 * Rz(-z) Ry(-y) Rx(x), the way the editor shows it. Units are the file's pixels.</p>
 */
public final class GeoModel {
    /** One face: four corners (top left, bottom left, bottom right, top right as seen from outside). */
    private record Quad(float[] xyz, float[] uv, float nx, float ny, float nz, boolean glows) {
    }

    private static final class Bone {
        final String name;
        final int parent;
        final Vector3f pivot;
        final Quaternionf rest;
        final List<Quad> quads = new ArrayList<>();
        final List<Integer> children = new ArrayList<>();
        boolean glows;

        Bone(String name, int parent, Vector3f pivot, Quaternionf rest) {
            this.name = name;
            this.parent = parent;
            this.pivot = pivot;
            this.rest = rest;
        }
    }

    private final List<Bone> bones = new ArrayList<>();
    private final Map<String, Integer> byName = new HashMap<>();
    private final List<Integer> roots = new ArrayList<>();
    private final Quaternionf[] set;
    private final Quaternionf[] turn;
    private final Vector3f[] offset;
    private final Vector3f[] scale;
    private final boolean[] shown;
    /** Bones whose pose is kept as they are drawn (see {@link #capture}), and what was kept. */
    private int[] capturing = {};
    private final Map<Integer, Matrix4f> captured = new HashMap<>();

    private GeoModel(JsonObject geometry, NativeImage glow) {
        JsonObject description = geometry.getAsJsonObject("description");
        float tw = description.get("texture_width").getAsFloat(), th = description.get("texture_height").getAsFloat();
        JsonArray list = geometry.getAsJsonArray("bones");
        for (JsonElement e : list) byName.put(e.getAsJsonObject().get("name").getAsString(), byName.size());
        for (JsonElement e : list) {
            JsonObject b = e.getAsJsonObject();
            int parent = b.has("parent") ? byName.getOrDefault(b.get("parent").getAsString(), -1) : -1;
            Bone bone = new Bone(b.get("name").getAsString(), parent, ours(vec(b, "pivot")), rotation(vec(b, "rotation")));
            if (b.has("cubes")) for (JsonElement c : b.getAsJsonArray("cubes")) cube(bone, c.getAsJsonObject(), tw, th, glow);
            bone.glows = bone.quads.stream().anyMatch(Quad::glows);
            bones.add(bone);
        }
        for (int i = 0; i < bones.size(); i++) {
            int p = bones.get(i).parent;
            if (p >= 0) bones.get(p).children.add(i);
            else roots.add(i);
        }
        int n = bones.size();
        set = new Quaternionf[n];
        turn = new Quaternionf[n];
        offset = new Vector3f[n];
        scale = new Vector3f[n];
        shown = new boolean[n];
        for (int i = 0; i < n; i++) {
            turn[i] = new Quaternionf();
            offset[i] = new Vector3f();
            scale[i] = new Vector3f(1);
        }
        reset();
    }

    /** Reads a model and the glow texture that marks which of its faces give light. */
    public static GeoModel load(ResourceManager resources, ResourceLocation geometry, ResourceLocation glowTexture) throws IOException {
        JsonObject root;
        try (InputStream in = open(resources, geometry)) {
            root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        NativeImage glow = null;
        Optional<Resource> glowResource = resources.getResource(glowTexture);
        if (glowResource.isPresent()) {
            try (InputStream in = glowResource.get().open()) {
                glow = NativeImage.read(in);
            }
        }
        try {
            return read(root, glow);
        } finally {
            if (glow != null) glow.close();
        }
    }

    /** A model from its file's contents and its glow texture (may be null: then nothing glows). */
    static GeoModel read(JsonObject file, NativeImage glow) {
        return new GeoModel(file.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject(), glow);
    }

    private static InputStream open(ResourceManager resources, ResourceLocation location) throws IOException {
        return resources.getResource(location).orElseThrow(() -> new IOException("missing " + location)).open();
    }

    /** The bone of this name, or -1 (a model edited without it still draws; its pose is just skipped). */
    public int bone(String name) {
        return byName.getOrDefault(name, -1);
    }

    /** Every bone back to its rest pose, drawn. */
    public void reset() {
        for (int i = 0; i < bones.size(); i++) {
            set[i] = null;
            turn[i].identity();
            offset[i].zero();
            scale[i].set(1);
            shown[i] = true;
        }
    }

    /** Replaces the bone's rest rotation (in the model's frame, about its pivot). */
    public void set(int bone, Quaternionf rotation) {
        if (bone >= 0) set[bone] = rotation;
    }

    /** Turns the bone after its rest (or set) rotation, about its pivot. */
    public void turn(int bone, Quaternionf rotation) {
        if (bone >= 0) turn[bone].mul(rotation);
    }

    public void offset(int bone, float x, float y, float z) {
        if (bone >= 0) offset[bone].add(x, y, z);
    }

    public void scale(int bone, float x, float y, float z) {
        if (bone >= 0) scale[bone].mul(x, y, z);
    }

    public void show(int bone, boolean visible) {
        if (bone >= 0) shown[bone] = visible;
    }

    /** Keeps the pose of these bones as the next {@link #render} draws them: where they ended up this frame. */
    public void capture(int... bones) {
        capturing = bones;
        captured.clear();
    }

    /** The pose a captured bone was drawn with (its model pixels to the render's space), or null if it was not. */
    public Matrix4f captured(int bone) {
        return captured.get(bone);
    }

    /** The middle of a bone's lowest part (its hand, for an arm), in its own model pixels; zero for a bone without parts. */
    public Vector3f lowest(int bone) {
        if (bone < 0 || bones.get(bone).quads.isEmpty()) return new Vector3f();
        float bottom = Float.MAX_VALUE;
        for (Quad q : bones.get(bone).quads) for (int k = 0; k < 4; k++) bottom = Math.min(bottom, q.xyz[k * 3 + 1]);
        Vector3f sum = new Vector3f();
        int n = 0;
        for (Quad q : bones.get(bone).quads) {
            for (int k = 0; k < 4; k++) {
                if (q.xyz[k * 3 + 1] > bottom + 1.5F) continue;
                sum.add(q.xyz[k * 3], q.xyz[k * 3 + 1], q.xyz[k * 3 + 2]);
                n++;
            }
        }
        return sum.div(Math.max(1, n));
    }

    /** Every bone whose name ends so. */
    public List<Integer> bonesEndingWith(String suffix) {
        List<Integer> found = new ArrayList<>();
        for (int i = 0; i < bones.size(); i++) if (bones.get(i).name.endsWith(suffix)) found.add(i);
        return found;
    }

    /** Draws the model; with {@code glowOnly}, just the faces its glow texture lights (for an emissive pass). */
    public void render(PoseStack pose, VertexConsumer out, int light, int overlay, boolean glowOnly) {
        render(pose, out, light, overlay, glowOnly, 255);
    }

    /** As {@link #render(PoseStack, VertexConsumer, int, int, boolean)}, its colours dimmed to {@code bright} of 255. */
    public void render(PoseStack pose, VertexConsumer out, int light, int overlay, boolean glowOnly, int bright) {
        for (int root : roots) render(root, pose, out, light, overlay, glowOnly, bright);
    }

    private void render(int i, PoseStack pose, VertexConsumer out, int light, int overlay, boolean glowOnly, int bright) {
        Vector3f s = scale[i];
        if (!shown[i] || Math.abs(s.x) < 1e-4F || Math.abs(s.y) < 1e-4F || Math.abs(s.z) < 1e-4F) return;
        Bone bone = bones.get(i);
        pose.pushPose();
        Vector3f p = bone.pivot, o = offset[i];
        pose.translate(o.x + p.x, o.y + p.y, o.z + p.z);
        pose.mulPose(set[i] != null ? set[i] : bone.rest);
        pose.mulPose(turn[i]);
        pose.scale(s.x, s.y, s.z);
        pose.translate(-p.x, -p.y, -p.z);
        for (int c : capturing) if (c == i) captured.put(i, new Matrix4f(pose.last().pose()));
        if (!glowOnly || bone.glows) {
            Matrix4f m = pose.last().pose();
            Matrix3f n = pose.last().normal();
            for (Quad q : bone.quads) {
                if (glowOnly && !q.glows) continue;
                for (int k = 0; k < 4; k++) {
                    out.vertex(m, q.xyz[k * 3], q.xyz[k * 3 + 1], q.xyz[k * 3 + 2]).color(bright, bright, bright, 255)
                            .uv(q.uv[k * 2], q.uv[k * 2 + 1]).overlayCoords(overlay).uv2(light)
                            .normal(n, q.nx, q.ny, q.nz).endVertex();
                }
            }
        }
        for (int child : bone.children) render(child, pose, out, light, overlay, glowOnly, bright);
        pose.popPose();
    }

    // --- reading ---

    /** Per face: the axis of its normal and its sign, then the axes and signs of its texture's right and down. */
    private static final String[] FACES = {"north", "south", "east", "west", "up", "down"};
    private static final int[][] AXES = {{2, 1, 0, 1, 1, -1}, {2, -1, 0, -1, 1, -1}, {0, 1, 2, -1, 1, -1},
            {0, -1, 2, 1, 1, -1}, {1, 1, 0, 1, 2, 1}, {1, -1, 0, 1, 2, -1}};

    private static void cube(Bone bone, JsonObject c, float tw, float th, NativeImage glow) {
        float[] origin = vec(c, "origin"), size = vec(c, "size");
        float inflate = c.has("inflate") ? c.get("inflate").getAsFloat() : 0;
        float[] lo = {origin[0] - inflate, origin[1] - inflate, -(origin[2] + size[2]) - inflate};
        float[] dim = {size[0] + 2 * inflate, size[1] + 2 * inflate, size[2] + 2 * inflate};
        Matrix4f local = new Matrix4f();
        if (c.has("rotation")) {
            Vector3f q = ours(vec(c, "pivot"));
            local.translate(q).rotate(rotation(vec(c, "rotation"))).translate(-q.x, -q.y, -q.z);
        }
        Map<String, float[]> uvs = c.has("uv") && c.get("uv").isJsonArray() ? boxUv(vec(c, "uv"), size, c.has("mirror") && c.get("mirror").getAsBoolean()) : faceUv(c);
        for (int f = 0; f < 6; f++) {
            float[] uv = uvs.get(FACES[f]);
            if (uv == null) continue;
            int[] ax = AXES[f];
            float[] xyz = new float[12], tex = new float[8];
            // top left, bottom left, bottom right, top right: anticlockwise from outside
            float[][] corners = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
            Vector3f point = new Vector3f();
            for (int k = 0; k < 4; k++) {
                float fu = corners[k][0], fv = corners[k][1];
                float[] at = new float[3];
                at[ax[0]] = ax[1] > 0 ? lo[ax[0]] + dim[ax[0]] : lo[ax[0]];
                at[ax[2]] = lo[ax[2]] + (ax[3] > 0 ? fu : 1 - fu) * dim[ax[2]];
                at[ax[4]] = lo[ax[4]] + (ax[5] > 0 ? fv : 1 - fv) * dim[ax[4]];
                local.transformPosition(point.set(at[0], at[1], at[2]));
                xyz[k * 3] = point.x;
                xyz[k * 3 + 1] = point.y;
                xyz[k * 3 + 2] = point.z;
                tex[k * 2] = (uv[0] + fu * uv[2]) / tw;
                tex[k * 2 + 1] = (uv[1] + fv * uv[3]) / th;
            }
            Vector3f normal = new Vector3f();
            normal.setComponent(ax[0], ax[1]);
            local.transformDirection(normal).normalize();
            bone.quads.add(new Quad(xyz, tex, normal.x, normal.y, normal.z, lit(glow, uv, tw, th)));
        }
    }

    /** Whether any texel of this face's part of the glow texture gives light. */
    private static boolean lit(NativeImage glow, float[] uv, float tw, float th) {
        if (glow == null) return false;
        float sx = glow.getWidth() / tw, sy = glow.getHeight() / th;
        int x0 = (int) Math.floor(Math.min(uv[0], uv[0] + uv[2]) * sx), x1 = (int) Math.ceil(Math.max(uv[0], uv[0] + uv[2]) * sx);
        int y0 = (int) Math.floor(Math.min(uv[1], uv[1] + uv[3]) * sy), y1 = (int) Math.ceil(Math.max(uv[1], uv[1] + uv[3]) * sy);
        for (int x = Math.max(0, x0); x < Math.min(glow.getWidth(), x1); x++) {
            for (int y = Math.max(0, y0); y < Math.min(glow.getHeight(), y1); y++) {
                int abgr = glow.getPixelRGBA(x, y);
                if ((abgr >>> 24) != 0 && (abgr & 0xffffff) != 0) return true;
            }
        }
        return false;
    }

    private static Map<String, float[]> faceUv(JsonObject c) {
        Map<String, float[]> uvs = new HashMap<>();
        if (!c.has("uv")) return uvs;
        JsonObject faces = c.getAsJsonObject("uv");
        for (String face : FACES) {
            if (!faces.has(face)) continue;
            JsonObject f = faces.getAsJsonObject(face);
            float[] at = vec(f, "uv"), size = f.has("uv_size") ? vec(f, "uv_size") : new float[]{0, 0};
            uvs.put(face, new float[]{at[0], at[1], size[0], size[1]});
        }
        return uvs;
    }

    /** The classic unwrapped box: a strip of sides under the top and bottom. */
    private static Map<String, float[]> boxUv(float[] at, float[] size, boolean mirror) {
        float u = at[0], v = at[1], w = size[0], h = size[1], d = size[2];
        Map<String, float[]> uvs = new HashMap<>();
        uvs.put("east", new float[]{u, v + d, d, h});
        uvs.put("north", new float[]{u + d, v + d, w, h});
        uvs.put("west", new float[]{u + d + w, v + d, d, h});
        uvs.put("south", new float[]{u + 2 * d + w, v + d, w, h});
        uvs.put("up", new float[]{u + d, v, w, d});
        uvs.put("down", new float[]{u + d + w, v + d, w, -d});
        if (mirror) {
            for (float[] f : uvs.values()) {
                f[0] += f[2];
                f[2] = -f[2];
            }
            float[] east = uvs.get("east");
            uvs.put("east", uvs.get("west"));
            uvs.put("west", east);
        }
        return uvs;
    }

    private static float[] vec(JsonObject o, String key) {
        if (!o.has(key)) return new float[]{0, 0, 0};
        JsonArray a = o.getAsJsonArray(key);
        float[] v = new float[a.size()];
        for (int i = 0; i < v.length; i++) v[i] = a.get(i).getAsFloat();
        return v;
    }

    private static Vector3f ours(float[] v) {
        return new Vector3f(v[0], v[1], -v[2]);
    }

    private static Quaternionf rotation(float[] r) {
        return new Quaternionf().rotateZ((float) Math.toRadians(-r[2])).rotateY((float) Math.toRadians(-r[1])).rotateX((float) Math.toRadians(r[0]));
    }
}
