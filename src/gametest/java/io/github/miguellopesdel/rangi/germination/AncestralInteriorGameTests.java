package io.github.miguellopesdel.rangi.germination;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraftforge.common.util.*;
import net.minecraftforge.gametest.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class AncestralInteriorGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static FakePlayer player(GameTestHelper h,String name){return FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)),name));}
    @GameTest(template="limbo_test_empty",batch="ancestral_interior")
    public static void naturalHillGetsAConnectedPrivateAccessAndPlayerEditsSurvive(GameTestHelper h){
        var p=player(h,"interior-owner");var visitor=player(h,"interior-visitor");
        var base=new BlockPos(30000,80,30000);var t=new ColossalTrees.Tree(p.getUUID(),base,280,40);t.evolving=true;t.phase=1;t.floor=40;t.seed=base.below(38);t.seedGoal=t.seed;
        t.growthPaused=true;t.terrainEnabled=false;t.creaturesEnabled=false;t.fuel=100000;
        for(int z=0;z<=AncestralInterior.end(t.radius)+3;z++)for(int x:new int[]{-3,3})h.getLevel().getChunkAt(base.offset(x,0,z));
        var data=ColossalTrees.get(h.getLevel());data.trees.add(t);AncestralEcology.put(h.getLevel(),t.seed,ModFlora.ANCESTRAL_HEART.get().defaultBlockState());
        BlockPos shaft=base.offset(0,0,AncestralInterior.end(t.radius));
        for(BlockPos pos:BlockPos.betweenClosed(shaft.offset(-6,0,-6),shaft.offset(6,14,6)))h.getLevel().setBlock(pos,Blocks.STONE.defaultBlockState(),2);
        BlockPos obstruction=base.offset(0,2,AncestralInterior.gate(t.radius)+2),build=base.offset(1,2,10);
        h.getLevel().setBlock(obstruction,Blocks.STONE.defaultBlockState(),2);h.getLevel().setBlock(build,Blocks.BRICKS.defaultBlockState(),2);AncestralLandData.get(h.getLevel()).record(build,p.getUUID());
        try{
            for(int i=0;i<500;i++)AncestralInterior.tick(h.getLevel(),t,null);
            check(t.entryRise>=15,"Entrance stayed buried inside the hill");
            int surface=t.entryRise;t.entryRise=-1;AncestralInterior.initialize(h.getLevel(),t);
            check(t.entryRise==surface,"Rebuilding mistook the excavated shaft for the terrain surface");check(h.getLevel().getBlockState(obstruction).isAir(),"Natural blocks still bar the corridor");
            check(h.getLevel().getBlockState(build).is(Blocks.BRICKS),"Access excavation consumed a player build");
            BlockPos gate=base.offset(0,2,AncestralInterior.gate(t.radius));var state=h.getLevel().getBlockState(gate);
            check(state.is(ModFlora.ANCESTRAL_WOOD.get())&&state.getValue(AncestralBlocks.PASSAGE),"Bark gate is missing");
            check(state.getCollisionShape(h.getLevel(),gate,CollisionContext.of(p)).isEmpty(),"Owner cannot enter");
            check(!state.getCollisionShape(h.getLevel(),gate,CollisionContext.of(visitor)).isEmpty(),"Visitors can pass the private gate");
            BlockPos entry=AncestralInterior.entry(t);check(h.getLevel().getBlockState(entry).isAir()&&h.getLevel().getBlockState(entry.above()).isAir(),"Surface entrance has no headroom");
            check(h.getLevel().getBlockState(entry.below()).is(ModFlora.ANCESTRAL_WOOD.get()),"Entrance has no landing");
            p.moveTo(base.getX()+8,base.getY()+2,base.getZ());visitor.moveTo(p.position());
            check(!AncestralManagement.action(visitor,t.id,10,0),"Visitor used the owner's entrance locator");
            check(AncestralManagement.action(p,t.id,10,0)&&t.entryMarkerUntil>h.getLevel().getGameTime(),"Owner cannot locate the entrance");
            var saved=new ColossalTrees();saved.trees.add(t);var copy=ColossalTrees.load(saved.save(new CompoundTag())).trees.get(0);
            check(copy.entryRise==t.entryRise&&copy.accessCursor==t.accessCursor,"Reload forgot the access shape");
        }finally{data.trees.remove(t);h.getLevel().setBlock(t.seed,Blocks.AIR.defaultBlockState(),2);}
        h.succeed();
    }
}
