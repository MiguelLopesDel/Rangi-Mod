package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas;
import io.github.miguellopesdel.rangi.beyond.BeyondLook;
import io.github.miguellopesdel.rangi.network.LimboPortalPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.revelation.Seeker;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraftforge.fml.ModList;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * From the Limbo: pick the world to open a way into. Every dimension the server holds, at a
 * glance (the worlds of the beyond named for what they are, with their pull and their suns),
 * searchable by name, id or mod, keyboard first: the same layout as the exile and the search.
 */
public class LimboPortalScreen extends Screen {
    private static final int ACCENT = RangiAbility.LIMBO.color;
    private static final int ROW_H = 24, PAD = 10;

    /** What kind of world a destination is, in the order they are listed. */
    private enum Sort { SURFACE, NETHER, END, BEYOND, SPACE, LIMBO, MOD }

    private record Entry(String id, ResourceLocation loc, Component name, Sort sort, int colour, BeyondAtlas.Place place, String search) { }

    private final List<Entry> all;
    private List<Entry> view = List.of();
    private EditBox search;
    private int selected;
    private float scroll, scrollTarget;
    private final long openedAt = Util.getMillis();
    private long lastClickAt;
    private int lastClickIndex = -1;

    private int px, py, pw, ph, listX, listY, listW, listH, sideX, sideW;

    public LimboPortalScreen(List<String> dimensions) {
        super(Component.translatable("rangi.limbo_portal.title"));
        List<Entry> out = new ArrayList<>();
        for (String id : dimensions) out.add(entry(id));
        out.sort(Comparator.comparing((Entry e) -> e.sort().ordinal()).thenComparing(e -> e.name().getString()));
        this.all = out;
    }

    public static void open(List<String> dimensions) {
        Minecraft.getInstance().setScreen(new LimboPortalScreen(dimensions));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        pw = Math.min(width - 24, 460);
        ph = Math.min(height - 24, 280);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        sideW = Math.max(140, (int) (pw * 0.42));
        sideX = px + pw - sideW - PAD;
        listX = px + PAD;
        listW = sideX - listX - 8;
        int searchY = py + 30;
        listY = searchY + 22;
        listH = py + ph - 24 - listY;
        String keep = search == null ? "" : search.getValue();
        search = new EditBox(font, listX + 20, searchY + 4, listW - 26, 12, Component.translatable("rangi.revelation.search"));
        search.setBordered(false);
        search.setMaxLength(60);
        search.setTextColor(0xFFFFFF);
        search.setHint(Component.translatable("rangi.limbo_portal.search_hint").withStyle(ChatFormatting.DARK_GRAY));
        search.setValue(keep);
        search.setResponder(t -> refilter(true));
        addRenderableWidget(search);
        setInitialFocus(search);
        refilter(false);
    }

    // ------------------------------------------------------------------ data

    private static Entry entry(String id) {
        ResourceLocation loc = ResourceLocation.tryParse(id);
        BeyondAtlas.Place place = ClientBeyond.placeOf(loc);
        Sort sort;
        int colour;
        Component name;
        if (place != null) {
            sort = Sort.BEYOND;
            BeyondLook look = BeyondLook.of(place);
            colour = place.kind() == BeyondAtlas.Kind.HOLE ? 0x140A1E : look.sky();
            Component kind = Component.translatable("rangi.beyond.kind." + place.kind().id());
            name = place.bizarre() ? Component.translatable("rangi.beyond.twisted", kind) : kind;
        } else {
            String path = loc == null ? id : loc.getPath();
            sort = switch (id) {
                case "minecraft:overworld" -> Sort.SURFACE;
                case "minecraft:the_nether" -> Sort.NETHER;
                case "minecraft:the_end" -> Sort.END;
                case "rangi:hyperspace" -> Sort.SPACE;
                case "rangi:limbo" -> Sort.LIMBO;
                default -> Sort.MOD;
            };
            colour = switch (sort) {
                case SURFACE -> 0x4A9F5A;
                case NETHER -> 0xB0352A;
                case END -> 0x8E6CC9;
                case SPACE -> 0x2A1A5E;
                case LIMBO -> ACCENT & 0xFFFFFF;
                default -> Mth.hsvToRgb(Math.floorMod(id.hashCode(), 1000) / 1000.0F, 0.5F, 0.8F);
            };
            String key = "rangi.limbo_portal." + id.replace(':', '.');
            name = Language.getInstance().has(key) ? Component.translatable(key) : Component.literal(Seeker.humanize(path.replace('/', ' ')));
        }
        String mod = loc == null ? "" : modName(loc.getNamespace());
        return new Entry(id, loc, name, sort, colour, place, (name.getString() + " " + id + " " + mod).toLowerCase(Locale.ROOT));
    }

    private static String modName(String ns) {
        if ("minecraft".equals(ns)) return "Minecraft";
        return ModList.get().getModContainerById(ns).map(c -> c.getModInfo().getDisplayName()).orElse(ns);
    }

    private void refilter(boolean reset) {
        String q = search == null ? "" : search.getValue().toLowerCase(Locale.ROOT).trim();
        List<Entry> out = new ArrayList<>();
        for (Entry e : all) {
            boolean ok = true;
            for (String w : q.isEmpty() ? new String[0] : q.split("\\s+")) if (!e.search().contains(w)) { ok = false; break; }
            if (ok) out.add(e);
        }
        view = out;
        select(reset ? 0 : Mth.clamp(selected, 0, Math.max(0, view.size() - 1)));
        if (reset) scroll = scrollTarget = 0;
    }

    private Entry current() {
        return selected >= 0 && selected < view.size() ? view.get(selected) : null;
    }

    private void select(int index) {
        selected = view.isEmpty() ? 0 : Mth.clamp(index, 0, view.size() - 1);
        int top = selected * ROW_H, bottom = top + ROW_H;
        if (top < scrollTarget) scrollTarget = top;
        if (bottom > scrollTarget + listH) scrollTarget = bottom - listH;
        scrollTarget = Mth.clamp(scrollTarget, 0, Math.max(0, view.size() * ROW_H - listH));
    }

    private void openWay() {
        Entry e = current();
        if (e == null) return;
        RangiNetwork.CHANNEL.sendToServer(new LimboPortalPacket(e.id()));
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.RESPAWN_ANCHOR_SET_SPAWN, 0.8F, 0.6F));
        onClose();
    }

    @Override
    public void tick() {
        search.tick();
    }

    // ------------------------------------------------------------------ drawing

    private static int alpha(int rgb, float a) {
        return ((int) (Mth.clamp(a, 0, 1) * 255) << 24) | (rgb & 0xFFFFFF);
    }

    private float slide() {
        float open = Mth.clamp((Util.getMillis() - openedAt) / 180.0F, 0.0F, 1.0F);
        return 1.0F - (1.0F - open) * (1.0F - open) * (1.0F - open);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        float ease = slide();
        scroll += (scrollTarget - scroll) * 0.35F;
        if (Math.abs(scrollTarget - scroll) < 0.3F) scroll = scrollTarget;
        g.fillGradient(0, 0, width, height, alpha(0x000000, 0.55F * ease), alpha(0x06000E, 0.78F * ease));
        g.pose().pushPose();
        g.pose().translate(0, (1.0F - ease) * 10.0F, 0);
        drawPanel(g);
        drawHeader(g);
        drawSearch(g);
        drawList(g, mouseX, mouseY);
        drawSide(g, mouseX, mouseY);
        drawFooter(g);
        super.render(g, mouseX, mouseY, partial);
        g.pose().popPose();
        int row = rowAt(mouseX, mouseY);
        if (row >= 0 && font.width(view.get(row).name()) > listW - 40) g.renderTooltip(font, view.get(row).name(), mouseX, mouseY);
    }

    private void drawPanel(GuiGraphics g) {
        for (int i = 1; i <= 6; i++) g.renderOutline(px - i, py - i, pw + 2 * i, ph + 2 * i, alpha(ACCENT, 0.10F - i * 0.014F));
        g.fillGradient(px, py, px + pw, py + ph, 0xF20E0A1E, 0xF2050410);
        g.renderOutline(px, py, pw, ph, alpha(ACCENT, 0.85F));
        g.fillGradient(px + 1, py + 1, px + pw - 1, py + 26, alpha(ACCENT, 0.16F), alpha(ACCENT, 0.0F));
        g.fillGradient(sideX - 5, py + 30, sideX - 4, py + ph - 24, alpha(ACCENT, 0.0F), alpha(ACCENT, 0.4F));
    }

    private void drawHeader(GuiGraphics g) {
        ClientRevelation.diamond(g, px + PAD + 4, py + 13, 4, alpha(ACCENT, 1.0F));
        ClientRevelation.diamond(g, px + PAD + 4, py + 13, 1, 0xFFFFFFFF);
        g.drawString(font, title, px + PAD + 14, py + 9, 0xFFFFFFFF, true);
        Component count = Component.translatable("rangi.limbo_portal.count", all.size());
        g.drawString(font, count, px + pw - PAD - font.width(count), py + 9, 0xFF9F8FC8, false);
    }

    private void drawSearch(GuiGraphics g) {
        int sx = listX, sy = py + 30;
        g.fill(sx, sy, sx + listW, sy + 18, 0xFF0B0614);
        g.renderOutline(sx, sy, listW, 18, search.isFocused() ? alpha(ACCENT, 0.9F) : alpha(ACCENT, 0.35F));
        g.renderOutline(sx + 6, sy + 4, 7, 7, 0xFFB8A8E0);
        g.fill(sx + 12, sy + 10, sx + 15, sy + 13, 0xFFB8A8E0);
    }

    private void drawList(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(listX, listY, listX + listW, listY + listH, 0x60000000);
        if (view.isEmpty()) {
            List<FormattedCharSequence> lines = font.split(Component.translatable(all.isEmpty() ? "rangi.limbo_portal.empty" : "rangi.revelation.nothing"), listW - 20);
            int y = listY + listH / 2 - lines.size() * 5;
            for (FormattedCharSequence l : lines) {
                g.drawString(font, l, listX + (listW - font.width(l)) / 2, y, 0xFF6F6488, false);
                y += 10;
            }
            return;
        }
        g.enableScissor(listX, listY, listX + listW, listY + listH);
        int first = Math.max(0, (int) (scroll / ROW_H)), last = Math.min(view.size() - 1, (int) ((scroll + listH) / ROW_H) + 1);
        int hovered = rowAt(mouseX, mouseY);
        for (int i = first; i <= last; i++) {
            Entry e = view.get(i);
            int y = listY + i * ROW_H - (int) scroll;
            boolean sel = i == selected;
            if (sel) {
                g.fillGradient(listX, y, listX + listW, y + ROW_H, alpha(ACCENT, 0.38F), alpha(ACCENT, 0.16F));
                g.fill(listX, y, listX + 2, y + ROW_H, 0xFFFFFFFF);
            } else if (i == hovered) {
                g.fill(listX, y, listX + listW, y + ROW_H, 0x22FFFFFF);
            } else if (i % 2 == 1) {
                g.fill(listX, y, listX + listW, y + ROW_H, 0x0CFFFFFF);
            }
            orb(g, listX + 13, y + 12, 7, e);
            int textX = listX + 26, textW = listW - 30;
            g.drawString(font, ellipsize(e.name().getString(), textW), textX, y + 4, 0xFFFFFFFF, false);
            g.pose().pushPose();
            g.pose().translate(textX, y + 14, 0);
            g.pose().scale(0.75F, 0.75F, 1);
            String sub = Component.translatable("rangi.limbo_portal.kind." + e.sort().name().toLowerCase(Locale.ROOT)).getString()
                    + "  ·  " + (e.loc() == null ? e.id() : modName(e.loc().getNamespace()));
            g.drawString(font, ellipsize(sub, (int) (textW / 0.75F)), 0, 0, sel ? 0xFFD8C8F0 : 0xFF7F7398, false);
            g.pose().popPose();
        }
        g.disableScissor();
        int content = view.size() * ROW_H;
        if (content > listH) {
            int barH = Math.max(16, listH * listH / content);
            int barY = listY + (int) ((listH - barH) * (scroll / (content - listH)));
            g.fill(listX + listW - 3, listY, listX + listW - 1, listY + listH, 0x20FFFFFF);
            g.fill(listX + listW - 3, barY, listX + listW - 1, barY + barH, alpha(ACCENT, 0.9F));
        }
    }

    /**
     * A small world, lit from the upper left: a disc shaded line by line, a rim of light on the
     * lit side, and the marks of what it is (a ring, an iris, a burning edge).
     */
    private void orb(GuiGraphics g, int cx, int cy, int r, Entry e) {
        int base = e.colour();
        boolean hole = e.place() != null && e.place().kind() == BeyondAtlas.Kind.HOLE;
        if (hole) {
            for (int i = 3; i >= 1; i--) g.renderOutline(cx - r - i, cy - r - i, 2 * (r + i), 2 * (r + i), alpha(0xFF9A3A, 0.25F / i));
        }
        for (int dy = -r; dy < r; dy++) {
            float fy = (dy + 0.5F) / r;
            int half = (int) Math.round(Math.sqrt(Math.max(0, 1 - fy * fy)) * r);
            if (half <= 0) continue;
            // light falls from the upper left: brighter toward the top, and in a band on the left
            float light = 0.45F + 0.55F * (1 - (fy + 1) / 2);
            int left = cx - half, right = cx + half;
            int lit = left + Math.max(1, half / 2);
            g.fill(left, cy + dy, lit, cy + dy + 1, shade(base, Math.min(1.25F, light + 0.25F)));
            g.fill(lit, cy + dy, right, cy + dy + 1, shade(base, light));
        }
        if (e.place() != null) {
            switch (e.place().kind()) {
                case RINGED -> g.fill(cx - r - 4, cy, cx + r + 4, cy + 1, 0xC0E8D8B0);
                case EYE -> {
                    g.fill(cx - r / 3, cy - r / 3, cx + r / 3 + 1, cy + r / 3 + 1, 0xFF2A6AD0);
                    g.fill(cx - r / 6, cy - r / 6, cx + r / 6 + 1, cy + r / 6 + 1, 0xFF000000);
                }
                default -> { }
            }
            if (e.place().bizarre()) g.renderOutline(cx - r - 2, cy - r - 2, 2 * r + 4, 2 * r + 4, alpha(0xFF6FD8, 0.6F));
        }
    }

    private static int shade(int rgb, float f) {
        int r = Mth.clamp((int) (((rgb >> 16) & 0xFF) * f), 0, 255);
        int gr = Mth.clamp((int) (((rgb >> 8) & 0xFF) * f), 0, 255);
        int b = Mth.clamp((int) ((rgb & 0xFF) * f), 0, 255);
        return 0xFF000000 | r << 16 | gr << 8 | b;
    }

    private void drawSide(GuiGraphics g, int mouseX, int mouseY) {
        int x = sideX, y = py + 30, w = sideW, h = py + ph - 24 - y;
        g.fill(x, y, x + w, y + h, 0x50000000);
        Entry e = current();
        if (e == null) return;
        int previewH = 64;
        g.fillGradient(x, y, x + w, y + previewH, alpha(e.colour(), 0.22F), alpha(ACCENT, 0.02F));
        // the world itself, turning slowly in a glow of its own colour
        float bob = Mth.sin((Util.getMillis() - openedAt) / 900.0F) * 1.5F;
        g.pose().pushPose();
        g.pose().translate(0, bob, 0);
        for (int i = 1; i <= 4; i++) g.renderOutline(x + w / 2 - 24 - i * 2, y + previewH / 2 - 24 - i * 2, 48 + i * 4, 48 + i * 4, alpha(e.colour(), 0.12F / i));
        orb(g, x + w / 2, y + previewH / 2, 22, e);
        g.pose().popPose();
        int ty = y + previewH + 4;
        for (FormattedCharSequence line : font.split(e.name(), w - 12)) {
            g.drawString(font, line, x + 6, ty, 0xFFFFFFFF, true);
            ty += 10;
        }
        g.pose().pushPose();
        g.pose().translate(x + 6, ty, 0);
        g.pose().scale(0.75F, 0.75F, 1);
        String origin = e.loc() == null ? e.id() : modName(e.loc().getNamespace()) + "  ·  " + e.id();
        g.drawString(font, ellipsize(origin, (int) ((w - 12) / 0.75F)), 0, 0, 0xFF7F7398, false);
        g.pose().popPose();
        ty += 14;
        int buttonsY = y + h - 20;
        ty = info(g, x, ty, w, buttonsY, "rangi.limbo_portal.info.kind",
                Component.translatable("rangi.limbo_portal.kind." + e.sort().name().toLowerCase(Locale.ROOT)).getString());
        if (e.place() != null) {
            BeyondLook look = BeyondLook.of(e.place());
            ty = info(g, x, ty, w, buttonsY, "rangi.limbo_portal.info.gravity", String.format(Locale.ROOT, "%.2f×", look.gravity()));
            ty = info(g, x, ty, w, buttonsY, "rangi.limbo_portal.info.suns",
                    look.suns() == 0 ? Component.translatable("rangi.limbo_portal.info.no_suns").getString() : Integer.toString(look.suns()));
            if (e.place().bizarre()) info(g, x, ty, w, buttonsY, "rangi.limbo_portal.info.twisted", Component.translatable("rangi.limbo_portal.info.twisted_long").getString());
        } else {
            String key = "rangi.limbo_portal.about." + e.sort().name().toLowerCase(Locale.ROOT);
            if (Language.getInstance().has(key) && ty + 10 < buttonsY) {
                for (FormattedCharSequence line : font.split(Component.translatable(key), w - 12)) {
                    if (ty + 10 > buttonsY - 4) break;
                    g.drawString(font, line, x + 6, ty, 0xFFB8A8D0, false);
                    ty += 10;
                }
            }
        }
        button(g, x + 5, buttonsY, w - 10, Component.translatable("rangi.limbo_portal.action.open"), "⏎", mouseX, mouseY);
    }

    private int info(GuiGraphics g, int x, int y, int w, int limit, String key, String value) {
        if (y + 18 > limit) return y;
        g.drawString(font, Component.translatable(key), x + 6, y, 0xFF9F8FC8, false);
        g.drawString(font, ellipsize(value, w - 12), x + 6, y + 9, 0xFFFFFFFF, false);
        return y + 21;
    }

    private void button(GuiGraphics g, int x, int y, int w, Component label, String key, int mouseX, int mouseY) {
        boolean hover = inside(mouseX, mouseY, x, y, w, 16);
        g.fillGradient(x, y, x + w, y + 16, alpha(ACCENT, hover ? 0.95F : 0.75F), alpha(ACCENT, hover ? 0.7F : 0.5F));
        g.renderOutline(x, y, w, 16, 0xFFFFFFFF);
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + 4, 0xFFFFFFFF, true);
        g.pose().pushPose();
        g.pose().translate(x + w - 3 - font.width(key) * 0.6F, y + 11, 0);
        g.pose().scale(0.6F, 0.6F, 1);
        g.drawString(font, key, 0, 0, 0xC0FFFFFF, false);
        g.pose().popPose();
    }

    private void drawFooter(GuiGraphics g) {
        g.pose().pushPose();
        g.pose().translate(px + PAD, py + ph - 15, 0);
        g.pose().scale(0.75F, 0.75F, 1);
        g.drawString(font, Component.translatable("rangi.limbo_portal.hint"), 0, 0, 0xFF7F7398, false);
        g.pose().popPose();
    }

    private String ellipsize(String text, int max) {
        if (font.width(text) <= max) return text;
        return font.plainSubstrByWidth(text, Math.max(0, max - font.width("…"))) + "…";
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private int rowAt(double mx, double my) {
        if (!inside(mx, my, listX, listY, listW - 4, listH)) return -1;
        int i = (int) ((my - listY + scroll) / ROW_H);
        return i < view.size() ? i : -1;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int row = rowAt(mx, my);
        if (row >= 0) {
            long now = Util.getMillis();
            boolean twice = row == lastClickIndex && now - lastClickAt < 350;
            select(row);
            lastClickIndex = row;
            lastClickAt = now;
            if (twice) openWay();
            return true;
        }
        int y = py + 30, h = py + ph - 24 - y;
        if (current() != null && inside(mx, my, sideX + 5, y + h - 20, sideW - 10, 16)) {
            openWay();
            return true;
        }
        boolean handled = super.mouseClicked(mx, my, button);
        setFocused(search);
        search.setFocused(true);
        return handled;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        scrollTarget = Mth.clamp(scrollTarget - (float) (delta * ROW_H * 2), 0, Math.max(0, view.size() * ROW_H - listH));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        switch (key) {
            case GLFW.GLFW_KEY_ESCAPE -> { onClose(); return true; }
            case GLFW.GLFW_KEY_DOWN -> { select(selected + 1); return true; }
            case GLFW.GLFW_KEY_UP -> { select(selected - 1); return true; }
            case GLFW.GLFW_KEY_PAGE_DOWN -> { select(selected + Math.max(1, listH / ROW_H - 1)); return true; }
            case GLFW.GLFW_KEY_PAGE_UP -> { select(selected - Math.max(1, listH / ROW_H - 1)); return true; }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> { openWay(); return true; }
            default -> { }
        }
        search.setFocused(true);
        return search.keyPressed(key, scan, modifiers) || super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        search.setFocused(true);
        return search.charTyped(c, modifiers);
    }

    @Override
    public void renderBackground(GuiGraphics g) {
        // the dimming is drawn in render()
    }
}
