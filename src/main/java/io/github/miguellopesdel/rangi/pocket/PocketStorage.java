package io.github.miguellopesdel.rangi.pocket;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The dimensional pocket's contents. Vanilla cannot hold big stacks anywhere (ItemStack.count
 * is an int, but both the save format and the network write it as a single byte), so the
 * pocket keeps one prototype stack of 1 per kind of item and the amount as a long beside it,
 * saturating at 2^63 - 1. Two stacks are the same kind only if everything about them is equal:
 * item, enchantments, durability, name, any mod data (capabilities included).
 */
public final class PocketStorage {
    /** One kind of item and how many of it there are. */
    public static final class Entry {
        public final int id;
        public final ItemStack proto;
        public long count;

        Entry(int id, ItemStack proto, long count) {
            this.id = id;
            this.proto = proto;
            this.count = count;
        }
    }

    private final Map<CompoundTag, Entry> byKey = new HashMap<>();
    private final Map<Integer, Entry> byId = new HashMap<>();
    /** Entries of items whose mod is gone: kept untouched so nothing is ever lost. */
    private final List<CompoundTag> orphans = new ArrayList<>();
    /** Ids whose amount changed since the viewer was last told (removed ones included). */
    private final Set<Integer> changed = new LinkedHashSet<>();
    private int nextId = 1;
    private Runnable dirty = () -> { };

    void onDirty(Runnable dirty) {
        this.dirty = dirty;
    }

    /** Identity of a stack: its full saved form, without the amount. */
    static CompoundTag key(ItemStack stack) {
        CompoundTag tag = stack.copyWithCount(1).save(new CompoundTag());
        tag.remove("Count");
        return tag;
    }

    public Entry get(int id) {
        return byId.get(id);
    }

    public java.util.Collection<Entry> entries() {
        return byId.values();
    }

    public int kinds() {
        return byId.size();
    }

    /** Takes up to amount of this stack's kind in; returns how many it took (only overflow stays out). */
    public long insert(ItemStack stack, long amount) {
        if (stack.isEmpty() || amount <= 0) {
            return 0;
        }
        CompoundTag key = key(stack);
        Entry entry = byKey.get(key);
        if (entry == null) {
            entry = new Entry(nextId++, stack.copyWithCount(1), 0);
            byKey.put(key, entry);
            byId.put(entry.id, entry);
        }
        long room = Long.MAX_VALUE - entry.count;
        long taken = Math.min(room, amount);
        if (taken > 0) {
            entry.count += taken;
            changed.add(entry.id);
            dirty.run();
        }
        return taken;
    }

    /** Takes a real stack out: at most the item's own stack size, never more than there is. */
    public ItemStack extract(int id, int max) {
        Entry entry = byId.get(id);
        if (entry == null || max <= 0) {
            return ItemStack.EMPTY;
        }
        int n = (int) Math.min(entry.count, Math.min(max, entry.proto.getMaxStackSize()));
        if (n <= 0) {
            return ItemStack.EMPTY;
        }
        entry.count -= n;
        if (entry.count <= 0) {
            byId.remove(id);
            byKey.remove(key(entry.proto));
        }
        changed.add(id);
        dirty.run();
        return entry.proto.copyWithCount(n);
    }

    /** Ids changed since the last call (each reported once). */
    public List<Integer> drainChanges() {
        List<Integer> out = new ArrayList<>(changed);
        changed.clear();
        return out;
    }

    public void forgetChanges() {
        changed.clear();
    }

    // ------------------------------------------------------------------ storage

    public CompoundTag save() {
        CompoundTag root = new CompoundTag();
        ListTag list = new ListTag();
        for (Entry e : byId.values()) {
            CompoundTag t = new CompoundTag();
            t.put("item", e.proto.save(new CompoundTag()));
            t.putLong("count", e.count);
            list.add(t);
        }
        list.addAll(orphans);
        root.put("entries", list);
        return root;
    }

    public static PocketStorage load(CompoundTag root) {
        PocketStorage s = new PocketStorage();
        for (Tag v : root.getList("entries", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) v;
            long count = t.getLong("count");
            ItemStack proto = ItemStack.of(t.getCompound("item"));
            if (proto.isEmpty()) {
                if (count > 0) {
                    s.orphans.add(t.copy());
                }
                continue;
            }
            if (count > 0) {
                // Two saved entries that now compare equal merge; their sum saturates like any insert.
                s.insert(proto, count);
            }
        }
        s.forgetChanges();
        return s;
    }
}
