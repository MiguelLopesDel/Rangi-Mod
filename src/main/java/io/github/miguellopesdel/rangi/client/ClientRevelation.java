package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.network.RevelationCatalogPacket;
import io.github.miguellopesdel.rangi.network.RevelationGuidePacket;
import io.github.miguellopesdel.rangi.network.RevelationInfoPacket;
import io.github.miguellopesdel.rangi.network.RevelationRevealPacket;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What Revelation shows the caster: blocks lit through the ground, a beam standing over what was
 * found, and a compass strip at the top of the screen pointing to it.
 */
public final class ClientRevelation {
    /** The guide lets go once you are this close (horizontally) to what it points at. */
    private static final double ARRIVE = 4.0, ARRIVE_LOOSE = 12.0;
    /** A beam farther than this is drawn closer, along the same line, so it is never cut off. */
    private static final double BEAM_PROXY = 160.0;
    private static final int FADE_IN = 10, FADE_OUT = 40;

    // ---- revealed blocks
    private static long[] revealed = new long[0];
    private static int[] colors = new int[0];
    private static final LongOpenHashSet REVEALED_SET = new LongOpenHashSet();
    private static long revealStart, revealEnd;

    // ---- guide
    private record Guide(ResourceLocation dimension, Vec3 pos, Component label, boolean exact) { }
    private static Guide guide;

    // ---- search screen data
    static Set<ResourceLocation> structures = new HashSet<>();
    static List<ResourceLocation> structureList = List.of();
    static Set<ResourceLocation> naturalMobs = new HashSet<>();
    static Set<ResourceLocation> droppedItems = new HashSet<>();
    /** Players online when the search was opened (id player:<uuid>, name). */
    static List<ResourceLocation> players = List.of();
    static List<String> playerNames = List.of();
    private static final Map<String, List<Component>> INFO = new HashMap<>();

    private ClientRevelation() {
    }

    private static long now() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? 0 : mc.level.getGameTime();
    }

    // ------------------------------------------------------------------ packets

    public static void open(RevelationCatalogPacket packet) {
        structureList = packet.structures();
        structures = new HashSet<>(packet.structures());
        naturalMobs = new HashSet<>(packet.naturalMobs());
        droppedItems = new HashSet<>(packet.droppedItems());
        players = packet.players();
        playerNames = packet.playerNames();
        INFO.clear();
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null || mc.screen instanceof RevelationScreen) mc.setScreen(new RevelationScreen(packet.kind()));
    }

    public static void info(RevelationInfoPacket packet) {
        INFO.put(packet.kind() + "|" + packet.id(), packet.lines());
    }

    static List<Component> info(int kind, ResourceLocation id) {
        return INFO.get(kind + "|" + id);
    }

    public static void reveal(RevelationRevealPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        revealed = packet.positions();
        colors = new int[revealed.length];
        REVEALED_SET.clear();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i < revealed.length; i++) {
            REVEALED_SET.add(revealed[i]);
            p.set(revealed[i]);
            int c = 0;
            if (mc.level != null) {
                BlockState state = mc.level.getBlockState(p);
                c = state.getMapColor(mc.level, p).col;
            }
            colors[i] = c == 0 ? RangiAbility.REVELATION.color : brighten(c);
        }
        revealStart = now();
        revealEnd = revealStart + packet.ticks();
    }

    public static void guide(RevelationGuidePacket packet) {
        guide = packet.clears() ? null : new Guide(packet.dimension(), packet.pos(), packet.label(), packet.exact());
    }

    /** Map colours are dull; lift them so they glow. */
    private static int brighten(int rgb) {
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        int max = Math.max(1, Math.max(r, Math.max(g, b)));
        float k = Math.min(255.0F / max, 2.2F);
        r = Math.min(255, (int) (r * k + 30));
        g = Math.min(255, (int) (g * k + 30));
        b = Math.min(255, (int) (b * k + 30));
        return (r << 16) | (g << 8) | b;
    }

    // ------------------------------------------------------------------ tick

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            revealed = new long[0];
            REVEALED_SET.clear();
            guide = null;
            return;
        }
        if (revealed.length > 0 && now() > revealEnd) {
            revealed = new long[0];
            REVEALED_SET.clear();
        }
        if (guide != null && guide.dimension().equals(mc.level.dimension().location())) {
            Vec3 me = mc.player.position();
            double h = Math.hypot(guide.pos().x - me.x, guide.pos().z - me.z);
            double near = guide.exact() ? ARRIVE : ARRIVE_LOOSE;
            if (h < near && (Math.abs(guide.pos().y - me.y) < 8 || !guide.exact())) {
                mc.player.displayClientMessage(Component.translatable("rangi.revelation.guide.arrived", guide.label()), true);
                mc.player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.0F, 1.4F);
                guide = null;
            }
        }
    }

    // ------------------------------------------------------------------ world

    public static void render(PoseStack pose, Camera camera, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        float time = now() + partial;
        Vec3 cam = camera.getPosition();
        if (revealed.length > 0) renderRevealed(pose, buffers, cam, time);
        if (guide != null && guide.dimension().equals(mc.level.dimension().location())) renderBeam(pose, buffers, cam, time);
    }

    private static void renderRevealed(PoseStack pose, MultiBufferSource.BufferSource buffers, Vec3 cam, float time) {
        Minecraft mc = Minecraft.getInstance();
        float life = Math.min(1.0F, (time - revealStart) / FADE_IN) * Mth.clamp((revealEnd - time) / FADE_OUT, 0.0F, 1.0F);
        if (life <= 0) return;
        float pulse = 0.8F + 0.2F * Mth.sin(time * 0.15F);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        Matrix4f m = pose.last().pose();
        VertexConsumer glow = buffers.getBuffer(RevelationRenderTypes.GLOW);
        for (int i = 0; i < revealed.length; i++) {
            p.set(revealed[i]);
            if (mc.level.getBlockState(p).isAir()) continue; // mined since
            float fade = fade(p, cam) * life * pulse;
            int c = colors[i];
            float r = ((c >> 16) & 255) / 255F, g = ((c >> 8) & 255) / 255F, b = (c & 255) / 255F;
            float x = (float) (p.getX() - cam.x), y = (float) (p.getY() - cam.y), z = (float) (p.getZ() - cam.z);
            for (Direction d : Direction.values()) {
                if (REVEALED_SET.contains(p.relative(d).asLong())) continue; // inner faces stay dark
                face(glow, m, x, y, z, d, r, g, b, 0.22F * fade);
            }
        }
        buffers.endBatch(RevelationRenderTypes.GLOW);
        VertexConsumer edges = buffers.getBuffer(RevelationRenderTypes.EDGES);
        for (int i = 0; i < revealed.length; i++) {
            p.set(revealed[i]);
            if (mc.level.getBlockState(p).isAir()) continue;
            float fade = fade(p, cam) * life * pulse;
            int c = colors[i];
            double x = p.getX() - cam.x, y = p.getY() - cam.y, z = p.getZ() - cam.z;
            LevelRenderer.renderLineBox(pose, edges, x + 0.02, y + 0.02, z + 0.02, x + 0.98, y + 0.98, z + 0.98,
                    ((c >> 16) & 255) / 255F, ((c >> 8) & 255) / 255F, (c & 255) / 255F, 0.9F * fade);
        }
        buffers.endBatch(RevelationRenderTypes.EDGES);
    }

    /** Near blocks shine fully; far ones dim, so the closest stand out. */
    private static float fade(BlockPos p, Vec3 cam) {
        double d = Math.sqrt(p.distToCenterSqr(cam));
        return (float) Mth.clamp(1.15 - d / 180.0, 0.3, 1.0);
    }

    private static void face(VertexConsumer vc, Matrix4f m, float x, float y, float z, Direction d, float r, float g, float b, float a) {
        float x0 = x, y0 = y, z0 = z, x1 = x + 1, y1 = y + 1, z1 = z + 1;
        switch (d) {
            case DOWN -> quad(vc, m, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r, g, b, a);
            case UP -> quad(vc, m, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, r, g, b, a);
            case NORTH -> quad(vc, m, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, r, g, b, a);
            case SOUTH -> quad(vc, m, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, b, a);
            case WEST -> quad(vc, m, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r, g, b, a);
            case EAST -> quad(vc, m, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, r, g, b, a);
        }
    }

    private static void quad(VertexConsumer vc, Matrix4f m, float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz, float r, float g, float b, float a) {
        vc.vertex(m, ax, ay, az).color(r, g, b, a).endVertex();
        vc.vertex(m, bx, by, bz).color(r, g, b, a).endVertex();
        vc.vertex(m, cx, cy, cz).color(r, g, b, a).endVertex();
        vc.vertex(m, dx, dy, dz).color(r, g, b, a).endVertex();
    }

    /** A slowly turning column of light over what was found, seen through anything. */
    private static void renderBeam(PoseStack pose, MultiBufferSource.BufferSource buffers, Vec3 cam, float time) {
        Vec3 target = guide.pos();
        Vec3 rel = target.subtract(cam);
        double horizontal = Math.hypot(rel.x, rel.z);
        double scale = 1.0;
        if (horizontal > BEAM_PROXY) {
            scale = BEAM_PROXY / horizontal;
            rel = new Vec3(rel.x * scale, rel.y, rel.z * scale);
        }
        float width = (float) Math.max(0.18, 0.45 * scale * Math.max(1.0, horizontal / 48.0));
        width = Math.min(width, 1.6F);
        int c = RangiAbility.REVELATION.color;
        float r = ((c >> 16) & 255) / 255F, g = ((c >> 8) & 255) / 255F, b = (c & 255) / 255F;
        float bottom = (float) rel.y - 1.0F, top = bottom + 320.0F;
        Matrix4f m = pose.last().pose();
        VertexConsumer vc = buffers.getBuffer(RevelationRenderTypes.GLOW);
        float spin = time * 0.04F;
        for (int layer = 0; layer < 2; layer++) {
            float w = layer == 0 ? width * 0.35F : width;
            float a = layer == 0 ? 0.85F : 0.28F;
            for (int k = 0; k < 2; k++) {
                float ang = spin + k * Mth.HALF_PI;
                float ox = Mth.cos(ang) * w, oz = Mth.sin(ang) * w;
                float x = (float) rel.x, z = (float) rel.z;
                vc.vertex(m, x - ox, bottom, z - oz).color(r, g, b, a).endVertex();
                vc.vertex(m, x + ox, bottom, z + oz).color(r, g, b, a).endVertex();
                vc.vertex(m, x + ox, top, z + oz).color(r, g, b, 0.0F).endVertex();
                vc.vertex(m, x - ox, top, z - oz).color(r, g, b, 0.0F).endVertex();
            }
        }
        // A diamond hovering where the beam stands, when it is close enough to matter.
        if (scale == 1.0) {
            float s = 0.5F + 0.08F * Mth.sin(time * 0.2F);
            float x = (float) rel.x, y = (float) rel.y + 1.2F + 0.15F * Mth.sin(time * 0.1F), z = (float) rel.z;
            for (int k = 0; k < 4; k++) {
                float a0 = spin * 3 + k * Mth.HALF_PI, a1 = a0 + Mth.HALF_PI;
                float x0 = x + Mth.cos(a0) * s, z0 = z + Mth.sin(a0) * s, x1 = x + Mth.cos(a1) * s, z1 = z + Mth.sin(a1) * s;
                quad(vc, m, x, y + s * 1.4F, z, x0, y, z0, x1, y, z1, x, y + s * 1.4F, z, r, g, b, 0.75F);
                quad(vc, m, x, y - s * 1.4F, z, x0, y, z0, x1, y, z1, x, y - s * 1.4F, z, r, g, b, 0.5F);
            }
        }
        buffers.endBatch(RevelationRenderTypes.GLOW);
    }

    // ------------------------------------------------------------------ compass

    /** A compass strip at the top of the screen with a marker on the guide's bearing. */
    public static void renderHud(GuiGraphics g, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (guide == null || mc.player == null || mc.level == null || mc.options.hideGui) return;
        int c = RangiAbility.REVELATION.color;
        int stripW = 220, x0 = width / 2 - stripW / 2, y0 = 4, stripH = 14;
        g.fillGradient(x0, y0, x0 + stripW, y0 + stripH, 0xA0140A1A, 0xA0080410);
        g.fill(x0, y0 + stripH, x0 + stripW, y0 + stripH + 1, 0xC0000000 | c);
        // fade the strip's ends
        for (int i = 0; i < 16; i++) {
            int alpha = (int) (0xA0 * (1 - i / 16.0)) << 24;
            g.fill(x0 + i, y0, x0 + i + 1, y0 + stripH, alpha);
            g.fill(x0 + stripW - i - 1, y0, x0 + stripW - i, y0 + stripH, alpha);
        }
        float yaw = Mth.wrapDegrees(mc.player.getYRot());
        float span = 100.0F; // degrees shown on each side
        String[] marks = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
        for (int i = 0; i < 8; i++) {
            float rel = Mth.wrapDegrees(i * 45.0F - yaw);
            if (Math.abs(rel) > span) continue;
            int x = (int) (x0 + stripW / 2.0F + rel / span * (stripW / 2.0F));
            boolean cardinal = i % 2 == 0;
            String text = marks[i];
            g.drawString(mc.font, text, x - mc.font.width(text) / 2, y0 + 3, cardinal ? 0xFFFFFFFF : 0xFF8F86A0, false);
        }
        for (int deg = 0; deg < 360; deg += 15) {
            if (deg % 45 == 0) continue;
            float rel = Mth.wrapDegrees(deg - yaw);
            if (Math.abs(rel) > span) continue;
            int x = (int) (x0 + stripW / 2.0F + rel / span * (stripW / 2.0F));
            g.fill(x, y0 + 10, x + 1, y0 + 13, 0x80FFFFFF);
        }
        g.fill(width / 2, y0 - 1, width / 2 + 1, y0 + 2, 0xFFFFFFFF); // where you look
        boolean here = guide.dimension().equals(mc.level.dimension().location());
        String info;
        if (here) {
            Vec3 me = mc.player.position();
            double dx = guide.pos().x - me.x, dz = guide.pos().z - me.z;
            float bearing = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
            float rel = Mth.wrapDegrees(bearing - yaw);
            int dist = (int) Math.round(Math.hypot(dx, dz));
            int dy = (int) Math.round(guide.pos().y - me.y);
            float pulse = 0.75F + 0.25F * Mth.sin((mc.level.getGameTime() + mc.getFrameTime()) * 0.3F);
            int markerColor = ((int) (255 * pulse) << 24) | c;
            if (Math.abs(rel) <= span) {
                int x = (int) (x0 + stripW / 2.0F + rel / span * (stripW / 2.0F));
                diamond(g, x, y0 + stripH / 2, 5, markerColor);
                diamond(g, x, y0 + stripH / 2, 2, 0xFFFFFFFF);
            } else {
                String arrow = rel < 0 ? "◀" : "▶";
                int x = rel < 0 ? x0 - 10 : x0 + stripW + 3;
                g.drawString(mc.font, arrow, x, y0 + 3, markerColor, true);
            }
            String vertical = Math.abs(dy) < 3 ? "" : (dy > 0 ? "  ▲" : "  ▼") + Math.abs(dy);
            info = String.format(java.util.Locale.ROOT, "%,d m", dist) + vertical;
        } else {
            info = Component.translatable("rangi.revelation.guide.other_world").getString();
        }
        Component label = guide.label().copy().append(Component.literal("  ·  " + info).withStyle(net.minecraft.ChatFormatting.GRAY));
        int lw = mc.font.width(label);
        int ly = y0 + stripH + 4;
        g.fill(width / 2 - lw / 2 - 4, ly - 2, width / 2 + lw / 2 + 4, ly + 10, 0x90000000);
        g.drawString(mc.font, label, width / 2 - lw / 2, ly, 0xFFFFFFFF, false);
    }

    /** A filled diamond, drawn as stacked rows. */
    static void diamond(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int i = -r; i <= r; i++) {
            int w = r - Math.abs(i);
            g.fill(cx - w, cy + i, cx + w + 1, cy + i + 1, color);
        }
    }
}
