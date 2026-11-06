package io.github.miguellopesdel.rangi.limbo;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.item.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LimboResourcesTest {
    @BeforeAll static void bootstrap(){VanillaTestBootstrap.initialize();}
    @Test void multiItemBlocksMustPayForEveryRecoverableItem() {
        assertEquals(2,LimboBlueprints.materialUnits(Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE,SlabType.DOUBLE)));
        assertEquals(1,LimboBlueprints.materialUnits(Blocks.STONE_SLAB.defaultBlockState()));
        assertEquals(4,LimboBlueprints.materialUnits(Blocks.CANDLE.defaultBlockState().setValue(CandleBlock.CANDLES,4)));
        assertEquals(8,LimboBlueprints.materialUnits(Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS,8)));
        assertEquals(4,LimboBlueprints.materialUnits(Blocks.SEA_PICKLE.defaultBlockState().setValue(SeaPickleBlock.PICKLES,4)));
        assertEquals(4,LimboBlueprints.materialUnits(Blocks.TURTLE_EGG.defaultBlockState().setValue(TurtleEggBlock.EGGS,4)));
        assertEquals(4,LimboBlueprints.materialUnits(Blocks.PINK_PETALS.defaultBlockState().setValue(PinkPetalsBlock.AMOUNT,4)));
    }
    @Test void consumableBlockStateCannotBeReplayedFromAnOldSnapshot() {
        assertEquals(0,LimboBlueprints.canonical(Blocks.RESPAWN_ANCHOR.defaultBlockState().setValue(RespawnAnchorBlock.CHARGE,4)).getValue(RespawnAnchorBlock.CHARGE));
        assertEquals(0,LimboBlueprints.canonical(Blocks.BEEHIVE.defaultBlockState().setValue(BeehiveBlock.HONEY_LEVEL,5)).getValue(BeehiveBlock.HONEY_LEVEL));
        assertEquals(0,LimboBlueprints.canonical(Blocks.COMPOSTER.defaultBlockState().setValue(ComposterBlock.LEVEL,8)).getValue(ComposterBlock.LEVEL));
        assertTrue(LimboBlueprints.canonical(Blocks.LAVA_CAULDRON.defaultBlockState()).is(Blocks.CAULDRON));
        assertTrue(LimboBlueprints.canonical(Blocks.WATER_CAULDRON.defaultBlockState()).is(Blocks.CAULDRON));
        assertEquals(0,LimboBlueprints.canonical(Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE,7)).getValue(CropBlock.AGE));
        assertFalse(LimboBlueprints.canonical(Blocks.CAVE_VINES.defaultBlockState().setValue(CaveVines.BERRIES,true)).getValue(CaveVines.BERRIES));
    }
    @Test void materialPaymentNeverConsumesAnItemContainingAnotherInventory() {
        ItemStack empty=new ItemStack(Items.SHULKER_BOX);assertTrue(LimboBlueprints.usable(empty,Items.SHULKER_BOX));
        ItemStack full=empty.copy();CompoundTag inventory=new CompoundTag();inventory.put("Items",new ListTag());full.getOrCreateTag().put("BlockEntityTag",inventory);
        assertFalse(LimboBlueprints.usable(full,Items.SHULKER_BOX));
        ItemStack entity=new ItemStack(Items.STONE);entity.getOrCreateTag().put("EntityTag",new CompoundTag());assertFalse(LimboBlueprints.usable(entity,Items.STONE));
    }
    @Test void ordinaryArchitectureKeepsItsOrientation() {
        var state=Blocks.OAK_STAIRS.defaultBlockState();assertSame(state,LimboBlueprints.canonical(state));
    }
}
