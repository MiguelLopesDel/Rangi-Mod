package io.github.miguellopesdel.rangi.gift;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** The odd things only the hands' gifts bring. */
public final class ModGifts {
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Rangi.MOD_ID);

    public static final RegistryObject<Item> CLOUD_PIECE = item("cloud_piece", GiftItem.Kind.CLOUD, Rarity.UNCOMMON);
    public static final RegistryObject<Item> STAR_FRAGMENT = item("star_fragment", GiftItem.Kind.STAR, Rarity.RARE);
    public static final RegistryObject<Item> BOTTLED_BREEZE = item("bottled_breeze", GiftItem.Kind.BREEZE, Rarity.UNCOMMON);
    public static final RegistryObject<Item> RAINBOW_SHARD = item("rainbow_shard", GiftItem.Kind.RAINBOW, Rarity.RARE);
    public static final RegistryObject<Item> MOON_DUST = item("moon_dust", GiftItem.Kind.MOON, Rarity.UNCOMMON);

    private static RegistryObject<Item> item(String name, GiftItem.Kind kind, Rarity rarity) {
        return ITEMS.register(name, () -> new GiftItem(kind, new Item.Properties().stacksTo(16).rarity(rarity)));
    }

    private ModGifts() {
    }
}
