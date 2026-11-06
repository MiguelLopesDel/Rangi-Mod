package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.*;
import java.util.*;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class AncestralRegrowthGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    @GameTest(template="limbo_test_empty",batch="ancestral_regrowth")
    public static void brokenBodyRegrowsFromSavedWoundsAndRespectsPlayerBuilds(GameTestHelper h){
        var t=new ColossalTrees.Tree(UUID.randomUUID(),h.absolutePos(new BlockPos(5,80,5)),200,40);
        t.evolving=true;t.growthPaused=true;t.terrainEnabled=false;t.creaturesEnabled=false;t.seed=t.base.below(12);t.seedGoal=t.seed;
        ColossalTrees.get(h.getLevel()).trees.add(t);AncestralEcology.put(h.getLevel(),t.seed,ModFlora.ANCESTRAL_HEART.get().defaultBlockState());
        var holes=new ArrayList<BlockPos>();
        for(int x=20;x<24;x++)for(int y=7;y<11;y++){BlockPos p=t.base.offset(x,y,0);holes.add(p);AncestralEcology.put(h.getLevel(),p,ModFlora.ANCESTRAL_WOOD.get().defaultBlockState());}
        BlockPos leaf=null;
        for(int y=120;y<195&&leaf==null;y++)for(int x=55;x<t.reach();x++)if(ColossalTrees.shape(t,x,y,0)==ColossalTrees.LEAVES){leaf=t.origin().offset(x,y,0);break;}
        check(leaf!=null,"Fixture has no outlying crown");h.getLevel().getChunkAt(leaf);AncestralEcology.put(h.getLevel(),leaf,ModFlora.ANCESTRAL_LEAVES.get().defaultBlockState());holes.add(leaf);
        try{
            for(BlockPos p:holes)h.getLevel().destroyBlock(p,false);
            check(!t.wounds.isEmpty(),"Body damage was not remembered");
            var data=new ColossalTrees();data.trees.add(t);var copy=ColossalTrees.load(data.save(new CompoundTag())).trees.get(0);
            ColossalTrees.get(h.getLevel()).trees.remove(t);ColossalTrees.get(h.getLevel()).trees.add(copy);t=copy;
            check(!t.wounds.isEmpty(),"Reload forgot damaged sections");
            BlockPos build=holes.get(0),protectedHole=holes.get(1);h.getLevel().setBlock(build,Blocks.BRICKS.defaultBlockState(),2);
            AncestralLandData.get(h.getLevel()).record(protectedHole,UUID.randomUUID());t.nextBodyRepair=0;
            AncestralRegrowth.tick(h.getLevel(),t,null);check(h.getLevel().getBlockState(holes.get(2)).isAir(),"Regrowth consumed no resources");
            // the fixture's tree was never built: regrowth rebuilds whole wounded sections of it, so it needs fuel and ticks to spare
            // (which section comes last depends on where the test stands in the world)
            t.fuel=10_000_000;for(int i=0;i<1000&&!t.wounds.isEmpty();i++)AncestralRegrowth.tick(h.getLevel(),t,null);
            for(int i=2;i<holes.size()-1;i++)check(h.getLevel().getBlockState(holes.get(i)).is(ModFlora.ANCESTRAL_WOOD.get()),"Missing trunk did not regrow");
            check(h.getLevel().getBlockState(leaf).is(ModFlora.ANCESTRAL_LEAVES.get()),"Missing canopy did not regrow at "+leaf+" (found "+h.getLevel().getBlockState(leaf)+", wounds left "+t.wounds.size()+", fuel "+t.fuel+", loaded "+h.getLevel().isLoaded(leaf)+")");
            check(h.getLevel().getBlockState(build).is(Blocks.BRICKS)&&h.getLevel().getBlockState(protectedHole).isAir(),"Regrowth reclaimed player edits");
            check(t.fuel<10_000_000,"Regrowth did not consume fuel");
        }finally{ColossalTrees.get(h.getLevel()).trees.remove(t);h.getLevel().setBlock(t.seed,Blocks.AIR.defaultBlockState(),2);for(BlockPos p:holes)h.getLevel().setBlock(p,Blocks.AIR.defaultBlockState(),2);}
        h.succeed();
    }
}
