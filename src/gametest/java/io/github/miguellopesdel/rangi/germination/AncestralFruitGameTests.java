package io.github.miguellopesdel.rangi.germination;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.util.*;
import net.minecraftforge.gametest.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class AncestralFruitGameTests {
    private static int fixtureIndex;
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static FakePlayer owner(GameTestHelper h,String name){
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)),name));p.getInventory().clearContent();return p;
    }
    private static ColossalTrees.Tree tree(GameTestHelper h,FakePlayer p){
        var t=new ColossalTrees.Tree(p.getUUID(),new BlockPos(2000+(fixtureIndex++)*512,100,2000),200,40);t.evolving=true;t.phase=1;t.seed=t.base.below(12);t.seedGoal=t.seed;
        t.growthPaused=true;t.terrainEnabled=false;t.creaturesEnabled=false;t.regeneration=false;t.nextFruit=Long.MAX_VALUE;
        h.getLevel().getChunkAt(t.seed);
        for(var anchor:AncestralTreeForm.of(t).anchors){var pos=t.origin().offset(anchor.support());h.getLevel().getChunkAt(pos);h.getLevel().setBlock(pos,Blocks.AIR.defaultBlockState(),2);}
        h.getLevel().setBlock(t.seed,ModFlora.ANCESTRAL_HEART.get().defaultBlockState(),2);ColossalTrees.get(h.getLevel()).trees.add(t);return t;
    }
    private static void support(GameTestHelper h,ColossalTrees.Tree t){
        for(var a:AncestralTreeForm.of(t).anchors){
            BlockPos p=t.origin().offset(a.support());h.getLevel().getChunkAt(p);h.getLevel().setBlock(p,ModFlora.ANCESTRAL_WOOD.get().defaultBlockState(),2);
            BlockPos c=t.origin().offset(a.center());for(int x:new int[]{-6,6})for(int z:new int[]{-6,6})h.getLevel().getChunkAt(c.offset(x,0,z));
        }
    }
    private static void drain(GameTestHelper h,ColossalTrees.Tree t){for(int i=0;i<320;i++)AncestralFruitClusters.tick(h.getLevel(),t);}
    private static int count(GameTestHelper h,List<Long> centres){int count=0;for(long packed:centres){BlockPos c=BlockPos.of(packed);for(BlockPos p:BlockPos.betweenClosed(c.offset(-5,-8,-5),c.offset(5,3,5)))if(h.getLevel().getBlockState(p).is(ModFlora.ANCESTRAL_FRUIT.get()))count++;}return count;}
    private static void clear(GameTestHelper h,ColossalTrees.Tree t){for(int i=0;i<320;i++)if(!AncestralFruitClusters.clear(h.getLevel(),t))break;ColossalTrees.get(h.getLevel()).trees.remove(t);h.getLevel().setBlock(t.seed,Blocks.AIR.defaultBlockState(),2);}
    @GameTest(template="limbo_test_empty",batch="ancestral_fruit",timeoutTicks=100)
    public static void fruitAppearsOnGrownBoughsBeforeTheEntireTreeIsFinished(GameTestHelper h){
        var p=owner(h,"fruit-growing-boughs");var t=tree(h,p);t.apples=12;
        try{support(h,t);check(!t.mature(),"Fixture unexpectedly starts mature");check(AncestralFruitClusters.bearing(h.getLevel(),t),"Existing boughs were ignored");AncestralEcology.fruits(h.getLevel(),t);drain(h,t);
            check(t.fruitClusters.size()==3,"Wrong number of fruit bunches");check(count(h,t.fruitClusters)>150,"Bunches are absent or too small to see");
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_fruit",timeoutTicks=100)
    public static void unavailableSupportsDoNotPermanentlyHideFruit(GameTestHelper h){
        var p=owner(h,"fruit-delayed-support");var t=tree(h,p);t.apples=4;
        try{AncestralEcology.fruits(h.getLevel(),t);check(t.fruitClusters.isEmpty(),"An absent bough was marked complete");
            support(h,t);AncestralEcology.fruits(h.getLevel(),t);drain(h,t);check(count(h,t.fruitClusters)>30,"Fruit never recovered after its support grew");
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_fruit",timeoutTicks=100)
    public static void aSavedButMissingFruitVoxelIsRepairedAfterReload(GameTestHelper h){
        var p=owner(h,"fruit-repair");var t=tree(h,p);t.apples=4;
        try{support(h,t);AncestralEcology.fruits(h.getLevel(),t);drain(h,t);BlockPos c=BlockPos.of(t.fruitClusters.get(0));h.getLevel().setBlock(c,Blocks.AIR.defaultBlockState(),2);
            CompoundTag tag=new CompoundTag();var temp=new ColossalTrees();temp.trees.add(t);temp.save(tag);var copy=ColossalTrees.load(tag).trees.get(0);
            ColossalTrees.get(h.getLevel()).trees.remove(t);ColossalTrees.get(h.getLevel()).trees.add(copy);t=copy;
            AncestralEcology.fruits(h.getLevel(),t);drain(h,t);check(h.getLevel().getBlockState(c).is(ModFlora.ANCESTRAL_FRUIT.get()),"Saved centre hid a missing physical fruit");
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_fruit",timeoutTicks=220)
    public static void missingFruitRepairsWithoutAnyInventoryOrGeometryChange(GameTestHelper h){
        var p=owner(h,"fruit-live-repair");var t=tree(h,p);t.apples=4;support(h,t);AncestralEcology.fruits(h.getLevel(),t);drain(h,t);
        BlockPos center=BlockPos.of(t.fruitClusters.get(0));h.getLevel().setBlock(center,Blocks.AIR.defaultBlockState(),2);
        h.onEachTick(()->{
            for(var anchor:AncestralTreeForm.of(t).anchors){h.getLevel().getChunkAt(t.origin().offset(anchor.support()));var c=t.origin().offset(anchor.center());for(int x:new int[]{-6,6})for(int z:new int[]{-6,6})h.getLevel().getChunkAt(c.offset(x,0,z));}
            AncestralFruitClusters.tick(h.getLevel(),t);
        });
        h.runAfterDelay(150,()->{boolean repaired=h.getLevel().getBlockState(center).is(ModFlora.ANCESTRAL_FRUIT.get());clear(h,t);check(repaired,"Idle repair timer postponed itself forever");h.succeed();});
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_fruit",timeoutTicks=100)
    public static void harvestingClearsBunchesWithoutMultiplyingInventory(GameTestHelper h){
        var p=owner(h,"fruit-harvest-visuals");var t=tree(h,p);t.apples=8;
        try{support(h,t);AncestralEcology.fruits(h.getLevel(),t);drain(h,t);var centres=List.copyOf(t.fruitClusters);AncestralManagement.harvest(p,t);AncestralManagement.harvest(p,t);drain(h,t);
            check(p.getInventory().countItem(Items.ENCHANTED_GOLDEN_APPLE)==8,"Visual fruit multiplied harvestable items");check(count(h,centres)==0,"Fruit decoration survived harvesting");
        }finally{clear(h,t);}h.succeed();
    }
}
