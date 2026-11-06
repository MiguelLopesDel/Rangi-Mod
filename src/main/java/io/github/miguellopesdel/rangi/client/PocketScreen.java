package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.network.PocketActionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.pocket.Pocket;
import io.github.miguellopesdel.rangi.pocket.PocketMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Looking into the pocket. The grid shows the pocket (any number of pages, searched here in
 * your own language); below it is your inventory. Left click takes a stack (half with right
 * click, straight to the inventory with shift); with something on the cursor, a click puts it
 * in (one with right click). Shift-click in the inventory puts a stack in.
 */
public final class PocketScreen extends AbstractContainerScreen<PocketMenu> {
    private static final int COLS = 9, ROWS = 6, GRID_X = 8, GRID_Y = 36;
    private static final int PER_PAGE = COLS * ROWS;
    private EditBox search;
    private int page;

    public PocketScreen(PocketMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = PocketMenu.INVENTORY_Y + 82;
        inventoryLabelY = PocketMenu.INVENTORY_Y - 11;
    }

    @Override
    protected void init() {
        super.init();
        search = new EditBox(font, leftPos + 8, topPos + 19, 112, 12, Component.translatable("rangi.pocket.search"));
        search.setMaxLength(64);
        search.setBordered(true);
        search.setHint(Component.translatable("rangi.pocket.search").withStyle(ChatFormatting.DARK_GRAY));
        search.setResponder(text -> {
            ClientPocket.search(text);
            page = 0;
        });
        addRenderableWidget(search);
        addRenderableWidget(Button.builder(Component.translatable("rangi.pocket.store_all"), b ->
                        RangiNetwork.CHANNEL.sendToServer(new PocketActionPacket(Pocket.Action.PUT_INVENTORY, 0, false, false)))
                .bounds(leftPos + 123, topPos + 18, 46, 14).build());
        addRenderableWidget(Button.builder(Component.literal("<"), b -> turn(-1)).bounds(leftPos + 8, topPos + 146, 14, 12).build());
        addRenderableWidget(Button.builder(Component.literal(">"), b -> turn(1)).bounds(leftPos + 154, topPos + 146, 14, 12).build());
    }

    private int pages() {
        return Math.max(1, Mth.positiveCeilDiv(ClientPocket.view().size(), PER_PAGE));
    }

    private void turn(int delta) {
        page = Mth.clamp(page + delta, 0, pages() - 1);
    }

    /** The grid cell under the mouse (0..53), or -1. */
    private int cell(double mx, double my) {
        int x = (int) Math.floor((mx - leftPos - GRID_X) / 18.0), y = (int) Math.floor((my - topPos - GRID_Y) / 18.0);
        return x >= 0 && x < COLS && y >= 0 && y < ROWS ? y * COLS + x : -1;
    }

    private ClientPocket.Entry entryAt(int cell) {
        List<ClientPocket.Entry> view = ClientPocket.view();
        int i = page * PER_PAGE + cell;
        return cell >= 0 && i < view.size() ? view.get(i) : null;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        int x = leftPos, y = topPos;
        // a slice of the void: deep violet with a faint glowing frame
        g.fillGradient(x, y, x + imageWidth, y + imageHeight, 0xF0140822, 0xF0070312);
        g.renderOutline(x, y, imageWidth, imageHeight, 0xFF7B3CFF);
        g.renderOutline(x + 1, y + 1, imageWidth - 2, imageHeight - 2, 0x553A1A80);
        // the worn column: armour and off hand, beside the inventory
        int wx = x + PocketMenu.WORN_X - 5, wy = y + PocketMenu.WORN_Y - 5;
        g.fillGradient(wx, wy, x, y + PocketMenu.INVENTORY_Y + 79, 0xF0140822, 0xF0070312);
        g.renderOutline(wx, wy, x - wx + 1, y + PocketMenu.INVENTORY_Y + 79 - wy, 0xFF7B3CFF);
        for (int i = 0; i < PER_PAGE; i++) {
            int cx = x + GRID_X + (i % COLS) * 18, cy = y + GRID_Y + (i / COLS) * 18;
            g.fill(cx, cy, cx + 16, cy + 16, 0xFF0B0516);
            g.renderOutline(cx - 1, cy - 1, 18, 18, 0x40A070FF);
        }
        for (var slot : menu.slots) {
            g.fill(x + slot.x, y + slot.y, x + slot.x + 16, y + slot.y + 16, 0xFF0B0516);
            g.renderOutline(x + slot.x - 1, y + slot.y - 1, 18, 18, 0x40A070FF);
        }
        page = Mth.clamp(page, 0, pages() - 1);
        for (int i = 0; i < PER_PAGE; i++) {
            ClientPocket.Entry e = entryAt(i);
            if (e == null) {
                continue;
            }
            int cx = x + GRID_X + (i % COLS) * 18, cy = y + GRID_Y + (i / COLS) * 18;
            g.renderItem(e.proto, cx, cy);
            g.renderItemDecorations(font, e.proto, cx, cy, ""); // durability bar, no vanilla count
            String count = ClientPocket.compact(e.count);
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            float s = count.length() > 3 ? 0.6F : 1.0F;
            g.pose().scale(s, s, 1);
            g.drawString(font, count, (int) ((cx + 17) / s) - font.width(count), (int) ((cy + 17) / s) - 8, 0xFFFFFF, true);
            g.pose().popPose();
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font, title, 8, 7, 0xD9B8FF, false);
        String info = ClientPocket.kinds() + " · " + ClientPocket.compact(ClientPocket.total());
        g.drawString(font, info, imageWidth - 8 - font.width(info), 7, 0x9F8FC8, false);
        String pageText = (page + 1) + " / " + pages();
        g.drawString(font, pageText, (imageWidth - font.width(pageText)) / 2, 148, 0xB8A8E0, false);
        g.drawString(font, playerInventoryTitle, 8, inventoryLabelY, 0x9F8FC8, false);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        renderBackground(g);
        super.render(g, mx, my, partial);
        ClientPocket.Entry hovered = entryAt(cell(mx, my));
        if (hovered != null && menu.getCarried().isEmpty()) {
            List<Component> lines = new ArrayList<>(getTooltipFromContainerItem(hovered.proto));
            lines.add(Component.translatable("rangi.pocket.amount", String.format(Locale.ROOT, "%,d", hovered.count))
                    .withStyle(ChatFormatting.LIGHT_PURPLE));
            List<FormattedCharSequence> seq = new ArrayList<>();
            for (Component c : lines) {
                seq.add(c.getVisualOrderText());
            }
            g.renderTooltip(font, seq, mx, my);
        } else {
            renderTooltip(g, mx, my);
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int cell = cell(mx, my);
        if (cell >= 0 && (button == 0 || button == 1)) {
            if (!menu.getCarried().isEmpty()) {
                RangiNetwork.CHANNEL.sendToServer(new PocketActionPacket(Pocket.Action.PUT_CARRIED, 0, button == 1, false));
            } else {
                ClientPocket.Entry e = entryAt(cell);
                if (e != null) {
                    RangiNetwork.CHANNEL.sendToServer(new PocketActionPacket(Pocket.Action.TAKE, e.id, button == 1, hasShiftDown()));
                }
            }
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    /** The worn column lies outside the panel: a click there is not a click outside the window. */
    @Override
    protected boolean hasClickedOutside(double mx, double my, int left, int top, int button) {
        boolean worn = mx >= left + PocketMenu.WORN_X - 5 && mx < left && my >= top + PocketMenu.WORN_Y - 5
                && my < top + PocketMenu.INVENTORY_Y + 79;
        return !worn && super.hasClickedOutside(mx, my, left, top, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        turn(delta > 0 ? -1 : 1);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            return super.keyPressed(key, scan, modifiers);
        }
        // While typing a search, letters (the inventory key included) belong to the box.
        if (search.isFocused()) {
            return search.keyPressed(key, scan, modifiers) || true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_DOWN) {
            turn(1);
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_UP) {
            turn(-1);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }
}
