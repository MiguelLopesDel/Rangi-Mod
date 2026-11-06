package io.github.miguellopesdel.rangi.pocket;

import io.github.miguellopesdel.rangi.registry.ModMenus;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * The pocket's menu holds only the player's own inventory (worn things included) as real slots, so the cursor and
 * shift-clicks go through vanilla's server-authoritative sync. The pocket itself is not a
 * container (vanilla cannot carry its amounts): its grid is drawn from {@link PocketEntriesPacket}
 * data and every action on it is a request the server checks, see {@link Pocket}.
 */
public final class PocketMenu extends AbstractContainerMenu {
    /** Where the inventory starts in the screen (the grid of the pocket is above it). */
    public static final int INVENTORY_Y = 162;
    /** The worn column (armour, then the off hand) sits just left of the panel. */
    public static final int WORN_X = -21, WORN_Y = INVENTORY_Y - 18;
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final ResourceLocation[] EMPTY_ICONS = {InventoryMenu.EMPTY_ARMOR_SLOT_HELMET, InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE,
            InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS, InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS};

    public PocketMenu(int id, Inventory inventory) {
        super(ModMenus.POCKET.get(), id);
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, INVENTORY_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, 8 + col * 18, INVENTORY_Y + 58));
        }
        for (int i = 0; i < ARMOR.length; i++) {
            addSlot(new WornSlot(inventory, 39 - i, WORN_X, WORN_Y + i * 18, ARMOR[i])
                    .setBackground(InventoryMenu.BLOCK_ATLAS, EMPTY_ICONS[i]));
        }
        addSlot(new WornSlot(inventory, Inventory.SLOT_OFFHAND, WORN_X, INVENTORY_Y + 58, EquipmentSlot.OFFHAND)
                .setBackground(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD));
    }

    /**
     * What the player wears, opened fully: anything comes off, even what binds itself to its
     * wearer. Only what fits the slot goes back on, as with the ordinary inventory.
     */
    public static final class WornSlot extends Slot {
        private final EquipmentSlot equipment;
        private final Player owner;

        WornSlot(Inventory inventory, int index, int x, int y, EquipmentSlot equipment) {
            super(inventory, index, x, y);
            this.equipment = equipment;
            this.owner = inventory.player;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return equipment == EquipmentSlot.OFFHAND || stack.canEquip(equipment, owner);
        }

        @Override
        public int getMaxStackSize() {
            return equipment == EquipmentSlot.OFFHAND ? super.getMaxStackSize() : 1;
        }

        @Override
        public boolean mayPickup(Player player) {
            return true; // no binding holds against the pocket
        }
    }

    /** Shift-click on an inventory slot: the whole stack goes into the pocket. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (!(player instanceof ServerPlayer server) || index < 0 || index >= slots.size()) {
            return ItemStack.EMPTY;
        }
        Slot slot = slots.get(index);
        ItemStack stack = slot.getItem();
        if (stack.isEmpty() || !slot.mayPickup(player)) {
            return ItemStack.EMPTY;
        }
        long taken = PocketData.of(server.server, server.getUUID()).insert(stack, stack.getCount());
        stack.shrink((int) taken);
        slot.setChanged();
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.isAlive();
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (player instanceof ServerPlayer server) {
            Pocket.closed(server);
        }
    }
}
