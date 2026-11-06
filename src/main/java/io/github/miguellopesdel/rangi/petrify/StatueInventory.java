package io.github.miguellopesdel.rangi.petrify;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * A petrified player's inventory, opened by someone else as a 5-row chest: rows 1-4 are the
 * 36 inventory slots, the last row is armour (4) and off-hand (1). The 4 slots past those
 * are a scratch area whose contents go back to the thief when the screen closes, so nothing
 * put there is ever lost. Only valid while the victim is still stone and within reach.
 */
public final class StatueInventory implements Container {
    private static final int SIZE = 45;
    private static final int REAL = 41;
    private final ServerPlayer victim;
    private final ServerPlayer thief;
    private final ItemStack[] scratch = {ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY};

    public StatueInventory(ServerPlayer victim, ServerPlayer thief) {
        this.victim = victim;
        this.thief = thief;
    }

    private Inventory inv() {
        return victim.getInventory();
    }

    /** Container slot -> victim inventory index (36 main, then armour 36..39, off-hand 40). */
    private static int map(int slot) {
        return slot;
    }

    @Override
    public int getContainerSize() {
        return SIZE;
    }

    @Override
    public boolean isEmpty() {
        return inv().isEmpty();
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot < REAL ? inv().getItem(map(slot)) : scratch[slot - REAL];
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (slot >= REAL) {
            ItemStack s = scratch[slot - REAL];
            ItemStack out = s.split(amount);
            return out;
        }
        return inv().removeItem(map(slot), amount);
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (slot >= REAL) {
            ItemStack s = scratch[slot - REAL];
            scratch[slot - REAL] = ItemStack.EMPTY;
            return s;
        }
        return inv().removeItemNoUpdate(map(slot));
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot >= REAL) {
            scratch[slot - REAL] = stack;
        } else {
            inv().setItem(map(slot), stack);
        }
    }

    @Override
    public void setChanged() {
        inv().setChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        return victim.isAlive() && !victim.hasDisconnected() && victim.level() == player.level()
                && Petrify.isFull(victim) && player.distanceToSqr(victim) < 64.0;
    }

    @Override
    public void stopOpen(Player player) {
        for (int i = 0; i < scratch.length; i++) {
            if (!scratch[i].isEmpty()) {
                thief.getInventory().placeItemBackInInventory(scratch[i]);
                scratch[i] = ItemStack.EMPTY;
            }
        }
    }

    @Override
    public void clearContent() {
        // Never wipe a player's inventory from a menu.
    }
}
