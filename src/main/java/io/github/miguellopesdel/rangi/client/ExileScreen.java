package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.network.ExileActionPacket;
import io.github.miguellopesdel.rangi.network.ExileListPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.revelation.Seeker;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.fml.ModList;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Your exiles, at a glance: who they are, where in the Limbo they stand, where they were taken
 * from and how long ago. Enter goes to one of them, Shift+Enter brings it out where you are
 * aiming, and "bring them all" empties the exile. Same keyboard-first layout as the search.
 */
public final class ExileScreen extends Screen {
    private static final int ACCENT = RangiAbility.LIMBO.color;
    private static final int ROW_H = 24, PAD = 10;
    /** The list refreshes itself this often while open (health and positions change). */
    private static final int REFRESH_TICKS = 40;

    private List<ExileListPacket.Entry> all = List.of();
    private List<ExileListPacket.Entry> view = List.of();
    private final Map<ResourceLocation, LivingEntity> previews = new HashMap<>();
    private EditBox search;
    private int selected;
    private UUID selectedId;
    private float scroll, scrollTarget;
    private final long openedAt = Util.getMillis();
    private int ticks;
    private long lastClickAt;
    private int lastClickIndex = -1;
    private LivingEntity pendingPreview;
    private int previewX, previewBottom;

    private int px, py, pw, ph, listX, listY, listW, listH, sideX, sideW;

    private ExileScreen(List<ExileListPacket.Entry> entries) {
        super(Component.translatable("rangi.exile.title"));
        this.all = entries;
    }

    /** A list arrived: refresh the open screen, or open one. */
    public static void receive(ExileListPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ExileScreen open) {
            open.all = packet.entries();
            open.refilter(false);
        } else if (mc.screen == null) {
            mc.setScreen(new ExileScreen(packet.entries()));
        }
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
        search.setHint(Component.translatable("rangi.exile.search_hint").withStyle(ChatFormatting.DARK_GRAY));
        search.setValue(keep);
        search.setResponder(t -> refilter(true));
        addRenderableWidget(search);
        setInitialFocus(search);
        refilter(false);
    }

    // ------------------------------------------------------------------ data

    private static String modName(String ns) {
        return ModList.get().getModContainerById(ns).map(c -> c.getModInfo().getDisplayName()).orElse(ns);
    }

    private void refilter(boolean reset) {
        String q = search == null ? "" : search.getValue().toLowerCase(Locale.ROOT).trim();
        List<ExileListPacket.Entry> out = new ArrayList<>();
        for (ExileListPacket.Entry e : all) {
            String hay = (e.name().getString() + " " + e.type() + " " + modName(e.type().getNamespace())).toLowerCase(Locale.ROOT);
            boolean ok = true;
            for (String w : q.isEmpty() ? new String[0] : q.split("\\s+")) if (!hay.contains(w)) { ok = false; break; }
            if (ok) out.add(e);
        }
        out.sort((a, b) -> Long.compare(a.ageTicks(), b.ageTicks())); // most recent first
        view = out;
        int keepIndex = -1;
        if (!reset && selectedId != null) {
            for (int i = 0; i < view.size(); i++) if (view.get(i).id().equals(selectedId)) keepIndex = i;
        }
        select(keepIndex >= 0 ? keepIndex : reset ? 0 : Mth.clamp(selected, 0, Math.max(0, view.size() - 1)));
        if (reset) scroll = scrollTarget = 0;
    }

    private ExileListPacket.Entry current() {
        return selected >= 0 && selected < view.size() ? view.get(selected) : null;
    }

    private void select(int index) {
        selected = view.isEmpty() ? 0 : Mth.clamp(index, 0, view.size() - 1);
        ExileListPacket.Entry e = current();
        selectedId = e == null ? null : e.id();
        int top = selected * ROW_H, bottom = top + ROW_H;
        if (top < scrollTarget) scrollTarget = top;
        if (bottom > scrollTarget + listH) scrollTarget = bottom - listH;
        scrollTarget = Mth.clamp(scrollTarget, 0, Math.max(0, view.size() * ROW_H - listH));
    }

    // ------------------------------------------------------------------ actions

    private void visit() {
        ExileListPacket.Entry e = current();
        if (e == null) return;
        RangiNetwork.CHANNEL.sendToServer(new ExileActionPacket(ExileActionPacket.Action.VISIT, e.id()));
        chime(0.7F);
        onClose();
    }

    private void bring() {
        ExileListPacket.Entry e = current();
        if (e == null) return;
        RangiNetwork.CHANNEL.sendToServer(new ExileActionPacket(ExileActionPacket.Action.BRING, e.id()));
        chime(1.1F);
    }

    private void bringAll() {
        if (all.isEmpty()) return;
        RangiNetwork.CHANNEL.sendToServer(ExileActionPacket.of(ExileActionPacket.Action.BRING_ALL));
        chime(1.3F);
        onClose();
    }

    private void chime(float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.RESPAWN_ANCHOR_DEPLETE.get(), pitch, 0.5F));
    }

    @Override
    public void tick() {
        search.tick();
        if (++ticks % REFRESH_TICKS == 0) RangiNetwork.CHANNEL.sendToServer(ExileActionPacket.of(ExileActionPacket.Action.REFRESH));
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
        drawHeader(g, mouseX, mouseY);
        drawSearch(g);
        drawList(g, mouseX, mouseY);
        drawSide(g, mouseX, mouseY);
        drawFooter(g, mouseX, mouseY);
        super.render(g, mouseX, mouseY, partial);
        g.pose().popPose();
        if (pendingPreview != null) drawPreview(g, mouseX, mouseY);
        int row = rowAt(mouseX, mouseY);
        if (row >= 0 && font.width(view.get(row).name()) > listW - 70) g.renderTooltip(font, view.get(row).name(), mouseX, mouseY);
    }

    private void drawPanel(GuiGraphics g) {
        for (int i = 1; i <= 6; i++) g.renderOutline(px - i, py - i, pw + 2 * i, ph + 2 * i, alpha(ACCENT, 0.10F - i * 0.014F));
        g.fillGradient(px, py, px + pw, py + ph, 0xF20E0A1E, 0xF2050410);
        g.renderOutline(px, py, pw, ph, alpha(ACCENT, 0.85F));
        g.fillGradient(px + 1, py + 1, px + pw - 1, py + 26, alpha(ACCENT, 0.16F), alpha(ACCENT, 0.0F));
        g.fillGradient(sideX - 5, py + 30, sideX - 4, py + ph - 24, alpha(ACCENT, 0.0F), alpha(ACCENT, 0.4F));
    }

    private void drawHeader(GuiGraphics g, int mouseX, int mouseY) {
        ClientRevelation.diamond(g, px + PAD + 4, py + 13, 4, alpha(ACCENT, 1.0F));
        ClientRevelation.diamond(g, px + PAD + 4, py + 13, 1, 0xFFFFFFFF);
        g.drawString(font, title, px + PAD + 14, py + 9, 0xFFFFFFFF, true);
        Component count = Component.translatable("rangi.exile.count", all.size());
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
            List<FormattedCharSequence> lines = font.split(Component.translatable(all.isEmpty() ? "rangi.exile.empty" : "rangi.revelation.nothing"), listW - 20);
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
            ExileListPacket.Entry e = view.get(i);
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
            drawIcon(g, e, listX + 5, y + 4);
            int textX = listX + 26, textW = listW - 30 - 44;
            g.drawString(font, ellipsize(e.name().getString(), textW), textX, y + 4, 0xFFFFFFFF, false);
            g.pose().pushPose();
            g.pose().translate(textX, y + 14, 0);
            g.pose().scale(0.75F, 0.75F, 1);
            String sub = Component.translatable(e.home() ? "rangi.exile.at_home" : "rangi.exile.at_ground").getString()
                    + "  ·  " + distanceText(e) + (e.awake() ? "" : "  ·  " + Component.translatable("rangi.exile.asleep").getString());
            g.drawString(font, ellipsize(sub, (int) ((textW + 40) / 0.75F)), 0, 0, sel ? 0xFFD8C8F0 : 0xFF7F7398, false);
            g.pose().popPose();
            healthBar(g, listX + listW - 48, y + 7, 38, 4, e);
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

    private void healthBar(GuiGraphics g, int x, int y, int w, int h, ExileListPacket.Entry e) {
        float f = e.maxHealth() <= 0 ? 0 : Mth.clamp(e.health() / e.maxHealth(), 0, 1);
        int color = f > 0.6F ? 0xFF6BE07A : f > 0.3F ? 0xFFF0C24A : 0xFFE0524A;
        g.fill(x, y, x + w, y + h, 0x80000000);
        g.fill(x, y, x + (int) (w * f), y + h, color);
        g.renderOutline(x - 1, y - 1, w + 2, h + 2, 0x40FFFFFF);
    }

    private String distanceText(ExileListPacket.Entry e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.level != null && io.github.miguellopesdel.rangi.limbo.Limbo.isLimbo(mc.level)) {
            int d = (int) Math.round(mc.player.position().distanceTo(e.pos()));
            return String.format(Locale.ROOT, "%,d m", d);
        }
        return String.format(Locale.ROOT, "%,d, %,d", (int) Math.floor(e.pos().x), (int) Math.floor(e.pos().z));
    }

    private void drawIcon(GuiGraphics g, ExileListPacket.Entry e, int x, int y) {
        EntityType<?> type = EntityType.byString(e.type().toString()).orElse(null);
        var egg = type == null ? null : ForgeSpawnEggItem.fromEntityType(type);
        if (egg != null) {
            g.renderItem(new ItemStack(egg), x, y);
            return;
        }
        g.fill(x + 1, y + 1, x + 15, y + 15, alpha(ACCENT, 0.85F));
        g.renderOutline(x + 1, y + 1, 14, 14, 0x90FFFFFF);
        String letter = e.name().getString().isEmpty() ? "?" : e.name().getString().substring(0, 1).toUpperCase(Locale.ROOT);
        g.drawString(font, letter, x + 8 - font.width(letter) / 2, y + 4, 0xFFFFFFFF, true);
    }

    private void drawSide(GuiGraphics g, int mouseX, int mouseY) {
        int x = sideX, y = py + 30, w = sideW, h = py + ph - 24 - y;
        g.fill(x, y, x + w, y + h, 0x50000000);
        ExileListPacket.Entry e = current();
        pendingPreview = null;
        if (e == null) return;
        int previewH = 60;
        g.fillGradient(x, y, x + w, y + previewH, alpha(ACCENT, 0.18F), alpha(ACCENT, 0.02F));
        pendingPreview = previewOf(e);
        if (pendingPreview != null) {
            previewX = x + w / 2;
            previewBottom = y + previewH - 6 + (int) ((1.0F - slide()) * 10.0F);
        } else {
            g.pose().pushPose();
            g.pose().translate(x + w / 2.0F - 20, y + 10, 0);
            g.pose().scale(2.5F, 2.5F, 1);
            drawIcon(g, e, 0, 0);
            g.pose().popPose();
        }
        int ty = y + previewH + 4;
        for (FormattedCharSequence line : font.split(e.name(), w - 12)) {
            g.drawString(font, line, x + 6, ty, 0xFFFFFFFF, true);
            ty += 10;
        }
        g.pose().pushPose();
        g.pose().translate(x + 6, ty, 0);
        g.pose().scale(0.75F, 0.75F, 1);
        g.drawString(font, ellipsize(modName(e.type().getNamespace()) + "  ·  " + e.type(), (int) ((w - 12) / 0.75F)), 0, 0, 0xFF7F7398, false);
        g.pose().popPose();
        ty += 12;
        healthBar(g, x + 6, ty, w - 12, 5, e);
        String hp = String.format(Locale.ROOT, "%.0f / %.0f", e.health(), e.maxHealth());
        ty += 8;
        g.drawString(font, hp, x + 6, ty, 0xFFD0D0D0, false);
        ty += 13;
        int buttonsY = y + h - 20;
        ty = info(g, x, ty, w, buttonsY, "rangi.exile.info.where",
                Component.translatable(e.home() ? "rangi.exile.at_home" : "rangi.exile.at_ground").getString() + " · " + coords(e.pos()));
        ty = info(g, x, ty, w, buttonsY, "rangi.exile.info.from", worldName(e.fromDim()) + " · " + coords(e.from()));
        ty = info(g, x, ty, w, buttonsY, "rangi.exile.info.since", age(e.ageTicks()));
        if (!e.awake()) info(g, x, ty, w, buttonsY, "rangi.exile.info.state", Component.translatable("rangi.exile.asleep_long").getString());
        int bw = (w - 15) / 2;
        button(g, x + 5, buttonsY, bw, Component.translatable("rangi.exile.action.visit"), "⏎", mouseX, mouseY, true);
        button(g, x + 10 + bw, buttonsY, bw, Component.translatable("rangi.exile.action.bring"), "⇧⏎", mouseX, mouseY, false);
    }

    private int info(GuiGraphics g, int x, int y, int w, int limit, String key, String value) {
        if (y + 18 > limit) return y;
        g.drawString(font, Component.translatable(key), x + 6, y, 0xFF9F8FC8, false);
        g.drawString(font, ellipsize(value, w - 12), x + 6, y + 9, 0xFFFFFFFF, false);
        return y + 21;
    }

    private static String coords(Vec3 v) {
        return String.format(Locale.ROOT, "%d, %d, %d", (int) Math.floor(v.x), (int) Math.floor(v.y), (int) Math.floor(v.z));
    }

    private static String worldName(String dim) {
        ResourceLocation id = ResourceLocation.tryParse(dim);
        if (id == null) return dim;
        return Component.translatableWithFallback("rangi.dimension." + id.getNamespace() + "." + id.getPath(), Seeker.humanize(id.getPath())).getString();
    }

    private static String age(long ticks) {
        long s = ticks / 20;
        if (s < 60) return Component.translatable("rangi.exile.age.seconds", s).getString();
        if (s < 3600) return Component.translatable("rangi.exile.age.minutes", s / 60).getString();
        if (s < 86400) return Component.translatable("rangi.exile.age.hours", s / 3600).getString();
        return Component.translatable("rangi.exile.age.days", s / 86400).getString();
    }

    private void button(GuiGraphics g, int x, int y, int w, Component label, String key, int mouseX, int mouseY, boolean primary) {
        boolean hover = inside(mouseX, mouseY, x, y, w, 16);
        if (primary) g.fillGradient(x, y, x + w, y + 16, alpha(ACCENT, hover ? 0.95F : 0.75F), alpha(ACCENT, hover ? 0.7F : 0.5F));
        else g.fill(x, y, x + w, y + 16, hover ? 0x50FFFFFF : 0x30FFFFFF);
        g.renderOutline(x, y, w, 16, primary ? 0xFFFFFFFF : alpha(ACCENT, 0.8F));
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + 4, 0xFFFFFFFF, true);
        if (!key.isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(x + w - 3 - font.width(key) * 0.6F, y + 11, 0);
            g.pose().scale(0.6F, 0.6F, 1);
            g.drawString(font, key, 0, 0, 0xC0FFFFFF, false);
            g.pose().popPose();
        }
    }

    private int bringAllX() {
        return px + pw - PAD - bringAllW();
    }

    private int bringAllW() {
        return font.width(Component.translatable("rangi.exile.action.bring_all")) + 16;
    }

    private void drawFooter(GuiGraphics g, int mouseX, int mouseY) {
        g.pose().pushPose();
        g.pose().translate(px + PAD, py + ph - 15, 0);
        g.pose().scale(0.75F, 0.75F, 1);
        g.drawString(font, Component.translatable("rangi.exile.hint"), 0, 0, 0xFF7F7398, false);
        g.pose().popPose();
        if (!all.isEmpty()) button(g, bringAllX(), py + ph - 20, bringAllW(), Component.translatable("rangi.exile.action.bring_all"), "", mouseX, mouseY, false);
    }

    /** The creature's live look (the loaded one when you stand near it), or null to show an icon. */
    private LivingEntity previewOf(ExileListPacket.Entry e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            for (var en : mc.level.entitiesForRendering()) {
                if (en.getUUID().equals(e.id()) && en instanceof LivingEntity l) return l;
            }
        }
        if (previews.containsKey(e.type())) return previews.get(e.type());
        LivingEntity made = null;
        try {
            EntityType<?> type = EntityType.byString(e.type().toString()).orElse(null);
            if (type != null && mc.level != null && type.create(mc.level) instanceof LivingEntity l) made = l;
        } catch (RuntimeException ex) {
            made = null;
        }
        previews.put(e.type(), made);
        return made;
    }

    private void drawPreview(GuiGraphics g, int mouseX, int mouseY) {
        LivingEntity entity = pendingPreview;
        float size = Math.max(entity.getBbHeight(), entity.getBbWidth() * 1.2F);
        int scale = (int) Mth.clamp(44.0F / Math.max(0.3F, size), 4.0F, 40.0F);
        try {
            InventoryScreen.renderEntityInInventoryFollowsMouse(g, previewX, previewBottom, scale,
                    previewX - mouseX, previewBottom - 30 - mouseY, entity);
        } catch (RuntimeException ex) {
            // Some creatures cannot be drawn outside the world: unwind and show their icon from now on.
            while (!g.pose().clear()) g.pose().popPose();
            previews.put(EntityType.getKey(entity.getType()), null);
        }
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
            if (twice) {
                if (hasShiftDown()) bring();
                else visit();
            }
            return true;
        }
        int y = py + 30, h = py + ph - 24 - y, buttonsY = y + h - 20, bw = (sideW - 15) / 2;
        if (current() != null && inside(mx, my, sideX + 5, buttonsY, bw, 16)) { visit(); return true; }
        if (current() != null && inside(mx, my, sideX + 10 + bw, buttonsY, bw, 16)) { bring(); return true; }
        if (!all.isEmpty() && inside(mx, my, bringAllX(), py + ph - 20, bringAllW(), 16)) { bringAll(); return true; }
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
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (hasShiftDown()) bring();
                else visit();
                return true;
            }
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
