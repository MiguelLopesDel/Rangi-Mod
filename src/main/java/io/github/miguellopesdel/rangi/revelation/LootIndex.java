package io.github.miguellopesdel.rangi.revelation;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.storage.loot.LootDataManager;
import net.minecraft.world.level.storage.loot.LootDataType;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Which loot tables can give which items, read from every loaded table (other mods' included).
 * Tables are walked through their own JSON form, so entries of any kind that name an item, a
 * tag or another table are understood without reaching into private fields. Drops added by
 * code outside the tables cannot be seen.
 */
public final class LootIndex {
    /** item -> tables that can give it; table -> items it can give (references resolved). */
    public record Index(Map<Item, Set<ResourceLocation>> byItem, Map<ResourceLocation, Set<Item>> byTable) {
        public Set<ResourceLocation> tablesFor(Item item) {
            return byItem.getOrDefault(item, Collections.emptySet());
        }

        public Set<Item> itemsOf(ResourceLocation table) {
            return byTable.getOrDefault(table, Collections.emptySet());
        }
    }

    private static LootDataManager builtFor;
    private static Index cached;

    private LootIndex() {
    }

    /** The index for the server's current data (rebuilt after a reload). */
    public static synchronized Index get(MinecraftServer server) {
        LootDataManager data = server.getLootData();
        if (data != builtFor || cached == null) {
            cached = build(data);
            builtFor = data;
        }
        return cached;
    }

    private static Index build(LootDataManager data) {
        Gson gson = LootDataType.TABLE.parser();
        Map<ResourceLocation, Set<Item>> own = new HashMap<>();
        Map<ResourceLocation, Set<ResourceLocation>> refs = new HashMap<>();
        for (ResourceLocation id : data.getKeys(LootDataType.TABLE)) {
            Set<Item> items = new LinkedHashSet<>();
            Set<ResourceLocation> nested = new HashSet<>();
            try {
                LootTable table = data.getLootTable(id);
                collect(gson.toJsonTree(table), items, nested);
            } catch (RuntimeException e) {
                Rangi.LOGGER.debug("Could not read loot table {}: {}", id, e.toString());
            }
            own.put(id, items);
            refs.put(id, nested);
        }
        Map<ResourceLocation, Set<Item>> byTable = new HashMap<>();
        for (ResourceLocation id : own.keySet()) resolve(id, own, refs, byTable, new HashSet<>());
        Map<Item, Set<ResourceLocation>> byItem = new HashMap<>();
        byTable.forEach((table, items) -> {
            for (Item item : items) byItem.computeIfAbsent(item, k -> new LinkedHashSet<>()).add(table);
        });
        return new Index(byItem, byTable);
    }

    private static Set<Item> resolve(ResourceLocation id, Map<ResourceLocation, Set<Item>> own, Map<ResourceLocation, Set<ResourceLocation>> refs,
                                     Map<ResourceLocation, Set<Item>> done, Set<ResourceLocation> visiting) {
        Set<Item> known = done.get(id);
        if (known != null) return known;
        if (!visiting.add(id)) return Collections.emptySet(); // a cycle: what is above it collects the rest
        Set<Item> all = new LinkedHashSet<>(own.getOrDefault(id, Collections.emptySet()));
        for (ResourceLocation ref : refs.getOrDefault(id, Collections.emptySet())) all.addAll(resolve(ref, own, refs, done, visiting));
        visiting.remove(id);
        done.put(id, all);
        return all;
    }

    /** Walks a table's JSON, gathering the items its entries name and the tables they point to. */
    static void collect(JsonElement json, Set<Item> items, Set<ResourceLocation> nested) {
        if (json == null || json.isJsonNull() || json.isJsonPrimitive()) return;
        if (json.isJsonArray()) {
            for (JsonElement e : json.getAsJsonArray()) collect(e, items, nested);
            return;
        }
        JsonObject obj = json.getAsJsonObject();
        String type = string(obj, "type");
        String name = string(obj, "name");
        if (type != null && name != null) {
            String kind = type.contains(":") ? type.substring(type.indexOf(':') + 1) : type;
            ResourceLocation rl = ResourceLocation.tryParse(name);
            if (rl != null) {
                switch (kind) {
                    case "item" -> BuiltInRegistries.ITEM.getOptional(rl).ifPresent(items::add);
                    case "tag" -> {
                        for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, rl))) items.add(h.value());
                    }
                    case "loot_table" -> nested.add(rl);
                    default -> { }
                }
            }
        }
        for (Map.Entry<String, JsonElement> e : obj.entrySet()) collect(e.getValue(), items, nested);
    }

    private static String string(JsonObject obj, String key) {
        JsonElement e = obj.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }
}
