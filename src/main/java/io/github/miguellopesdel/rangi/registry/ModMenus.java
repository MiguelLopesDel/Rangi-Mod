package io.github.miguellopesdel.rangi.registry;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.pocket.PocketMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModMenus {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(ForgeRegistries.MENU_TYPES, Rangi.MOD_ID);

    public static final RegistryObject<MenuType<PocketMenu>> POCKET = MENUS.register("pocket",
            () -> IForgeMenuType.create((id, inventory, buf) -> new PocketMenu(id, inventory)));

    private ModMenus() {
    }
}
