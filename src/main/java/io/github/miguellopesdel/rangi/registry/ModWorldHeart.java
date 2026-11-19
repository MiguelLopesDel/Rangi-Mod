package io.github.miguellopesdel.rangi.registry;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModWorldHeart {
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, Rangi.MOD_ID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Rangi.MOD_ID);

    // Keep the existing registry ID so saved corridors retain their blocks.
    private static final String SOLID_LIGHT_ID = "heart_glass";
    public static final RegistryObject<Block> SOLID_LIGHT = BLOCKS.register(SOLID_LIGHT_ID,
            SolidLightBlock::new);
    public static final RegistryObject<Item> SOLID_LIGHT_ITEM = ITEMS.register(SOLID_LIGHT_ID,
            () -> new BlockItem(SOLID_LIGHT.get(), new Item.Properties()));

    private static final class SolidLightBlock extends HalfTransparentBlock {
        private SolidLightBlock() {
            super(BlockBehaviour.Properties.of().strength(0.8F).sound(SoundType.SCULK)
                    .noOcclusion().lightLevel(state -> 10));
        }
    }

    private ModWorldHeart() {
    }
}
