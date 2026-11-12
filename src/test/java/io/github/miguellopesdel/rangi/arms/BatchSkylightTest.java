package io.github.miguellopesdel.rangi.arms;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BatchSkylightTest {
    @Test void removingAndPlacingARoofRefreshesTheSkyEntryColumn() {
        io.github.miguellopesdel.rangi.limbo.VanillaTestBootstrap.initialize();
        class World implements BlockGetter {
            boolean roof=true;
            public BlockState getBlockState(BlockPos p){return p.getY()==0||roof&&p.equals(new BlockPos(3,64,4))?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState();}
            public BlockEntity getBlockEntity(BlockPos p){return null;}
            public FluidState getFluidState(BlockPos p){return getBlockState(p).getFluidState();}
            public int getHeight(){return 384;}public int getMinBuildHeight(){return -64;}
        }
        World world=new World();
        var sky=new ChunkSkyLightSources(LevelHeightAccessor.create(-64,384));
        sky.update(world,3,0,4);sky.update(world,3,64,4);
        assertEquals(65,sky.getLowestSourceY(3,4));
        world.roof=false;
        assertEquals(65,sky.getLowestSourceY(3,4),"a section write alone leaves the stale roof shadow");
        sky.update(world,3,64,4);
        assertEquals(1,sky.getLowestSourceY(3,4),"the exposed column must reach the ground");
        world.roof=true;sky.update(world,3,64,4);
        assertEquals(65,sky.getLowestSourceY(3,4));
    }
}
