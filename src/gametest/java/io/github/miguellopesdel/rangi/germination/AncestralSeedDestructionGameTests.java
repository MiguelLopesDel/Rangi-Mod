package io.github.miguellopesdel.rangi.germination;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.launch.TerrainBatch;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.*;
import net.minecraftforge.event.level.*;
import net.minecraftforge.gametest.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class AncestralSeedDestructionGameTests {
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static FakePlayer player(GameTestHelper h,String name){return FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)),name));}
    private static ColossalTrees.Tree tree(GameTestHelper h,FakePlayer p){
        var t=new ColossalTrees.Tree(p.getUUID(),h.absolutePos(new BlockPos(5,80,5)),40,8);
        t.evolving=true;t.phase=1;t.seed=t.base.below(12);t.seedGoal=t.seed;t.growthPaused=true;
        t.terrainEnabled=false;t.creaturesEnabled=false;t.regeneration=false;t.nextMove=Long.MAX_VALUE;
        t.seedLife=AncestralEcology.maxSeedLife(t);
        h.getLevel().setBlock(t.seed,ModFlora.ANCESTRAL_HEART.get().defaultBlockState(),2);ColossalTrees.get(h.getLevel()).trees.add(t);return t;
    }
    private static void clear(GameTestHelper h,ColossalTrees.Tree t){ColossalTrees.get(h.getLevel()).trees.remove(t);h.getLevel().setBlock(t.seed,Blocks.AIR.defaultBlockState(),2);}
    private static boolean cut(GameTestHelper h,BlockPos pos,Entity actor)throws Exception{
        var method=io.github.miguellopesdel.rangi.launch.AirCuts.class.getDeclaredMethod("perforate",net.minecraft.server.level.ServerLevel.class,BlockPos.class,Entity.class,TerrainBatch.class);
        method.setAccessible(true);try(var batch=new TerrainBatch(h.getLevel())){return (boolean)method.invoke(null,h.getLevel(),pos,actor,batch);}
    }
    private static void remaining(ColossalTrees.Tree t,double fraction){check(Math.abs(t.seedLife-AncestralEcology.maxSeedLife(t)*fraction)<.001,"Wrong seed damage: "+t.seedLife);}
    @GameTest(template="limbo_test_empty",batch="ancestral_seed")
    public static void frozenAirWoundsTheSeedAndRepeatedHitsCanKillIt(GameTestHelper h)throws Exception{
        var p=player(h,"seed-cut-owner");var other=player(h,"seed-cut-attacker");var t=tree(h,p);
        try{check(!cut(h,t.seed,other),"A living seed was cut away");remaining(t,.9);
            check(!t.dead&&h.getLevel().getBlockState(t.seed).is(ModFlora.ANCESTRAL_HEART.get()),"One cut killed the tree");
            for(int i=0;i<9;i++)cut(h,t.seed,other);
            check(t.dead&&h.getLevel().getBlockState(t.seed).isAir(),"Exhausting seed life did not destroy it");
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_seed")
    public static void ordinaryAndDirectChunkWritesCannotEraseALivingSeed(GameTestHelper h){
        var t=tree(h,player(h,"seed-writes"));
        try{check(!h.getLevel().destroyBlock(t.seed,false),"Destroy block erased the seed");remaining(t,.9);
            check(!h.getLevel().setBlock(t.seed,Blocks.AIR.defaultBlockState(),2),"Set block erased the seed");remaining(t,.8);
            check(h.getLevel().getChunkAt(t.seed).setBlockState(t.seed,Blocks.STONE.defaultBlockState(),false)==null,"Direct chunk write erased the seed");remaining(t,.7);
            try(var batch=new TerrainBatch(h.getLevel())){check(!batch.set(t.seed,Blocks.AIR.defaultBlockState()),"Batch replacement erased the seed");}remaining(t,.6);
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_seed")
    public static void blockBreakChargesTenPercentOnlyOnce(GameTestHelper h){
        var t=tree(h,player(h,"seed-break-owner"));var other=player(h,"seed-break-attacker");
        try{var event=new BlockEvent.BreakEvent(h.getLevel(),t.seed,h.getLevel().getBlockState(t.seed),other);MinecraftForge.EVENT_BUS.post(event);
            check(event.isCanceled(),"Breaking a living seed was allowed");remaining(t,.9);
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_seed")
    public static void explosionChargesFivePercentOnlyOnce(GameTestHelper h){
        var t=tree(h,player(h,"seed-blast-owner"));var other=player(h,"seed-blast-attacker");
        try{var blast=new Explosion(h.getLevel(),other,t.seed.getX(),t.seed.getY(),t.seed.getZ(),4,false,Explosion.BlockInteraction.DESTROY);
            blast.getToBlow().add(t.seed);MinecraftForge.EVENT_BUS.post(new ExplosionEvent.Detonate(h.getLevel(),blast,new ArrayList<>()));
            check(!blast.getToBlow().contains(t.seed),"Explosion could erase the living seed");remaining(t,.95);
        }finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_seed")
    public static void ownerCanRemoveTheSeedWithFrozenAir(GameTestHelper h)throws Exception{
        var p=player(h,"seed-owner-removes");var t=tree(h,p);
        try{check(cut(h,t.seed,p)&&t.dead&&h.getLevel().getBlockState(t.seed).isAir(),"Owner cannot remove their own seed");}
        finally{clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_seed")
    public static void stoppedTimeCannotExecuteTheSeedGaugeWhileItsRealLifeRemains(GameTestHelper h){
        var p=player(h,"seed-gauge-owner");var other=player(h,"seed-gauge-attacker");var t=tree(h,p);
        var spirit=io.github.miguellopesdel.rangi.registry.ModEntities.ANCESTRAL_SPIRIT.get().create(h.getLevel());
        spirit.bind(t,true,true);spirit.moveTo(t.seed.getX()+.5,t.seed.getY()+1,t.seed.getZ()+.5);h.getLevel().addFreshEntity(spirit);t.seedAvatar=spirit.getUUID();
        var source=new net.minecraft.world.damagesource.DamageSource(h.getLevel().registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE)
                .getHolderOrThrow(io.github.miguellopesdel.rangi.registry.ModDamageTypes.LAUNCH_STRIKE),other,other);
        double before=t.seedLife;float blow=io.github.miguellopesdel.rangi.launch.OutOfTime.blow(spirit,100F);
        try{
            check(blow<before&&blow>spirit.getHealth(),"Fixture does not distinguish gauge and actual seed life");
            io.github.miguellopesdel.rangi.launch.OutOfTime.strike(spirit,source,100F);
            check(!t.dead&&Math.abs(t.seedLife-(before-blow))<.01,"The seed gauge was executed instead of damaging its real life");
            spirit.die(source);check(!t.dead&&spirit.isAlive(),"Direct gauge death killed a living seed");
        }finally{spirit.discard();clear(h,t);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_seed")
    public static void internalSeedMovementDoesNotDamageTheTree(GameTestHelper h){
        var p=player(h,"seed-internal-move");var t=tree(h,p);BlockPos old=t.seed,next=old.east();
        try{check(AncestralEcology.write(h.getLevel(),next,ModFlora.ANCESTRAL_HEART.get().defaultBlockState(),p),"Internal move could not place seed");
            check(AncestralEcology.write(h.getLevel(),old,ModFlora.ANCESTRAL_ROOT.get().defaultBlockState(),p),"Internal move could not replace old seed");t.seed=next;
            remaining(t,1);check(!t.dead,"Internal seed movement killed the tree");
        }finally{clear(h,t);h.getLevel().setBlock(old,Blocks.AIR.defaultBlockState(),2);}h.succeed();
    }
}
