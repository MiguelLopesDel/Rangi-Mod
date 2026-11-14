package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

import java.util.List;

/**
 * A radial wheel of choices (abilities, an ability's variants, ...). Subclasses only say what
 * the entries are and what picking one does; paging, mouse, touchpad and keyboard live here.
 *
 * <p>Works with mouse, touchpad and keyboard:
 * <ul>
 *   <li>hold the key, point, release: picks what is under the cursor;</li>
 *   <li>tap the key (or release with nothing pointed): the wheel stays open, so a laptop
 *       touchpad (disabled while a key is held) can be used; tap/click or press the key
 *       again to pick;</li>
 *   <li>8 entries per page: scroll, Q/E, Tab/Shift+Tab or the arrows above the wheel turn the
 *       page; 1-8 pick on the page; arrows / A-D step through all of them (turning pages);
 *       Enter/Space confirm, Esc cancels.</li>
 * </ul>
 */
public abstract class RadialWheelScreen extends Screen {
    private static final float INNER = 38.0F;
    private static final float OUTER = 96.0F;

    /** Abilities on one page of the wheel. */
    private static final int PAGE_SIZE = 8;

    private static float outer() {
        return OUTER;
    }

    private int pages() {
        return Math.max(1, Mth.positiveCeilDiv(size(), PAGE_SIZE));
    }
    private static final int ARC_STEPS = 24;
    /** Releasing the key sooner than this keeps the wheel open (tap = sticky wheel). */
    private static final long TAP_MS = 300;
    private final long openedAt = net.minecraft.Util.getMillis();
    private boolean sticky;
    private int hovered = -1;
    private float open;
    /** Selection driven by keyboard/scroll; the mouse takes over again when it moves. */
    private int keyboardIndex;
    private boolean useKeyboard;
    private double lastMouseX = Double.NaN;
    private double lastMouseY = Double.NaN;
    /** The page shown: starts on the one holding the current entry. */
    private int page;

    protected RadialWheelScreen(Component title, int current) {
        super(title);
        keyboardIndex = Math.max(0, current);
        page = keyboardIndex / PAGE_SIZE;
    }

    // ------------------------------------------------------------------ what the wheel holds

    /** How many entries. */
    protected abstract int size();

    /** Label on the wedge. */
    protected abstract Component shortLabel(int index);

    /** Full name, shown in the hub. */
    protected abstract Component label(int index);

    /** Shown under the wheel (may be empty). */
    protected abstract Component description(int index);

    protected abstract int color(int index);

    /** The entry currently in effect (highlighted), or -1. */
    protected abstract int current();

    /** An entry was picked. */
    protected abstract void pick(int index);

    /** The key that opened the wheel (releasing it picks; pressing it again on a sticky wheel picks). */
    protected abstract net.minecraft.client.KeyMapping key();

    /** Drawn above the wheel, if any (e.g. which ability the variants belong to). */
    protected Component header() {
        return null;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Global indices of the entries on the shown page. */
    private int first() {
        // (entries can go while the wheel is open: the page shown never stays past the last)
        page = Math.min(page, pages() - 1);
        return page * PAGE_SIZE;
    }

    private int onPage() {
        return Math.min(PAGE_SIZE, size() - first());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (size() == 0) { onClose(); return; }
        keyboardIndex = Math.min(keyboardIndex, size() - 1);
        open = Math.min(1.0F, open + partialTick * 0.25F);
        int first = first(), count = onPage();
        float cx = width / 2.0F;
        float cy = height / 2.0F;
        float dx = mouseX - cx;
        float dy = mouseY - cy;
        float span = Mth.TWO_PI / count;
        if (!Double.isNaN(lastMouseX) && (Math.abs(mouseX - lastMouseX) > 2 || Math.abs(mouseY - lastMouseY) > 2)) {
            useKeyboard = false;
        }
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        int pointed = -1;
        float distance = dx * dx + dy * dy;
        if (distance > INNER * INNER * 0.5F && distance < (OUTER + 30) * (OUTER + 30)) {
            float angle = (float) Math.atan2(dy, dx) + Mth.HALF_PI + span / 2.0F;
            angle = (angle % Mth.TWO_PI + Mth.TWO_PI) % Mth.TWO_PI;
            pointed = first + (int) (angle / span) % count;
        }
        hovered = useKeyboard ? keyboardIndex : pointed;

        float scale = 0.85F + 0.15F * open;
        Matrix4f m = graphics.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        for (int i = 0; i < count; i++) {
            int color = color(first + i);
            boolean hot = first + i == hovered;
            boolean current = first + i == current();
            float start = -Mth.HALF_PI - span / 2.0F + i * span + 0.03F;
            float end = start + span - 0.06F;
            int base = hot ? withAlpha(dim(color), 0xC8) : current ? withAlpha(color, 0x55) : 0xB0101418;
            float outer = outer() * scale * (hot ? 1.06F : 1.0F);
            wedge(m, cx, cy, INNER * scale, outer, start, end, base);
            // neon rim
            wedge(m, cx, cy, outer - 2.5F, outer, start, end, withAlpha(color, hot ? 0xFF : 0xA0));
        }
        RenderSystem.disableBlend();

        for (int i = 0; i < count; i++) {
            float mid = -Mth.HALF_PI + i * span;
            float r = (INNER + outer()) / 2.0F * scale;
            float x = cx + Mth.cos(mid) * r;
            float y = cy + Mth.sin(mid) * r;
            List<FormattedCharSequence> labelLines = font.split(shortLabel(first + i), 76);
            int visibleLines = Math.min(2, labelLines.size());
            for (int line = 0; line < visibleLines; line++) {
                graphics.drawCenteredString(font, labelLines.get(line), (int) x, (int) y - visibleLines * 5 + line * 10,
                        first + i == hovered ? 0xFFFFFF : 0xD8D8D8);
            }
        }
        // centre: what is under the cursor (or the current selection), shrunk to fit the hub
        int shown = hovered >= 0 ? hovered : Math.max(0, current());
        List<FormattedCharSequence> hubLines = font.split(label(shown), 96);
        int hubCount = Math.min(3, hubLines.size());
        int widest = 1;
        for (int line = 0; line < hubCount; line++) widest = Math.max(widest, font.width(hubLines.get(line)));
        float fit = Math.min(1.0F, (INNER * 2.0F * scale - 8.0F) / widest);
        graphics.pose().pushPose();
        graphics.pose().translate(cx, cy, 0);
        graphics.pose().scale(fit, fit, 1);
        for (int line = 0; line < hubCount; line++) {
            graphics.drawCenteredString(font, hubLines.get(line), 0, -hubCount * 5 + line * 10, color(shown));
        }
        graphics.pose().popPose();
        drawDescription(graphics, description(shown), cx, cy + OUTER * scale + 10, height - 28);
        Component header = header();
        if (header != null) {
            graphics.drawCenteredString(font, header, (int) cx, (int) (cy - OUTER * scale - (pages() > 1 ? 38 : 22)), 0xFFFFFF);
        }
        // pages: arrows and a dot per page above the wheel
        if (pages() > 1) {
            int top = (int) (cy - OUTER * scale - 22);
            graphics.drawCenteredString(font, Component.literal("◀"), (int) cx - 44, top, overArrow(mouseX, mouseY, -1) ? 0xFFFFFF : 0x909090);
            graphics.drawCenteredString(font, Component.literal("▶"), (int) cx + 44, top, overArrow(mouseX, mouseY, 1) ? 0xFFFFFF : 0x909090);
            int dots = pages();
            for (int p = 0; p < dots; p++) {
                int px = (int) cx + (p - (dots - 1) / 2) * 12 - ((dots - 1) % 2) * 6;
                graphics.fill(px - 3, top + 2, px + 3, top + 8, p == page ? 0xFFE0E0FF : 0x80606070);
            }
        }
        Component pageLine = Component.translatable("rangi.wheel.pages", page + 1, pages());
        int pageHalf = font.width(pageLine) / 2 + 6;
        graphics.fill((int) cx - pageHalf, height - 27, (int) cx + pageHalf, height - 13, 0xC0101418);
        graphics.drawCenteredString(font, pageLine, (int) cx, height - 24, 0x909090);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    /**
     * The description, kept between the wheel and the page line: wrapped wider first, then shrunk
     * until it fits, over a dark backdrop so the HUD behind never shows through.
     */
    private void drawDescription(GuiGraphics graphics, Component text, float cx, float top, float bottom) {
        float room = Math.max(10.0F, bottom - top);
        int maxWidth = Math.max(220, width - 24);
        float fit = 1.0F;
        int wrap = 220;
        List<FormattedCharSequence> lines = font.split(text, wrap);
        // widen the column first (up to the screen), then shrink the text
        while (lines.size() * 10 > room && wrap < Math.min(maxWidth, 360)) {
            wrap = Math.min(Math.min(maxWidth, 360), wrap + 40);
            lines = font.split(text, wrap);
        }
        while (lines.size() * 10 * fit > room && fit > 0.4F) {
            fit -= 0.05F;
            wrap = (int) (Math.min(maxWidth, 360) / fit);
            lines = font.split(text, wrap);
        }
        int widest = 1;
        for (FormattedCharSequence line : lines) widest = Math.max(widest, font.width(line));
        float halfW = widest * fit / 2.0F + 6.0F, h = lines.size() * 10 * fit;
        graphics.fill((int) (cx - halfW), (int) top - 4, (int) (cx + halfW), (int) (top + h + 3), 0xC0101418);
        graphics.pose().pushPose();
        graphics.pose().translate(cx, top, 0);
        graphics.pose().scale(fit, fit, 1);
        int y = 0;
        for (FormattedCharSequence line : lines) {
            graphics.drawCenteredString(font, line, 0, y, 0xCFCFCF);
            y += 10;
        }
        graphics.pose().popPose();
    }

    /** Whether the mouse is over the page arrow on that side (-1 left, 1 right). */
    private boolean overArrow(double mx, double my, int side) {
        float cx = width / 2.0F, top = height / 2.0F - OUTER - 22;
        return pages() > 1 && Math.abs(mx - (cx + side * 44)) < 10 && my > top - 6 && my < top + 14;
    }

    /** A bright colour toned down for a filled, highlighted wedge (keeps white text readable). */
    private static int dim(int rgb) {
        int r = (rgb >> 16 & 255) * 3 / 5, g = (rgb >> 8 & 255) * 3 / 5, b = (rgb & 255) * 3 / 5;
        return r << 16 | g << 8 | b;
    }

    private void turn(int direction) {
        page = Math.floorMod(page + direction, pages());
        useKeyboard = false;
        hovered = -1;
    }

    private static void wedge(Matrix4f m, float cx, float cy, float inner, float outer, float start, float end, int argb) {
        float a = (argb >>> 24) / 255.0F;
        float r = (argb >> 16 & 0xFF) / 255.0F;
        float g = (argb >> 8 & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int s = 0; s <= ARC_STEPS; s++) {
            float t = Mth.lerp((float) s / ARC_STEPS, start, end);
            float cos = Mth.cos(t);
            float sin = Mth.sin(t);
            bb.vertex(m, cx + cos * outer, cy + sin * outer, 0).color(r, g, b, a).endVertex();
            bb.vertex(m, cx + cos * inner, cy + sin * inner, 0).color(r, g, b, a).endVertex();
        }
        BufferUploader.drawWithShader(bb.end());
    }

    private static int withAlpha(int rgb, int alpha) {
        return alpha << 24 | rgb & 0xFFFFFF;
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (key().matches(keyCode, scanCode) && !sticky) {
            if (net.minecraft.Util.getMillis() - openedAt < TAP_MS || hovered < 0) {
                sticky = true; // stay open: pick with touchpad, mouse or keyboard
            } else {
                choose();
            }
            return true;
        }
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // the guide, on what is pointed at here
        if (RangiKeys.GUIDE.matches(keyCode, scanCode)) {
            var mc = net.minecraft.client.Minecraft.getInstance();
            var on = guideFor(hovered);
            mc.tell(() -> mc.setScreen(new GuideScreen(on)));
            return true;
        }
        int count = size();
        if (count == 0) { onClose(); return true; }
        if (sticky && key().matches(keyCode, scanCode)) {
            choose();
            return true;
        }
        switch (keyCode) {
            case org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT, org.lwjgl.glfw.GLFW.GLFW_KEY_D, org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN -> {
                step(1, count);
                return true;
            }
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT, org.lwjgl.glfw.GLFW.GLFW_KEY_A, org.lwjgl.glfw.GLFW.GLFW_KEY_UP -> {
                step(-1, count);
                return true;
            }
            case org.lwjgl.glfw.GLFW.GLFW_KEY_E, org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN -> {
                turn(1);
                return true;
            }
            case org.lwjgl.glfw.GLFW.GLFW_KEY_Q, org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP -> {
                turn(-1);
                return true;
            }
            case org.lwjgl.glfw.GLFW.GLFW_KEY_TAB -> {
                turn((modifiers & org.lwjgl.glfw.GLFW.GLFW_MOD_SHIFT) != 0 ? -1 : 1);
                return true;
            }
            case org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER, org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE -> {
                if (hovered < 0) {
                    hovered = keyboardIndex;
                }
                choose();
                return true;
            }
            default -> {
            }
        }
        if (keyCode >= org.lwjgl.glfw.GLFW.GLFW_KEY_1 && keyCode <= org.lwjgl.glfw.GLFW.GLFW_KEY_8) {
            // 1..8 pick on the shown page
            int index = first() + keyCode - org.lwjgl.glfw.GLFW.GLFW_KEY_1;
            if (index < first() + onPage()) {
                hovered = index;
                choose();
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        turn(delta > 0 ? -1 : 1);
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (int side : new int[]{-1, 1}) {
            if (overArrow(mouseX, mouseY, side)) {
                turn(side);
                return true;
            }
        }
        if (hovered >= 0) {
            choose();
        } else {
            onClose(); // click in the middle: cancel
        }
        return true;
    }

    private void step(int direction, int count) {
        if (!useKeyboard) {
            keyboardIndex = hovered >= 0 ? hovered : keyboardIndex;
        }
        keyboardIndex = Math.floorMod(keyboardIndex + direction, count);
        useKeyboard = true;
        hovered = keyboardIndex;
        page = keyboardIndex / PAGE_SIZE; // stepping past the last wedge turns the page
    }

    /** Which ability the guide opens on from here, with this entry pointed at (-1: none): the one chosen, unless a wheel knows better. */
    protected io.github.miguellopesdel.rangi.ability.RangiAbility guideFor(int index) {
        return ClientAbilityState.selected();
    }

    private void choose() {
        if (hovered >= 0) {
            pick(hovered);
        }
        onClose();
    }
}
