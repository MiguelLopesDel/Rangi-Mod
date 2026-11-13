package io.github.miguellopesdel.rangi.client;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * The look of the mod's own screens (the search of Revelation, the prospecting hands' choice), made over once
 * for any screen to have: the world dimmed behind; a dark panel glowing at its edge in a power's colour,
 * sliding up as it opens; a header (a diamond, the title, something said at its right); tabs under it; and a
 * footer of hints. A screen says only what goes inside ({@link #body}), drawing with the parts here (rows,
 * switches, choices, buttons, a progress bar) that also hear their own clicks: no widgets to lay out by hand.
 *
 * <p>Keyboard: Tab and Shift+Tab go between the tabs, Esc closes.
 */
public abstract class RangiPanelScreen extends Screen {
    protected static final int PAD = 10, TAB_H = 18, ROW_H = 22;
    private static final int MUTED = 0xFF9F8FC8, FAINT = 0xFF6F6488;

    /** The colour of the power the screen belongs to. */
    protected final int accent;
    private final long openedAt = Util.getMillis();
    protected int tab;
    /** The panel's place, and its inside (under the tabs, over the footer). */
    protected int px, py, pw, ph, bodyX, bodyY, bodyW, bodyH;
    /** What can be clicked this frame (laid down as it is drawn: what is drawn last is on top). */
    private final List<Hit> hits = new ArrayList<>();

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean at(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    /** A tab: its name, and the item drawn by it (EMPTY for none). */
    public record Tab(Component name, ItemStack icon) {
    }

    protected RangiPanelScreen(Component title, int accent) {
        super(title);
        this.accent = accent;
    }

    // ------------------------------------------------------------------ what a screen says

    /** Its tabs (none, and it has no tab row). */
    protected List<Tab> tabs() {
        return List.of();
    }

    /** What is said at the header's right (empty for nothing). */
    protected Component headline() {
        return Component.empty();
    }

    /** The hints along the footer. */
    protected Component footer() {
        return Component.translatable("rangi.panel.footer");
    }

    /** How big the panel is at most. */
    protected int maxWidth() {
        return 460;
    }

    protected int maxHeight() {
        return 290;
    }

    /** What goes inside, in the box given. */
    protected abstract void body(GuiGraphics g, int mouseX, int mouseY, int x, int y, int w, int h);

    /** Moved to another tab (by a click or Tab). */
    protected void tabChanged() {
    }

    // ------------------------------------------------------------------ laid out and drawn

    @Override
    protected void init() {
        pw = Math.min(width - 24, maxWidth());
        ph = Math.min(height - 24, maxHeight());
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        int top = py + 30 + (tabs().isEmpty() ? 0 : TAB_H + 8);
        bodyX = px + PAD;
        bodyY = top;
        bodyW = pw - 2 * PAD;
        bodyH = py + ph - 22 - top;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g) {
        // (the dimming is drawn in render)
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        float ease = slide();
        hits.clear();
        g.fillGradient(0, 0, width, height, alpha(0x000000, 0.55F * ease), alpha(0x0A0010, 0.75F * ease));
        g.pose().pushPose();
        g.pose().translate(0, (1.0F - ease) * 10.0F, 0);
        int shift = (int) ((1.0F - ease) * 10.0F);
        panel(g);
        header(g, mouseX, mouseY);
        body(g, mouseX, mouseY - shift, bodyX, bodyY, bodyW, bodyH);
        Component foot = footer();
        g.drawString(font, foot, px + PAD, py + ph - 15, FAINT, false);
        super.render(g, mouseX, mouseY, partial);
        g.pose().popPose();
    }

    private float slide() {
        float t = Mth.clamp((Util.getMillis() - openedAt) / 160.0F, 0, 1);
        return 1 - (1 - t) * (1 - t) * (1 - t);
    }

    private void panel(GuiGraphics g) {
        for (int i = 1; i <= 6; i++) g.renderOutline(px - i, py - i, pw + 2 * i, ph + 2 * i, alpha(accent, 0.10F - i * 0.014F));
        g.fillGradient(px, py, px + pw, py + ph, 0xF2120A1C, 0xF2070410);
        g.renderOutline(px, py, pw, ph, alpha(accent, 0.85F));
        g.fillGradient(px + 1, py + 1, px + pw - 1, py + 26, alpha(accent, 0.16F), alpha(accent, 0.0F));
    }

    private void header(GuiGraphics g, int mouseX, int mouseY) {
        ClientRevelation.diamond(g, px + PAD + 4, py + 13, 4, alpha(accent, 1.0F));
        ClientRevelation.diamond(g, px + PAD + 4, py + 13, 1, 0xFFFFFFFF);
        g.drawString(font, title, px + PAD + 14, py + 9, 0xFFFFFFFF, true);
        Component right = headline();
        if (!right.getString().isEmpty()) g.drawString(font, right, px + pw - PAD - font.width(right), py + 9, MUTED, false);
        List<Tab> tabs = tabs();
        int tx = px + PAD, ty = py + 30;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            boolean icon = !t.icon().isEmpty();
            int w = font.width(t.name()) + (icon ? 28 : 14);
            boolean active = i == tab, hover = inside(mouseX, mouseY, tx, ty, w, TAB_H);
            if (active) {
                g.fillGradient(tx, ty, tx + w, ty + TAB_H, alpha(accent, 0.45F), alpha(accent, 0.22F));
                g.fill(tx, ty + TAB_H - 1, tx + w, ty + TAB_H, alpha(accent, 1.0F));
            } else g.fill(tx, ty, tx + w, ty + TAB_H, hover ? 0x40FFFFFF : 0x22FFFFFF);
            if (icon) {
                g.pose().pushPose();
                g.pose().translate(tx + 3, ty + 1, 0);
                g.renderItem(t.icon(), 0, 0);
                g.pose().popPose();
            }
            g.drawString(font, t.name(), tx + (icon ? 22 : 7), ty + 5, active ? 0xFFFFFFFF : hover ? 0xFFE0D6F0 : MUTED, false);
            int index = i;
            click(tx, ty, w, TAB_H, () -> select(index));
            tx += w + 4;
        }
    }

    private void select(int index) {
        if (index == tab || index < 0 || index >= tabs().size()) return;
        tab = index;
        tabChanged();
    }

    // ------------------------------------------------------------------ the parts a screen draws with

    /** A part that hears a click over it (this frame). */
    protected void click(int x, int y, int w, int h, Runnable action) {
        hits.add(new Hit(x, y, w, h, action));
    }

    /** A row: highlighted if chosen, lighter under the mouse, every other one a little. */
    protected void row(GuiGraphics g, int x, int y, int w, int h, int index, boolean chosen, boolean hover) {
        if (chosen) {
            g.fillGradient(x, y, x + w, y + h, alpha(accent, 0.38F), alpha(accent, 0.16F));
            g.fill(x, y, x + 2, y + h, 0xFFFFFFFF);
        } else if (hover) g.fill(x, y, x + w, y + h, 0x22FFFFFF);
        else if (index % 2 == 1) g.fill(x, y, x + w, y + h, 0x0CFFFFFF);
    }

    /** A setting that is on or off: its name at the left, a switch at the right; a click turns it. */
    protected void toggle(GuiGraphics g, int mouseX, int mouseY, int x, int y, int w, int index, Component name, boolean on, Runnable turn) {
        boolean hover = inside(mouseX, mouseY, x, y, w, ROW_H);
        row(g, x, y, w, ROW_H, index, false, hover);
        g.drawString(font, name, x + 8, y + 7, 0xFFFFFFFF, false);
        int sx = x + w - 34, sy = y + 6;
        g.fill(sx, sy, sx + 26, sy + 10, on ? alpha(accent, 0.85F) : 0x40FFFFFF);
        int knob = on ? sx + 16 : sx;
        g.fill(knob, sy, knob + 10, sy + 10, 0xFFFFFFFF);
        click(x, y, w, ROW_H, turn);
    }

    /** A setting with a few values: its name at the left, the value at the right between arrows; a click (or right click) steps it. */
    protected void choice(GuiGraphics g, int mouseX, int mouseY, int x, int y, int w, int index, Component name, Component value, Runnable next) {
        boolean hover = inside(mouseX, mouseY, x, y, w, ROW_H);
        row(g, x, y, w, ROW_H, index, false, hover);
        g.drawString(font, name, x + 8, y + 7, 0xFFFFFFFF, false);
        String shown = ellipsize(value.getString(), w / 2 - 20);
        int vw = font.width(shown);
        g.drawString(font, "◂", x + w - vw - 22, y + 7, hover ? 0xFFFFFFFF : MUTED, false);
        g.drawString(font, shown, x + w - vw - 12, y + 7, alpha(accent, 1.0F) | 0xFF404040, false);
        g.drawString(font, "▸", x + w - 9, y + 7, hover ? 0xFFFFFFFF : MUTED, false);
        click(x, y, w, ROW_H, next);
    }

    /** A button: filled in the power's colour if it is the one to press, dimmed if it cannot be pressed now. */
    protected void button(GuiGraphics g, int mouseX, int mouseY, int x, int y, int w, int h, Component label, boolean primary, boolean enabled, Runnable press) {
        boolean hover = enabled && inside(mouseX, mouseY, x, y, w, h);
        int fill = !enabled ? 0x18FFFFFF : primary ? alpha(accent, hover ? 0.75F : 0.55F) : hover ? 0x40FFFFFF : 0x22FFFFFF;
        g.fill(x, y, x + w, y + h, fill);
        g.renderOutline(x, y, w, h, enabled ? alpha(accent, primary ? 1.0F : 0.5F) : 0x30FFFFFF);
        String text = ellipsize(label.getString(), w - 8);
        g.drawString(font, text, x + (w - font.width(text)) / 2, y + (h - 8) / 2, enabled ? 0xFFFFFFFF : FAINT, false);
        if (enabled) click(x, y, w, h, press);
    }

    /** A bar filled so far (0 to 1; below 0: busy, how far not known), with what is going on over it. */
    protected void progress(GuiGraphics g, int x, int y, int w, double done, Component text) {
        g.fill(x, y, x + w, y + 12, 0xFF0B0614);
        g.renderOutline(x, y, w, 12, alpha(accent, 0.6F));
        if (done >= 0) g.fillGradient(x + 1, y + 1, x + 1 + (int) ((w - 2) * Mth.clamp(done, 0, 1)), y + 11, alpha(accent, 0.9F), alpha(accent, 0.55F));
        else {
            // busy: a light going back and forth along it
            int span = Math.max(20, w / 5), at = (int) ((Math.sin(Util.getMillis() / 300.0) * 0.5 + 0.5) * (w - 2 - span));
            g.fillGradient(x + 1 + at, y + 1, x + 1 + at + span, y + 11, alpha(accent, 0.9F), alpha(accent, 0.5F));
        }
        String s = ellipsize(text.getString(), w - 8);
        g.drawString(font, s, x + (w - font.width(s)) / 2, y + 2, 0xFFFFFFFF, true);
    }

    /** A caption over a group of settings. */
    protected void caption(GuiGraphics g, int x, int y, Component text) {
        g.drawString(font, text, x, y, MUTED, false);
    }

    /** Text broken into lines to fit; returns how tall it came out. */
    protected int paragraph(GuiGraphics g, int x, int y, int w, Component text, int color) {
        var lines = font.split(text, w);
        for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), x, y + i * 10, color, false);
        return lines.size() * 10;
    }

    protected static int alpha(int rgb, float a) {
        return ((int) (Mth.clamp(a, 0, 1) * 255) << 24) | (rgb & 0xFFFFFF);
    }

    protected static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    protected String ellipsize(String s, int w) {
        if (font.width(s) <= w) return s;
        return font.plainSubstrByWidth(s, Math.max(0, w - font.width("…"))) + "…";
    }

    // ------------------------------------------------------------------ heard

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 || button == 1)
            for (int i = hits.size() - 1; i >= 0; i--)
                if (hits.get(i).at(mx, my)) {
                    hits.get(i).action().run();
                    if (minecraft != null) minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                            net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 0.35F));
                    return true;
                }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_TAB && !tabs().isEmpty()) {
            int n = tabs().size();
            select(Math.floorMod(tab + ((modifiers & GLFW.GLFW_MOD_SHIFT) != 0 ? -1 : 1), n));
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }
}
