package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.RevelationQueryPacket;
import io.github.miguellopesdel.rangi.revelation.Revelation;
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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.common.Tags;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Revelation search: four tabs (blocks, creatures, drops, structures) over everything every
 * installed mod registers, filtered as you type. The list sits on the left, what the server
 * knows about the highlighted entry on the right.
 *
 * <p>Keyboard first: typing always goes to the search; arrows move, Tab / Shift+Tab switch tabs,
 * Enter acts (Shift+Enter pulls blocks), Esc closes. "@name" filters by mod.
 */
public final class RevelationScreen extends Screen {
    private static final int ACCENT = RangiAbility.REVELATION.color;
    private static final int ROW_H = 22, TAB_H = 18, PAD = 10;
    /** Wait this long on an entry before asking the server about it. */
    private static final long INFO_DELAY_MS = 120;

    private enum Tab {
        BLOCKS(Revelation.Kind.BLOCK, new ItemStack(Items.DIAMOND_ORE)),
        MOBS(Revelation.Kind.MOB, new ItemStack(Items.ZOMBIE_HEAD)),
        DROPS(Revelation.Kind.ITEM, new ItemStack(Items.ROTTEN_FLESH)),
        STRUCTURES(Revelation.Kind.STRUCTURE, new ItemStack(Items.FILLED_MAP)),
        PLAYERS(Revelation.Kind.PLAYER, new ItemStack(Items.PLAYER_HEAD));

        final Revelation.Kind kind;
        final ItemStack icon;

        Tab(Revelation.Kind kind, ItemStack icon) {
            this.kind = kind;
            this.icon = icon;
        }

        Component title() {
            return Component.translatable("rangi.revelation.tab." + name().toLowerCase(Locale.ROOT));
        }
    }

    /** One thing that can be searched for. */
    private record Entry(ResourceLocation id, Component name, String mod, ItemStack icon, int swatch, boolean known,
                         String haystack, EntityType<?> type) { }

    private final Map<Tab, List<Entry>> all = new EnumMap<>(Tab.class);
    private final Map<EntityType<?>, LivingEntity> previews = new HashMap<>();
    private Tab tab;
    private List<Entry> view = List.of();
    private EditBox search;
    private int selected;
    private float scroll, scrollTarget;
    private boolean onlyKnown = true;
    private long selectedAt, openedAt;
    private ResourceLocation asked;
    private long lastClickAt;
    private int lastClickIndex = -1;
    /** The creature to draw this frame, drawn last, outside the panel's opening slide. */
    private LivingEntity pendingPreview;
    private int previewX, previewBottom;

    // layout
    private int px, py, pw, ph, listX, listY, listW, listH, sideX, sideW;

    /** Whether this is the screen for choosing what the prospecting hands go after: blocks only, and one thing to do. */
    private final boolean prospect;
    /** For the prospecting hands: the blocks picked with Ctrl, in the order picked; and whether that order is their priority. */
    private final List<ResourceLocation> picked = new ArrayList<>();
    private boolean byPriority;

    public RevelationScreen(int kind) {
        this(kind, false);
    }

    /** The same screen, for the prospecting hands: what blocks to go after. */
    public static RevelationScreen prospecting() {
        return new RevelationScreen(Revelation.Kind.BLOCK.ordinal(), true);
    }

    private RevelationScreen(int kind, boolean prospect) {
        super(Component.translatable(prospect ? "rangi.arms.6" : "rangi.ability.revelation"));
        this.prospect = prospect;
        this.tab = switch (Revelation.Kind.values()[Mth.clamp(kind, 0, Revelation.Kind.values().length - 1)]) {
            case MOB -> Tab.MOBS;
            case ITEM -> Tab.DROPS;
            case STRUCTURE -> Tab.STRUCTURES;
            case PLAYER -> Tab.PLAYERS;
            default -> Tab.BLOCKS;
        };
        openedAt = Util.getMillis();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        pw = Math.min(width - 24, 460);
        ph = Math.min(height - 24, 290);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        sideW = Math.max(130, (int) (pw * 0.40));
        sideX = px + pw - sideW - PAD;
        listX = px + PAD;
        listW = sideX - listX - 8;
        int searchY = py + 30 + TAB_H + 8;
        listY = searchY + 22;
        listH = py + ph - 22 - listY;
        String keep = search == null ? "" : search.getValue();
        search = new EditBox(font, listX + 20, searchY + 4, listW - 26, 12, Component.translatable("rangi.revelation.search"));
        search.setBordered(false);
        search.setMaxLength(80);
        search.setTextColor(0xFFFFFF);
        search.setHint(Component.translatable("rangi.revelation.search_hint").withStyle(ChatFormatting.DARK_GRAY));
        search.setValue(keep);
        search.setResponder(text -> refilter(true));
        addRenderableWidget(search);
        setInitialFocus(search);
        if (all.isEmpty()) build();
        refilter(false);
    }

    // ------------------------------------------------------------------ data

    private static String modName(String namespace) {
        return ModList.get().getModContainerById(namespace).map(c -> c.getModInfo().getDisplayName()).orElse(namespace);
    }

    private void build() {
        List<Entry> blocks = new ArrayList<>();
        for (Block block : ForgeRegistries.BLOCKS) {
            ResourceLocation id = ForgeRegistries.BLOCKS.getKey(block);
            if (id == null || block.defaultBlockState().isAir()) continue;
            ItemStack icon = new ItemStack(block.asItem());
            if (icon.isEmpty() && block instanceof LiquidBlock liquid) icon = new ItemStack(liquid.getFluid().getBucket());
            boolean ore = block.defaultBlockState().is(Tags.Blocks.ORES);
            blocks.add(entry(id, block.getName(), icon, block.defaultMapColor().col, true, null, ore ? "\u0000" : ""));
        }
        blocks.sort(Comparator.comparing((Entry e) -> !e.haystack().startsWith("\u0000")).thenComparing(e -> e.name().getString()));
        all.put(Tab.BLOCKS, blocks);

        List<Entry> mobs = new ArrayList<>();
        for (EntityType<?> type : ForgeRegistries.ENTITY_TYPES) {
            if (!Seeker.living(type) || type == EntityType.ARMOR_STAND) continue;
            ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(type);
            if (id == null) continue;
            var egg = ForgeSpawnEggItem.fromEntityType(type);
            ItemStack icon = egg == null ? ItemStack.EMPTY : new ItemStack(egg);
            mobs.add(entry(id, type.getDescription(), icon, 0x8060A0, ClientRevelation.naturalMobs.contains(id), type, ""));
        }
        mobs.sort(Comparator.comparing(e -> e.name().getString()));
        all.put(Tab.MOBS, mobs);

        List<Entry> items = new ArrayList<>();
        for (Item item : ForgeRegistries.ITEMS) {
            ResourceLocation id = ForgeRegistries.ITEMS.getKey(item);
            if (id == null || item == Items.AIR) continue;
            items.add(entry(id, item.getDescription(), new ItemStack(item), 0, ClientRevelation.droppedItems.contains(id), null, ""));
        }
        items.sort(Comparator.comparing(e -> e.name().getString()));
        all.put(Tab.DROPS, items);

        List<Entry> structures = new ArrayList<>();
        for (ResourceLocation id : ClientRevelation.structureList) {
            // the places of the space stand out from the structures of the worlds
            boolean place = io.github.miguellopesdel.rangi.beyond.BeyondAtlas.seekKind(id) != null;
            structures.add(entry(id, Seeker.structureName(id), new ItemStack(place ? Items.ENDER_EYE : Items.FILLED_MAP), 0, true, null, ""));
        }
        structures.sort(Comparator.comparing(e -> e.name().getString()));
        all.put(Tab.STRUCTURES, structures);

        List<Entry> players = new ArrayList<>();
        for (int i = 0; i < ClientRevelation.players.size() && i < ClientRevelation.playerNames.size(); i++) {
            String name = ClientRevelation.playerNames.get(i);
            ItemStack head = new ItemStack(Items.PLAYER_HEAD);
            head.getOrCreateTag().putString("SkullOwner", name); // their own face
            String hay = name.toLowerCase(Locale.ROOT);
            players.add(new Entry(ClientRevelation.players.get(i), Component.literal(name), "", head, 0, true, hay, null));
        }
        players.sort(Comparator.comparing(e -> e.name().getString().toLowerCase(Locale.ROOT)));
        all.put(Tab.PLAYERS, players);
    }

    private static Entry entry(ResourceLocation id, Component name, ItemStack icon, int swatch, boolean known, EntityType<?> type, String prefix) {
        String mod = modName(id.getNamespace());
        String hay = prefix + (name.getString() + " " + id + " " + mod).toLowerCase(Locale.ROOT);
        return new Entry(id, name, mod, icon, swatch, known, hay, type);
    }

    private boolean filtersKnown() {
        return tab == Tab.MOBS || tab == Tab.DROPS;
    }

    private void refilter(boolean resetSelection) {
        String query = search == null ? "" : search.getValue().toLowerCase(Locale.ROOT).trim();
        String[] words = query.isEmpty() ? new String[0] : query.split("\\s+");
        List<Entry> out = new ArrayList<>();
        for (Entry e : all.getOrDefault(tab, List.of())) {
            if (filtersKnown() && onlyKnown && !e.known()) continue;
            boolean ok = true;
            for (String w : words) {
                if (w.startsWith("@")) {
                    String m = w.substring(1);
                    if (!e.mod().toLowerCase(Locale.ROOT).contains(m) && !e.id().getNamespace().contains(m)) { ok = false; break; }
                } else if (!e.haystack().contains(w)) { ok = false; break; }
            }
            if (ok) out.add(e);
        }
        view = out;
        if (resetSelection) {
            select(0);
            scroll = scrollTarget = 0;
        } else {
            select(Mth.clamp(selected, 0, Math.max(0, view.size() - 1)));
        }
    }

    private Entry current() {
        return selected >= 0 && selected < view.size() ? view.get(selected) : null;
    }

    private void select(int index) {
        int clamped = view.isEmpty() ? 0 : Mth.clamp(index, 0, view.size() - 1);
        if (clamped != selected) selectedAt = Util.getMillis();
        selected = clamped;
        int top = selected * ROW_H, bottom = top + ROW_H;
        if (top < scrollTarget) scrollTarget = top;
        if (bottom > scrollTarget + listH) scrollTarget = bottom - listH;
        clampScroll();
    }

    private void clampScroll() {
        scrollTarget = Mth.clamp(scrollTarget, 0, Math.max(0, view.size() * ROW_H - listH));
    }

    /** The tabs there are: for the prospecting hands, only blocks. */
    private Tab[] tabs() {
        return prospect ? new Tab[]{Tab.BLOCKS} : Tab.values();
    }

    private void switchTab(Tab next) {
        if (next == tab) return;
        tab = next;
        asked = null;
        refilter(true);
        click();
    }

    private void click() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.6F, 0.25F));
    }

    // ------------------------------------------------------------------ actions

    private void act(boolean alternate) {
        Entry e = current();
        if (e == null) return;
        // for the prospecting hands, there is one thing to do: go after what was picked (or, nothing picked, this)
        if (prospect) {
            List<ResourceLocation> chosen = picked.isEmpty() ? List.of(e.id()) : List.copyOf(picked);
            RangiNetwork.CHANNEL.sendToServer(new io.github.miguellopesdel.rangi.network.ProspectChoicePacket(chosen, byPriority));
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, 1.2F, 0.8F));
            onClose();
            return;
        }
        Revelation.Action action = switch (tab) {
            case BLOCKS -> alternate ? Revelation.Action.PULL : Revelation.Action.REVEAL;
            case DROPS -> alternate ? Revelation.Action.CONTAINERS : Revelation.Action.LOCATE;
            default -> Revelation.Action.LOCATE;
        };
        RangiNetwork.CHANNEL.sendToServer(new RevelationQueryPacket(tab.kind, e.id(), action));
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, 1.2F, 0.8F));
        onClose();
    }

    /** Ctrl on a block (prospecting): picked, or, picked already, let go of. */
    private void pick(Entry e) {
        if (e == null) return;
        if (!picked.remove(e.id())) picked.add(e.id());
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), picked.contains(e.id()) ? 1.4F : 0.9F));
    }

    @Override
    public void tick() {
        search.tick();
        Entry e = current();
        if (e != null && !e.id().equals(asked) && Util.getMillis() - selectedAt > INFO_DELAY_MS
                && ClientRevelation.info(tab.kind.ordinal(), e.id()) == null) {
            asked = e.id();
            RangiNetwork.CHANNEL.sendToServer(new RevelationQueryPacket(tab.kind, e.id(), Revelation.Action.INFO));
        }
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        float ease = slide();
        scroll += (scrollTarget - scroll) * 0.35F;
        if (Math.abs(scrollTarget - scroll) < 0.3F) scroll = scrollTarget;

        // dim the world, deeper at the edges
        g.fillGradient(0, 0, width, height, alpha(0x000000, 0.55F * ease), alpha(0x0A0010, 0.75F * ease));

        g.pose().pushPose();
        g.pose().translate(0, (1.0F - ease) * 10.0F, 0);
        drawPanel(g);
        drawHeader(g, mouseX, mouseY);
        drawSearch(g);
        drawList(g, mouseX, mouseY);
        drawSide(g, mouseX, mouseY);
        drawFooter(g);
        super.render(g, mouseX, mouseY, partial);
        g.pose().popPose();
        if (pendingPreview != null) drawPreview(g, mouseX, mouseY);
        drawTooltips(g, mouseX, mouseY);
    }

    private static int alpha(int rgb, float a) {
        return ((int) (Mth.clamp(a, 0, 1) * 255) << 24) | (rgb & 0xFFFFFF);
    }

    private void drawPanel(GuiGraphics g) {
        // soft outer glow
        for (int i = 1; i <= 6; i++) {
            g.renderOutline(px - i, py - i, pw + 2 * i, ph + 2 * i, alpha(ACCENT, 0.10F - i * 0.014F));
        }
        g.fillGradient(px, py, px + pw, py + ph, 0xF2120A1C, 0xF2070410);
        g.renderOutline(px, py, pw, ph, alpha(ACCENT, 0.85F));
        // a light sheen across the top
        g.fillGradient(px + 1, py + 1, px + pw - 1, py + 26, alpha(ACCENT, 0.16F), alpha(ACCENT, 0.0F));
        // divider between list and details
        g.fillGradient(sideX - 5, py + 30 + TAB_H + 8, sideX - 4, py + ph - 22, alpha(ACCENT, 0.0F), alpha(ACCENT, 0.4F));
    }

    private void drawHeader(GuiGraphics g, int mouseX, int mouseY) {
        ClientRevelation.diamond(g, px + PAD + 4, py + 13, 4, alpha(ACCENT, 1.0F));
        ClientRevelation.diamond(g, px + PAD + 4, py + 13, 1, 0xFFFFFFFF);
        g.drawString(font, title, px + PAD + 14, py + 9, 0xFFFFFFFF, true);
        String count = String.format(Locale.ROOT, "%,d", view.size());
        Component found = Component.translatable("rangi.revelation.count", count);
        g.drawString(font, found, px + pw - PAD - font.width(found), py + 9, 0xFF9F8FC8, false);

        int tx = px + PAD, ty = py + 30;
        for (Tab t : tabs()) {
            int w = tabWidth(t);
            boolean active = t == tab, hover = inside(mouseX, mouseY, tx, ty, w, TAB_H);
            if (active) {
                g.fillGradient(tx, ty, tx + w, ty + TAB_H, alpha(ACCENT, 0.45F), alpha(ACCENT, 0.22F));
                g.fill(tx, ty + TAB_H - 1, tx + w, ty + TAB_H, alpha(ACCENT, 1.0F));
            } else {
                g.fill(tx, ty, tx + w, ty + TAB_H, hover ? 0x40FFFFFF : 0x22FFFFFF);
            }
            g.pose().pushPose();
            g.pose().translate(tx + 3, ty + 1, 0);
            g.renderItem(t.icon, 0, 0);
            g.pose().popPose();
            if (w > 24) g.drawString(font, t.title(), tx + 22, ty + 5, active ? 0xFFFFFFFF : hover ? 0xFFE0D6F0 : 0xFF9F8FC8, false);
            tx += w + 4;
        }
        if (filtersKnown()) {
            Component chip = Component.translatable("rangi.revelation.only_known");
            int cw = font.width(chip) + 18, cx = px + pw - PAD - cw;
            boolean hover = inside(mouseX, mouseY, cx, ty + 2, cw, TAB_H - 4);
            g.fill(cx, ty + 2, cx + cw, ty + TAB_H - 2, onlyKnown ? alpha(ACCENT, hover ? 0.5F : 0.35F) : (hover ? 0x40FFFFFF : 0x22FFFFFF));
            g.renderOutline(cx + 4, ty + 6, 7, 7, onlyKnown ? 0xFFFFFFFF : 0xFF9F8FC8);
            if (onlyKnown) g.fill(cx + 6, ty + 8, cx + 9, ty + 11, 0xFFFFFFFF);
            g.drawString(font, chip, cx + 14, ty + 5, onlyKnown ? 0xFFFFFFFF : 0xFF9F8FC8, false);
        }
    }

    private int fullTabWidth(Tab t) {
        return font.width(t.title()) + 28;
    }

    /** Tabs show their names while they fit beside the chip; otherwise only the open one does. */
    private int tabWidth(Tab t) {
        int needed = PAD * 2 + 90;
        for (Tab each : tabs()) needed += fullTabWidth(each) + 4;
        return needed <= pw || t == tab ? fullTabWidth(t) : 22;
    }

    private void drawSearch(GuiGraphics g) {
        int sx = listX, sy = py + 30 + TAB_H + 8, sw = listW, sh = 18;
        g.fill(sx, sy, sx + sw, sy + sh, 0xFF0B0614);
        g.renderOutline(sx, sy, sw, sh, search.isFocused() ? alpha(ACCENT, 0.9F) : 0x60A070FF);
        // magnifying glass
        int ix = sx + 6, iy = sy + 4;
        g.renderOutline(ix, iy, 7, 7, 0xFFB8A8E0);
        g.fill(ix + 6, iy + 6, ix + 9, iy + 9, 0xFFB8A8E0);
    }

    private void drawList(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(listX, listY, listX + listW, listY + listH, 0x60000000);
        if (view.isEmpty()) {
            Component none = Component.translatable("rangi.revelation.nothing");
            g.drawString(font, none, listX + (listW - font.width(none)) / 2, listY + listH / 2 - 4, 0xFF6F6488, false);
            return;
        }
        g.enableScissor(listX, listY, listX + listW, listY + listH);
        int first = Math.max(0, (int) (scroll / ROW_H));
        int last = Math.min(view.size() - 1, (int) ((scroll + listH) / ROW_H) + 1);
        int hovered = rowAt(mouseX, mouseY);
        for (int i = first; i <= last; i++) {
            Entry e = view.get(i);
            int y = listY + i * ROW_H - (int) scroll;
            boolean sel = i == selected, hover = i == hovered;
            if (sel) {
                g.fillGradient(listX, y, listX + listW, y + ROW_H, alpha(ACCENT, 0.38F), alpha(ACCENT, 0.16F));
                g.fill(listX, y, listX + 2, y + ROW_H, 0xFFFFFFFF);
            } else if (hover) {
                g.fill(listX, y, listX + listW, y + ROW_H, 0x22FFFFFF);
            } else if (i % 2 == 1) {
                g.fill(listX, y, listX + listW, y + ROW_H, 0x0CFFFFFF);
            }
            drawIcon(g, e, listX + 5, y + 3);
            int textX = listX + 26, textW = listW - 30;
            int order = prospect ? picked.indexOf(e.id()) : -1;
            if (order >= 0) {
                // picked: its place in the order, at the row's end
                String n = String.valueOf(order + 1);
                int bx = listX + listW - 10 - Math.max(12, font.width(n) + 6);
                g.fill(bx, y + 5, listX + listW - 10, y + ROW_H - 5, alpha(ACCENT, 0.9F));
                g.drawString(font, n, bx + (listX + listW - 10 - bx - font.width(n)) / 2, y + 7, 0xFFFFFFFF, false);
                g.fill(listX, y, listX + 2, y + ROW_H, alpha(ACCENT, 0.9F));
                textW -= 22;
            }
            int nameColor = e.known() ? 0xFFFFFFFF : 0xFF8A8098;
            g.drawString(font, ellipsize(e.name().getString(), textW), textX, y + 3, nameColor, false);
            g.pose().pushPose();
            g.pose().translate(textX, y + 13, 0);
            g.pose().scale(0.75F, 0.75F, 1);
            String sub = tab == Tab.PLAYERS ? Component.translatable("rangi.revelation.player.online").getString()
                    : e.mod() + (e.known() || !filtersKnown() ? "" : "  ·  " + Component.translatable("rangi.revelation.unknown_source").getString());
            g.drawString(font, ellipsize(sub, (int) (textW / 0.75F)), 0, 0, sel ? 0xFFD8C8F0 : 0xFF7F7398, false);
            g.pose().popPose();
        }
        g.disableScissor();
        // scrollbar
        int content = view.size() * ROW_H;
        if (content > listH) {
            int barH = Math.max(16, listH * listH / content);
            int barY = listY + (int) ((listH - barH) * (scroll / (content - listH)));
            g.fill(listX + listW - 3, listY, listX + listW - 1, listY + listH, 0x20FFFFFF);
            g.fill(listX + listW - 3, barY, listX + listW - 1, barY + barH, alpha(ACCENT, 0.9F));
        }
        // fade the list's edges
        g.fillGradient(listX, listY, listX + listW - 4, listY + 6, 0x80000000, 0x00000000);
        g.fillGradient(listX, listY + listH - 6, listX + listW - 4, listY + listH, 0x00000000, 0x80000000);
    }

    private void drawIcon(GuiGraphics g, Entry e, int x, int y) {
        if (!e.icon().isEmpty()) {
            g.renderItem(e.icon(), x, y);
            return;
        }
        // nothing to show as an item: a coloured gem with the name's first letter
        int color = e.swatch() == 0 ? ACCENT : e.swatch();
        g.fill(x + 1, y + 1, x + 15, y + 15, alpha(color, 0.85F));
        g.renderOutline(x + 1, y + 1, 14, 14, 0x90FFFFFF);
        String letter = e.name().getString().isEmpty() ? "?" : e.name().getString().substring(0, 1).toUpperCase(Locale.ROOT);
        g.drawString(font, letter, x + 8 - font.width(letter) / 2, y + 4, 0xFFFFFFFF, true);
    }

    private void drawSide(GuiGraphics g, int mouseX, int mouseY) {
        int x = sideX, y = py + 30 + TAB_H + 8, w = sideW, h = py + ph - 22 - y;
        g.fill(x, y, x + w, y + h, 0x50000000);
        Entry e = current();
        if (e == null) return;
        // preview
        int previewH = 58;
        g.fillGradient(x, y, x + w, y + previewH, alpha(ACCENT, 0.18F), alpha(ACCENT, 0.02F));
        pendingPreview = e.type() == null ? null : previewOf(e.type());
        if (pendingPreview != null) {
            previewX = x + w / 2;
            previewBottom = y + previewH - 6 + (int) ((1.0F - slide()) * 10.0F);
        } else {
            g.pose().pushPose();
            g.pose().translate(x + w / 2.0F - 20, y + 9, 0);
            g.pose().scale(2.5F, 2.5F, 1);
            if (!e.icon().isEmpty()) g.renderItem(e.icon(), 0, 0);
            else drawIcon(g, e, 0, 0);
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
        String origin = tab == Tab.PLAYERS ? Component.translatable("rangi.revelation.player.online").getString() : e.mod() + "  ·  " + e.id();
        g.drawString(font, ellipsize(origin, (int) ((w - 12) / 0.75F)), 0, 0, 0xFF7F7398, false);
        g.pose().popPose();
        ty += 11;

        // buttons at the bottom of the side panel
        int buttonsY = y + h - 20;
        List<Component> lines = ClientRevelation.info(tab.kind.ordinal(), e.id());
        g.enableScissor(x, ty, x + w, buttonsY - 3);
        if (lines == null) {
            int dots = (int) (Util.getMillis() / 250 % 4);
            g.drawString(font, ".".repeat(dots), x + 6, ty + 2, 0xFF9F8FC8, false);
        } else {
            for (Component line : lines) {
                for (FormattedCharSequence part : font.split(line, w - 12)) {
                    if (ty > buttonsY - (prospect ? 26 : 0)) break;
                    g.drawString(font, part, x + 6, ty, 0xFFFFFFFF, false);
                    ty += 10;
                }
            }
        }
        g.disableScissor();
        if (prospect) {
            // what was picked, and how the arms are shared among it
            if (!picked.isEmpty()) {
                Component share = Component.translatable(byPriority ? "rangi.prospect.share.priority" : "rangi.prospect.share.alike");
                g.drawString(font, ellipsize(Component.translatable("rangi.prospect.picked", picked.size()).getString() + "  ·  " + share.getString(), w - 12),
                        x + 6, buttonsY - 22, 0xFFE0D6F0, false);
                g.drawString(font, ellipsize(Component.translatable("rangi.prospect.keys").getString(), w - 12), x + 6, buttonsY - 11, 0xFF7F7398, false);
            } else {
                g.drawString(font, ellipsize(Component.translatable("rangi.prospect.keys").getString(), w - 12), x + 6, buttonsY - 11, 0xFF7F7398, false);
            }
            Component go = picked.isEmpty() ? Component.translatable("rangi.prospect.go")
                    : Component.translatable("rangi.prospect.go_many", picked.size());
            button(g, x + 5, buttonsY, w - 10, go, "⏎", mouseX, mouseY, true);
        } else if (tab == Tab.BLOCKS || tab == Tab.DROPS) {
            int bw = (w - 15) / 2;
            boolean blocks = tab == Tab.BLOCKS;
            button(g, x + 5, buttonsY, bw, Component.translatable(blocks ? "rangi.revelation.action.reveal" : "rangi.revelation.action.origin"), "⏎", mouseX, mouseY, true);
            button(g, x + 10 + bw, buttonsY, bw, Component.translatable(blocks ? "rangi.revelation.action.pull" : "rangi.revelation.action.containers"), "⇧⏎", mouseX, mouseY, false);
        } else {
            button(g, x + 5, buttonsY, w - 10, Component.translatable("rangi.revelation.action.locate"), "⏎", mouseX, mouseY, true);
        }
    }

    private void button(GuiGraphics g, int x, int y, int w, Component label, String key, int mouseX, int mouseY, boolean primary) {
        boolean hover = inside(mouseX, mouseY, x, y, w, 16);
        if (primary) g.fillGradient(x, y, x + w, y + 16, alpha(ACCENT, hover ? 0.95F : 0.75F), alpha(ACCENT, hover ? 0.7F : 0.5F));
        else g.fill(x, y, x + w, y + 16, hover ? 0x50FFFFFF : 0x30FFFFFF);
        g.renderOutline(x, y, w, 16, primary ? 0xFFFFFFFF : alpha(ACCENT, 0.8F));
        int lw = font.width(label);
        g.drawString(font, label, x + (w - lw) / 2, y + 4, 0xFFFFFFFF, true);
        g.pose().pushPose();
        g.pose().translate(x + w - 3 - font.width(key) * 0.6F, y + 11, 0);
        g.pose().scale(0.6F, 0.6F, 1);
        g.drawString(font, key, 0, 0, 0xC0FFFFFF, false);
        g.pose().popPose();
    }

    /** The creature shown in the side panel, or null when it cannot be made outside the world. */
    private LivingEntity previewOf(EntityType<?> type) {
        if (previews.containsKey(type)) return previews.get(type);
        LivingEntity made = null;
        try {
            if (Minecraft.getInstance().level != null && type.create(Minecraft.getInstance().level) instanceof LivingEntity l) made = l;
        } catch (RuntimeException ex) {
            made = null;
        }
        previews.put(type, made);
        return made;
    }

    /** Draws the creature turning toward the mouse; one that cannot be drawn falls back to its icon. */
    private void drawPreview(GuiGraphics g, int mouseX, int mouseY) {
        LivingEntity entity = pendingPreview;
        float size = Math.max(entity.getBbHeight(), entity.getBbWidth() * 1.2F);
        int scale = (int) Mth.clamp(42.0F / Math.max(0.3F, size), 4.0F, 40.0F);
        try {
            InventoryScreen.renderEntityInInventoryFollowsMouse(g, previewX, previewBottom, scale,
                    previewX - mouseX, previewBottom - 30 - mouseY, entity);
        } catch (RuntimeException ex) {
            // Some creatures cannot be drawn outside the world: unwind what their renderer pushed
            // (this is drawn at the screen's root pose) and show their icon from now on.
            while (!g.pose().clear()) g.pose().popPose();
            previews.put(entity.getType(), null);
        }
    }

    private float slide() {
        float open = Mth.clamp((Util.getMillis() - openedAt) / 180.0F, 0.0F, 1.0F);
        return 1.0F - (1.0F - open) * (1.0F - open) * (1.0F - open);
    }

    private void drawFooter(GuiGraphics g) {
        Component hint = Component.translatable(switch (tab) {
            case BLOCKS -> "rangi.revelation.hint.blocks";
            case DROPS -> "rangi.revelation.hint.drops";
            case PLAYERS -> "rangi.revelation.hint.players";
            default -> "rangi.revelation.hint.search";
        });
        g.pose().pushPose();
        g.pose().translate(px + PAD, py + ph - 14, 0);
        g.pose().scale(0.75F, 0.75F, 1);
        g.drawString(font, hint, 0, 0, 0xFF7F7398, false);
        g.pose().popPose();
    }

    private void drawTooltips(GuiGraphics g, int mouseX, int mouseY) {
        int row = rowAt(mouseX, mouseY);
        if (row >= 0 && row < view.size()) {
            Entry e = view.get(row);
            if (font.width(e.name()) > listW - 30) g.renderTooltip(font, e.name(), mouseX, mouseY);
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
        int tx = px + PAD, ty = py + 30;
        for (Tab t : tabs()) {
            int w = tabWidth(t);
            if (inside(mx, my, tx, ty, w, TAB_H)) {
                switchTab(t);
                return true;
            }
            tx += w + 4;
        }
        if (filtersKnown()) {
            Component chip = Component.translatable("rangi.revelation.only_known");
            int cw = font.width(chip) + 18, cx = px + pw - PAD - cw;
            if (inside(mx, my, cx, ty + 2, cw, TAB_H - 4)) {
                onlyKnown = !onlyKnown;
                refilter(true);
                click();
                return true;
            }
        }
        int row = rowAt(mx, my);
        if (row >= 0 && prospect && hasControlDown()) {
            select(row);
            pick(current());
            return true;
        }
        if (row >= 0) {
            long now = Util.getMillis();
            boolean twice = row == lastClickIndex && now - lastClickAt < 350;
            select(row);
            lastClickIndex = row;
            lastClickAt = now;
            if (twice) act(hasShiftDown());
            return true;
        }
        int y = py + 30 + TAB_H + 8, h = py + ph - 22 - y, buttonsY = y + h - 20;
        if (current() != null && inside(mx, my, sideX + 5, buttonsY, sideW - 10, 16)) {
            if (!prospect && (tab == Tab.BLOCKS || tab == Tab.DROPS)) act(mx >= sideX + 10 + (sideW - 15) / 2.0);
            else act(false);
            return true;
        }
        boolean handled = super.mouseClicked(mx, my, button);
        setFocused(search);
        search.setFocused(true);
        return handled;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        scrollTarget -= (float) (delta * ROW_H * 2);
        clampScroll();
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        switch (key) {
            case GLFW.GLFW_KEY_ESCAPE -> {
                onClose();
                return true;
            }
            case GLFW.GLFW_KEY_DOWN -> { select(selected + 1); return true; }
            case GLFW.GLFW_KEY_UP -> { select(selected - 1); return true; }
            case GLFW.GLFW_KEY_PAGE_DOWN -> { select(selected + Math.max(1, listH / ROW_H - 1)); return true; }
            case GLFW.GLFW_KEY_PAGE_UP -> { select(selected - Math.max(1, listH / ROW_H - 1)); return true; }
            case GLFW.GLFW_KEY_TAB -> {
                Tab[] all = tabs();
                int at = java.util.Arrays.asList(all).indexOf(tab);
                switchTab(all[Math.floorMod(at + (hasShiftDown() ? -1 : 1), all.length)]);
                return true;
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (prospect && hasControlDown()) pick(current());
                else act(hasShiftDown());
                return true;
            }
            default -> { }
        }
        if (hasControlDown() && key >= GLFW.GLFW_KEY_1 && key - GLFW.GLFW_KEY_1 < tabs().length) {
            switchTab(tabs()[key - GLFW.GLFW_KEY_1]);
            return true;
        }
        if (prospect && key == GLFW.GLFW_KEY_P && hasControlDown()) { byPriority = !byPriority; return true; }
        if (key == GLFW.GLFW_KEY_HOME && hasControlDown()) { select(0); return true; }
        if (key == GLFW.GLFW_KEY_END && hasControlDown()) { select(view.size() - 1); return true; }
        // everything else (letters included, even the inventory key) types into the search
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
