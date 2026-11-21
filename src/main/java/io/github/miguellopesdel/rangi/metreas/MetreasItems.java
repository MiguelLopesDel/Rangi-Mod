package io.github.miguellopesdel.rangi.metreas;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Metreas's sword, Tenente, and the egg that brings her (for trying her out). */
public final class MetreasItems {
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Rangi.MOD_ID);

    /** Tenente's make: past netherite in edge and wear (its own power is still to come). */
    public static final Tier TENENTE_TIER = new Tier() {
        @Override
        public int getUses() {
            return 3000;
        }

        @Override
        public float getSpeed() {
            return 10;
        }

        @Override
        public float getAttackDamageBonus() {
            return 6;
        }

        @Override
        public int getLevel() {
            return 4;
        }

        @Override
        public int getEnchantmentValue() {
            return 15;
        }

        @Override
        public Ingredient getRepairIngredient() {
            return Ingredient.EMPTY;
        }
    };

    public static final RegistryObject<Item> TENENTE = ITEMS.register("tenente",
            () -> new SwordItem(TENENTE_TIER, 3, -2.4F, new Item.Properties().rarity(Rarity.EPIC).fireResistant()));
    public static final RegistryObject<Item> METREAS_SPAWN_EGG = ITEMS.register("metreas_spawn_egg",
            () -> new ForgeSpawnEggItem(ModEntities.METREAS, 0x1E1C24, 0x96E8FF, new Item.Properties()));

    private MetreasItems() {
    }
}
