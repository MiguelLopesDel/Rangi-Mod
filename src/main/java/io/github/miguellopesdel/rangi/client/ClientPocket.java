package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.PocketEntriesPacket;
import io.github.miguellopesdel.rangi.network.PocketRiftPacket;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Client side of the pocket: the synced index (searched and paged here) and the rift itself. */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
public final class ClientPocket {
    /** One kind in the pocket, as this client knows it. */
    public static final class Entry {
        public final int id;
        public ItemStack proto;
        public long count;
        private String haystack;

        Entry(int id, ItemStack proto, long count) {
            this.id = id;
            this.proto = proto;
            this.count = count;
        }

        /** Everything a search can match, in this client's language: name, id, enchantments. */
        String haystack() {
            if (haystack == null) {
                StringBuilder b = new StringBuilder();
                b.append(proto.getHoverName().getString()).append('\n');
                var key = ForgeRegistries.ITEMS.getKey(proto.getItem());
                if (key != null) {
                    b.append(key).append('\n').append('@').append(key.getNamespace()).append('\n');
                }
                EnchantmentHelper.getEnchantments(proto).forEach((e, lvl) -> b.append(e.getFullname(lvl).getString()).append('\n'));
                haystack = b.toString().toLowerCase(Locale.ROOT);
            }
            return haystack;
        }
    }

    private static final Map<Integer, Entry> ENTRIES = new HashMap<>();
    private static List<Entry> view = List.of();
    private static String query = "";
    private static boolean dirty = true;
    private static long total;

    /** Rifts open beside players: entity id -> ticks since opened (negative while closing). */
    private static final Map<Integer, float[]> RIFTS = new HashMap<>();
    private static Object world;

    private ClientPocket() {
    }

    // ------------------------------------------------------------------ index

    public static void accept(PocketEntriesPacket packet) {
        if (packet.reset()) {
            ENTRIES.clear();
        }
        for (PocketEntriesPacket.Line line : packet.lines()) {
            if (line.count() <= 0) {
                ENTRIES.remove(line.id());
                continue;
            }
            Entry e = ENTRIES.get(line.id());
            if (e == null) {
                ENTRIES.put(line.id(), new Entry(line.id(), line.proto(), line.count()));
            } else {
                e.count = line.count();
                if (!line.proto().isEmpty()) {
                    e.proto = line.proto();
                    e.haystack = null;
                }
            }
        }
        dirty = true;
    }

    public static void search(String text) {
        String q = text.trim().toLowerCase(Locale.ROOT);
        if (!q.equals(query)) {
            query = q;
            dirty = true;
        }
    }

    /** Filtered and sorted: most first, then by name. */
    public static List<Entry> view() {
        if (dirty) {
            dirty = false;
            String[] tokens = query.isEmpty() ? new String[0] : query.split("\\s+");
            List<Entry> out = new ArrayList<>();
            long sum = 0;
            for (Entry e : ENTRIES.values()) {
                sum = sum + e.count < sum ? Long.MAX_VALUE : sum + e.count;
                boolean ok = true;
                for (String t : tokens) {
                    if (!e.haystack().contains(t)) {
                        ok = false;
                        break;
                    }
                }
                if (ok) {
                    out.add(e);
                }
            }
            out.sort(Comparator.comparingLong((Entry e) -> -e.count).thenComparing(e -> e.proto.getHoverName().getString()));
            view = out;
            total = sum;
        }
        return view;
    }

    public static int kinds() {
        return ENTRIES.size();
    }

    public static long total() {
        view();
        return total;
    }

    /** 1234 -> 1.2K ... up to 9.2E (2^63 - 1). */
    public static String compact(long n) {
        if (n < 1000) {
            return Long.toString(n);
        }
        String[] units = {"K", "M", "B", "T", "P", "E"};
        double v = n;
        int u = -1;
        while (v >= 1000 && u < units.length - 1) {
            v /= 1000;
            u++;
        }
        return (v < 10 ? String.format(Locale.ROOT, "%.1f", v) : String.format(Locale.ROOT, "%.0f", v)) + units[u];
    }

    // ------------------------------------------------------------------ rift

    public static void rift(PocketRiftPacket packet) {
        sync();
        float[] state = RIFTS.get(packet.playerId());
        if (packet.open()) {
            RIFTS.put(packet.playerId(), new float[]{state != null && state[0] > 0 ? state[0] : 0.0F, 1});
        } else if (state != null) {
            state[1] = 0; // closing: shrinks away
        }
    }

    private static void sync() {
        var level = Minecraft.getInstance().level;
        if (world != level) {
            world = level;
            RIFTS.clear();
        }
    }

    /** 0..1: how far open a player's rift is. */
    private static float openness(int id, float partial) {
        float[] s = RIFTS.get(id);
        if (s == null) {
            return 0;
        }
        float t = Mth.clamp((s[0] + (s[1] > 0 ? partial : -partial)) / 6.0F, 0, 1);
        return t * t * (3 - 2 * t);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        sync();
        var level = Minecraft.getInstance().level;
        RIFTS.entrySet().removeIf(e -> {
            float[] s = e.getValue();
            s[0] = s[1] > 0 ? Math.min(6, s[0] + 1) : s[0] - 1;
            return s[0] <= 0 && s[1] == 0 || level == null || level.getEntity(e.getKey()) == null;
        });
    }

    /** The right arm reaches sideways into the rift (called from HumanoidModel.setupAnim). */
    public static void poseArm(HumanoidModel<?> model, LivingEntity entity, float ageInTicks) {
        float open = openness(entity.getId(), ageInTicks - entity.tickCount);
        if (open <= 0.001F || !(entity instanceof Player)) {
            return;
        }
        float rummage = Mth.sin(ageInTicks * 0.35F) * 0.12F;
        model.rightArm.xRot = Mth.lerp(open, model.rightArm.xRot, -0.25F + rummage);
        model.rightArm.yRot = Mth.lerp(open, model.rightArm.yRot, 0.1F);
        model.rightArm.zRot = Mth.lerp(open, model.rightArm.zRot, 1.35F + rummage * 0.5F);
    }

    /** Where a player's rift hangs: at arm's reach on the right, chest high. */
    private static Vec3 riftCentre(Player p, float partial) {
        float yaw = (float) Math.toRadians(Mth.rotLerp(partial, p.yBodyRotO, p.yBodyRot));
        Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        return p.getPosition(partial).add(right.scale(0.95 * p.getScale())).add(0, 1.15 * p.getScale(), 0);
    }

    public static void render(PoseStack poseStack, Camera camera, float partial) {
        var mc = Minecraft.getInstance();
        if (RIFTS.isEmpty() || mc.level == null) {
            return;
        }
        var buffers = mc.renderBuffers().bufferSource();
        Matrix4f m = poseStack.last().pose();
        Vec3 cam = camera.getPosition();
        Vector3f left = camera.getLeftVector();
        Vec3 side = new Vec3(left.x(), 0, left.z());
        if (side.lengthSqr() < 1e-4) {
            side = new Vec3(1, 0, 0);
        }
        side = side.normalize();
        float time = mc.level.getGameTime() + partial;
        for (int id : RIFTS.keySet()) {
            if (!(mc.level.getEntity(id) instanceof Player p)) {
                continue;
            }
            float open = openness(id, partial);
            if (open <= 0.001F) {
                continue;
            }
            Vec3 c = riftCentre(p, partial).subtract(cam);
            float h = 1.5F * open, w = 0.42F * open;
            int n = 18;
            Vec3[] l = new Vec3[n + 1], r = new Vec3[n + 1];
            for (int i = 0; i <= n; i++) {
                float t = i / (float) n;
                float jag = 1 + 0.18F * Mth.sin(t * 23 + time * 0.35F) + 0.08F * Mth.sin(t * 51 - time * 0.6F);
                float half = (float) (w * Math.pow(Mth.sin(t * Mth.PI), 0.7) * jag);
                float shift = 0.05F * Mth.sin(t * 9 + time * 0.2F) * open;
                Vec3 mid = c.add(side.scale(shift)).add(0, (t - 0.5F) * h, 0);
                l[i] = mid.add(side.scale(half));
                r[i] = mid.subtract(side.scale(half));
            }
            // The inside is the End's own starfield (screen-space cosmic shader).
            VertexConsumer inside = buffers.getBuffer(RenderType.endGateway());
            for (int i = 0; i < n; i++) {
                put(inside, m, l[i]);
                put(inside, m, r[i]);
                put(inside, m, r[i + 1]);
                put(inside, m, l[i + 1]);
            }
            buffers.endBatch(RenderType.endGateway());
            // A violet, flickering rim on both edges.
            VertexConsumer rim = buffers.getBuffer(RenderType.lightning());
            float flicker = 0.75F + 0.25F * Mth.sin(time * 1.3F);
            for (int i = 0; i < n; i++) {
                edge(rim, m, l[i], l[i + 1], side.scale(0.05 * open), flicker);
                edge(rim, m, r[i], r[i + 1], side.scale(-0.05 * open), flicker);
            }
            buffers.endBatch(RenderType.lightning());
        }
    }

    private static void put(VertexConsumer vc, Matrix4f m, Vec3 p) {
        vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).endVertex();
    }

    private static void edge(VertexConsumer vc, Matrix4f m, Vec3 a, Vec3 b, Vec3 out, float k) {
        int alpha = (int) (200 * k);
        vc.vertex(m, (float) a.x, (float) a.y, (float) a.z).color(210, 150, 255, alpha).endVertex();
        vc.vertex(m, (float) b.x, (float) b.y, (float) b.z).color(210, 150, 255, alpha).endVertex();
        vc.vertex(m, (float) (b.x + out.x), (float) b.y, (float) (b.z + out.z)).color(120, 40, 255, 0).endVertex();
        vc.vertex(m, (float) (a.x + out.x), (float) a.y, (float) (a.z + out.z)).color(120, 40, 255, 0).endVertex();
    }
}
