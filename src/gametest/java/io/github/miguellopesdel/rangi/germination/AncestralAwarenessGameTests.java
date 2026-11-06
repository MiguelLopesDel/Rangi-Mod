package io.github.miguellopesdel.rangi.germination;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.registry.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.util.*;
import net.minecraftforge.gametest.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class AncestralAwarenessGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static FakePlayer owner(GameTestHelper h,String name){return FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)),name));}
    private static ColossalTrees.Tree tree(GameTestHelper h,FakePlayer p){
        var t=new ColossalTrees.Tree(p.getUUID(),h.absolutePos(new BlockPos(5,80,5)),200,40);t.evolving=true;t.phase=1;t.seed=t.base.below(12);t.seedGoal=t.seed;
        t.growthPaused=true;t.terrainEnabled=false;t.creaturesEnabled=false;t.nextMove=Long.MAX_VALUE;t.fuel=200000;
        t.mind.putBoolean("profileReady",true);t.mind.putBoolean("reservesReady",true);
        ColossalTrees.get(h.getLevel()).trees.add(t);AncestralEcology.put(h.getLevel(),t.seed,ModFlora.ANCESTRAL_HEART.get().defaultBlockState());return t;
    }
    private static void clear(GameTestHelper h,ColossalTrees.Tree t){
        for(int i=0;i<400;i++)if(!AncestralFruitClusters.clear(h.getLevel(),t))break;
        var entities=new ArrayList<net.minecraft.world.entity.Entity>();h.getLevel().getAllEntities().forEach(entities::add);
        for(var entity:entities)if(entity instanceof AncestralEntity spirit&&spirit.tree()==t)entity.discard();
        ColossalTrees.get(h.getLevel()).trees.remove(t);h.getLevel().setBlock(t.seed,Blocks.AIR.defaultBlockState(),2);
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_awareness")
    public static void realAbsorptionFillsDifferentReservesWithoutInstantPower(GameTestHelper h){
        var p=owner(h,"needs-owner");var t=tree(h,p);float damage=AncestralEcology.damage(t);
        try{var blocks=new net.minecraft.world.level.block.Block[]{Blocks.WATER,Blocks.STONE,Blocks.OAK_LOG};
            for(int i=0;i<blocks.length;i++){BlockPos at=t.base.offset(10+i*3,-8,10);h.getLevel().setBlock(at,blocks[i].defaultBlockState(),2);check(AncestralEcology.consume(h.getLevel(),t,at,null),"Real nourishment was rejected");}
            check(AncestralConsciousness.reserve(t,"water")>0&&AncestralConsciousness.reserve(t,"minerals")>0&&AncestralConsciousness.reserve(t,"vegetation")>0,"Nutrition was not classified");
            check(AncestralEcology.damage(t)==damage,"Nutrition instantly increased damage");
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_awareness")
    public static void fortifiedTreeWithdrawsFruitWithoutDestroyingItsHarvest(GameTestHelper h){
        var p=owner(h,"retreat-owner");var t=tree(h,p);t.apples=8;
        try{for(var anchor:AncestralTreeForm.of(t).anchors){var at=t.origin().offset(anchor.support());h.getLevel().getChunkAt(at);AncestralEcology.put(h.getLevel(),at,ModFlora.ANCESTRAL_WOOD.get().defaultBlockState());var centre=t.origin().offset(anchor.center());for(int x:new int[]{-6,6})for(int z:new int[]{-6,6})h.getLevel().getChunkAt(centre.offset(x,0,z));}
            AncestralEcology.fruits(h.getLevel(),t);for(int i=0;i<400;i++)AncestralFruitClusters.tick(h.getLevel(),t);check(!t.fruitClusters.isEmpty(),"No fruit existed before the threat");
            for(int i=0;i<3;i++)AncestralLife.hurt(h.getLevel(),t,1,null,true);AncestralConsciousness.pulse(h.getLevel(),t,null);
            for(int i=0;i<400;i++)AncestralFruitClusters.tick(h.getLevel(),t);
            check(AncestralConsciousness.state(t)==2&&t.fruitClusters.isEmpty(),"Threat did not withdraw the bunches");check(t.apples==8,"Withdrawal deleted or multiplied harvestable stock");
            t.mind.putBoolean("attacked",false);AncestralConsciousness.pulse(h.getLevel(),t,null);for(int i=0;i<400;i++)AncestralFruitClusters.tick(h.getLevel(),t);
            check(!t.fruitClusters.isEmpty()&&t.apples==8,"Calming did not restore the same harvest");
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_awareness")
    public static void repeatedDamageLeavesPersistentKnottedAndResistantBark(GameTestHelper h){
        var t=tree(h,owner(h,"scar-owner"));int y=10,x=0;
        for(int probe=1;probe<t.reach();probe++)if(ColossalTrees.shape(t,probe,y,0)==ColossalTrees.WOOD)x=probe;
        BlockPos at=t.origin().offset(x,y,0);int outside=ColossalTrees.shape(t,x+1,y,0);
        try{AncestralEcology.put(h.getLevel(),at,ModFlora.ANCESTRAL_WOOD.get().defaultBlockState());h.getLevel().destroyBlock(at,false);
            check(outside!=ColossalTrees.WOOD&&ColossalTrees.shape(t,x+1,y,0)==ColossalTrees.WOOD,"Repair memory did not form a bark knot");
            check(AncestralConsciousness.hardness(t,at)>1,"Scar did not strengthen bark");
            boolean visible=false;for(int dy=0;dy<16;dy++){BlockPos mark=new BlockPos(at.getX(),(at.getY()&~15)+dy,at.getZ());var bark=AncestralConsciousness.bark(t,mark,ModFlora.ANCESTRAL_WOOD.get().defaultBlockState());if(bark.getValue(AncestralBlocks.SCAR)){visible=true;check(!bark.getValue(AncestralBlocks.LIT),"Scar ignored the lighting switch");}}
            check(visible,"Scar has no visible bark state");
            var data=new ColossalTrees();data.trees.add(t);var copy=ColossalTrees.load(data.save(new CompoundTag())).trees.get(0);
            check(copy.mind.getCompound("scars").equals(t.mind.getCompound("scars")),"Reload lost scar memory");
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_awareness")
    public static void dangerRalliesRealGuardsAndFortifiesTheAttackedSide(GameTestHelper h){
        var p=owner(h,"rally-owner");var t=tree(h,p);AncestralConsciousness.feed(t,"minerals",200);
        for(BlockPos pos:BlockPos.betweenClosed(t.seed.offset(-4,0,-4),t.seed.offset(4,6,4)))if(!pos.equals(t.seed))h.getLevel().setBlock(pos,pos.getY()==t.seed.getY()?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        var guard=ModEntities.ANCESTRAL_SPIRIT.get().create(h.getLevel());guard.bind(t,false);guard.moveTo(t.base.getX()+35,t.base.getY()+1,t.base.getZ());h.getLevel().addFreshEntity(guard);
        var enemy=EntityType.ZOMBIE.create(h.getLevel());enemy.setNoAi(true);enemy.moveTo(t.seed.getX()+10,t.seed.getY()+1,t.seed.getZ());h.getLevel().addFreshEntity(enemy);
        BlockPos protectedBlock=t.seed.offset(3,-2,0);h.getLevel().setBlock(protectedBlock,Blocks.BRICKS.defaultBlockState(),2);AncestralLandData.get(h.getLevel()).record(protectedBlock,p.getUUID());
        try{for(int i=0;i<3;i++)AncestralLife.hurt(h.getLevel(),t,1,enemy,true);AncestralConsciousness.pulse(h.getLevel(),t,null);
            check(AncestralConsciousness.state(t)==2&&guard.getTarget()==enemy,"Guards did not focus the aggressor");
            check(guard.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(t.seed))<24*24,"Guard did not rally near the seed");
            check(h.getLevel().getBlockState(t.seed.offset(3,0,0)).is(ModFlora.ANCESTRAL_ROOT.get()),"Attacked side was not reinforced");
            check(h.getLevel().getBlockState(protectedBlock).is(Blocks.BRICKS),"Defense consumed protected construction");
        }finally{enemy.discard();clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_awareness")
    public static void loadedWaterTerrainSelectsAndPersistsARiverPersonality(GameTestHelper h){
        var t=tree(h,owner(h,"river-profile"));t.mind.putBoolean("profileReady",false);
        try{for(int i=0;i<16;i++){double angle=i*Math.PI/8;var at=t.base.offset((int)(Math.cos(angle)*(t.radius+12)),2,(int)(Math.sin(angle)*(t.radius+12)));h.getLevel().getChunkAt(at);h.getLevel().setBlock(at,Blocks.WATER.defaultBlockState(),2);}
            AncestralConsciousness.initialize(h.getLevel(),t);
            check(t.mind.getBoolean("profileReady")&&t.mind.getInt("profile")==1,"Water terrain did not shape the tree");
            check(t.mind.getIntArray("rootHeights").length==16,"Root terrain memory was not recorded");
            check(AncestralConsciousness.appetite(t,Blocks.WATER.defaultBlockState())>0,"Thirst did not prioritize water for foraging");
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_awareness",timeoutTicks=200)
    public static void requestedChamberHasRealConnectionsAndPreservesProtectedBlocks(GameTestHelper h){
        var p=owner(h,"room-owner");var t=tree(h,p);AncestralConsciousness.feed(t,"vegetation",1000);
        p.moveTo(t.base.getX(),t.base.getY()+1,t.base.getZ());
        try{var visitor=owner(h,"room-visitor");visitor.moveTo(p.position());check(!AncestralManagement.action(visitor,t.id,11,0),"Visitor requested a chamber");check(AncestralManagement.action(p,t.id,11,0),"Owner could not request a chamber");var form=AncestralTreeForm.of(t);var room=form.rooms.get(0);
            for(int x=-8;x<=room.x()+16;x+=8)for(int z=Math.min(-8,room.z()-16);z<=Math.max(8,room.z()+16);z+=8)h.getLevel().getChunkAt(t.base.offset(x,0,z));
            BlockPos keep=t.origin().offset(room.x(),room.floor()+form.ground+3,room.z()+3);h.getLevel().setBlock(keep,Blocks.BRICKS.defaultBlockState(),2);AncestralLandData.get(h.getLevel()).record(keep,p.getUUID());
            for(int i=0;i<6000&&!t.mind.getBoolean("habitatComplete");i++){AncestralEcology.beginTick(h.getLevel());try{AncestralHabitat.tick(h.getLevel(),t,null);}finally{AncestralEcology.endTick();}}
            check(t.mind.getBoolean("habitatComplete"),"Room construction did not finish");
            BlockPos floor=t.origin().offset(room.x(),room.floor()+form.ground,room.z());
            check(h.getLevel().getBlockState(floor).is(ModFlora.ANCESTRAL_WOOD.get())&&h.getLevel().getBlockState(floor.above(2)).isAir(),"Requested room has no usable floor or interior");
            check(h.getLevel().getBlockState(keep).is(Blocks.BRICKS)&&t.mind.getBoolean("habitatBlocked"),"Room growth overwrote protected furniture");
            check(t.fuel<199000&&AncestralConsciousness.reserve(t,"vegetation")==872,"Chamber did not consume its construction resources");
        }finally{clear(h,t);}h.succeed();
    }
}
