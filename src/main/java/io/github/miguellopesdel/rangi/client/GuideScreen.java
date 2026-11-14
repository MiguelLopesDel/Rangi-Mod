package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.AbilityVariants;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The guide: every ability the player holds, listed on the left; on the right, what it does in full, page by
 * page: what it is, its keys (as the player has them set), each of its variants, and how it goes with the rest.
 * Opened with its own key, on the ability chosen (or, from a wheel, on the one pointed at).
 */
public class GuideScreen extends Screen {
    private static final int LIST_W = 150, PAD = 10, ROW = 14;
    private final List<RangiAbility> abilities = new ArrayList<>();
    private int page;
    private double scroll;
    private List<Row> rows = List.of();

    private record Row(FormattedCharSequence text, int color, int indent) {
    }

    public GuideScreen(RangiAbility on) {
        super(Component.translatable("rangi.guide.title"));
        for (RangiAbility a : RangiAbility.values()) if (ClientAbilityState.has(a)) abilities.add(a);
        if (abilities.isEmpty()) abilities.add(on);
        page = Math.max(0, abilities.indexOf(on));
    }

    @Override
    protected void init() {
        rows = layout(abilities.get(page));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ the page

    private int textWidth() {
        return Math.max(120, width - LIST_W - PAD * 4);
    }

    private List<Row> layout(RangiAbility a) {
        List<Row> out = new ArrayList<>();
        int w = textWidth();
        heading(out, a.displayName().copy().withStyle(s -> s.withColor(a.color)), w);
        paragraph(out, a.description(), w, 0xD8D8D8, 0);
        section(out, "rangi.guide.section.controls", w);
        String id = a.id();
        String controls = "rangi.guide." + id + ".controls";
        paragraph(out, keys(I18n.exists(controls) ? controls : "rangi.guide.controls.default"), w, 0xE8E0C8, 0);
        int n = AbilityVariants.count(a);
        if (n > 0) {
            section(out, "rangi.guide.section.variants", w);
            for (int i = 0; i < n; i++) entry(out, AbilityVariants.name(a, i), AbilityVariants.key(a, i) + ".desc", w, a.color);
        }
        if (a == RangiAbility.ARMS) armsExtras(out, w);
        String with = "rangi.guide." + id + ".interactions";
        if (I18n.exists(with)) {
            section(out, "rangi.guide.section.interactions", w);
            paragraph(out, keys(with), w, 0xC8D8E8, 0);
        }
        return out;
    }

    /** The arms have more than their techniques: what the hand does with what it holds, shapes, postures, gestures. */
    private void armsExtras(List<Row> out, int w) {
        int c = RangiAbility.ARMS.color;
        section(out, "rangi.guide.arms.fates", w);
        for (var f : io.github.miguellopesdel.rangi.arms.Grasp.Fate.values()) {
            String k = "rangi.grasp." + f.name().toLowerCase(Locale.ROOT);
            entry(out, Component.translatable(k), k + ".desc", w, c);
        }
        section(out, "rangi.guide.arms.scopes", w);
        StringBuilder scopes = new StringBuilder();
        for (var s : io.github.miguellopesdel.rangi.arms.Uproot.Scope.values())
            scopes.append(scopes.length() > 0 ? " · " : "").append(I18n.get("rangi.uproot.scope." + s.name().toLowerCase(Locale.ROOT)));
        paragraph(out, Component.literal(scopes.toString()), w, 0xD8D8D8, 8);
        paragraph(out, keys("rangi.guide.arms.scopes.desc"), w, 0xB8B8B8, 8);
        section(out, "rangi.guide.arms.shapes", w);
        paragraph(out, Component.translatable("rangi.guide.arms.dig", names(io.github.miguellopesdel.rangi.arms.Excavate.Shape.values().length, true)), w, 0xD8D8D8, 8);
        paragraph(out, Component.translatable("rangi.guide.arms.build", names(io.github.miguellopesdel.rangi.arms.Build.Shape.values().length, false)), w, 0xD8D8D8, 8);
        section(out, "rangi.guide.arms.postures", w);
        paragraph(out, keys("rangi.guide.arms.postures.desc"), w, 0xB8B8B8, 0);
        for (String k : new String[]{"rangi.arms.3", "rangi.arms.8", "rangi.posture.shield", "rangi.arms.5", "rangi.posture.platform", "rangi.posture.magnet"}) {
            entry(out, Component.translatable(k), k + ".desc", w, c);
        }
        section(out, "rangi.posture.gestures", w);
        for (String k : new String[]{"rangi.gesture.wave", "rangi.gesture.point", "rangi.gesture.fist"})
            entry(out, Component.translatable(k), k + ".desc", w, 0xE0A040);
    }

    private static Component names(int count, boolean dig) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < count; i++) {
            Component n = dig ? io.github.miguellopesdel.rangi.arms.Excavate.name(i) : io.github.miguellopesdel.rangi.arms.Build.name(i);
            b.append(i > 0 ? " · " : "").append(n.getString());
        }
        return Component.literal(b.toString());
    }

    private void heading(List<Row> out, Component text, int w) {
        for (FormattedCharSequence line : font.split(text.copy().withStyle(Style.EMPTY.withBold(true).withColor(text.getStyle().getColor())), w))
            out.add(new Row(line, 0xFFFFFF, 0));
        out.add(new Row(FormattedCharSequence.EMPTY, 0, 0));
    }

    private void section(List<Row> out, String key, int w) {
        out.add(new Row(FormattedCharSequence.EMPTY, 0, 0));
        for (FormattedCharSequence line : font.split(Component.translatable(key).withStyle(s -> s.withBold(true).withUnderlined(true)), w))
            out.add(new Row(line, 0xF0E0A0, 0));
    }

    private void entry(List<Row> out, Component name, String descKey, int w, int color) {
        for (FormattedCharSequence line : font.split(Component.literal("▸ ").append(name), w)) out.add(new Row(line, color, 0));
        if (I18n.exists(descKey)) paragraph(out, keys(descKey), w - 10, 0xC8C8C8, 10);
    }

    private void paragraph(List<Row> out, Component text, int w, int color, int indent) {
        for (FormattedCharSequence line : font.split(text, w - indent)) out.add(new Row(line, color, indent));
    }

    /** A text with the player's own keys put in for {use}, {cycle}, {wheel}, {secondary}, {postures}, {limbo}, {guide}. */
    private static MutableComponent keys(String key) {
        String s = I18n.get(key);
        s = s.replace("{use}", key(RangiKeys.USE_ABILITY)).replace("{cycle}", key(RangiKeys.CYCLE_MODE))
                .replace("{wheel}", key(RangiKeys.ABILITY_WHEEL)).replace("{secondary}", key(RangiKeys.FIRE_COSMIC_EYE))
                .replace("{postures}", key(RangiKeys.POSTURES)).replace("{limbo}", key(RangiKeys.MANAGE_LIMBO))
                .replace("{guide}", key(RangiKeys.GUIDE));
        return Component.literal(s);
    }

    private static String key(net.minecraft.client.KeyMapping k) {
        return k.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ drawing and moving about

    private int top() {
        return PAD + 16;
    }

    private int viewHeight() {
        return height - top() - PAD;
    }

    private double maxScroll() {
        return Math.max(0, rows.size() * 10 - viewHeight() + 10);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);
        g.drawString(font, getTitle().copy().withStyle(s -> s.withBold(true)), PAD, PAD, 0xFFFFFF, true);
        g.drawString(font, Component.translatable("rangi.guide.hint", key(RangiKeys.GUIDE)), PAD + LIST_W + PAD * 2, PAD, 0x909090, true);
        // the list
        for (int i = 0; i < abilities.size(); i++) {
            RangiAbility a = abilities.get(i);
            int y = top() + i * ROW;
            boolean on = i == page, over = mouseX >= PAD && mouseX < PAD + LIST_W && mouseY >= y - 2 && mouseY < y + ROW - 2;
            if (on || over) g.fill(PAD - 2, y - 2, PAD + LIST_W, y + ROW - 3, on ? 0x40FFFFFF : 0x20FFFFFF);
            g.drawString(font, a.displayName(), PAD + 4, y, on ? a.color : 0xC0C0C0, true);
        }
        // the page, scrolled, cut to its frame
        int x = PAD + LIST_W + PAD * 2, y0 = top();
        g.enableScissor(x - 2, y0 - 2, width - PAD, height - PAD);
        int y = y0 - (int) scroll;
        for (Row r : rows) {
            if (y > y0 - 12 && y < height) g.drawString(font, r.text(), x + r.indent(), y, r.color(), true);
            y += 10;
        }
        g.disableScissor();
        super.render(g, mouseX, mouseY, partial);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (mouseX >= PAD && mouseX < PAD + LIST_W) {
            int i = (int) Math.floor((mouseY - top() + 2) / ROW);
            if (i >= 0 && i < abilities.size() && i != page) {
                page = i;
                scroll = 0;
                rows = layout(abilities.get(page));
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        scroll = Mth.clamp(scroll - delta * 20, 0, maxScroll());
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (RangiKeys.GUIDE.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        switch (keyCode) {
            case org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN, org.lwjgl.glfw.GLFW.GLFW_KEY_S -> scroll = Mth.clamp(scroll + 20, 0, maxScroll());
            case org.lwjgl.glfw.GLFW.GLFW_KEY_UP, org.lwjgl.glfw.GLFW.GLFW_KEY_W -> scroll = Mth.clamp(scroll - 20, 0, maxScroll());
            case org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN -> scroll = Mth.clamp(scroll + viewHeight() - 20, 0, maxScroll());
            case org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP -> scroll = Mth.clamp(scroll - viewHeight() + 20, 0, maxScroll());
            default -> {
                return super.keyPressed(keyCode, scanCode, modifiers);
            }
        }
        return true;
    }
}
