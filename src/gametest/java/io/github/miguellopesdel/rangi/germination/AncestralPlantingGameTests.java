package io.github.miguellopesdel.rangi.germination;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.util.*;
import net.minecraftforge.gametest.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class AncestralPlantingGameTests {
    private static int fixture;
    @BeforeBatch(batch="ancestral_planting") public static void reset(ServerLevel level){level.getServer().overworld().getDataStorage().set("rangi_ancestral_planting",new AncestralPlanting());}
    private static void check(boolean value,String message){if(!value)throw new GameTestAssertException(message);}
    private static FakePlayer player(GameTestHelper h,String name,int xp){
        var p=FakePlayerFactory.get(h.getLevel(),new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)),name));
        RangiPowers.set(p,false);RangiPowers.grant(p,RangiAbility.GERMINATION);p.experienceLevel=xp;return p;
    }
    private static BlockPos ground(GameTestHelper h){
        var pos=new BlockPos(20000+fixture++*512,80,20000);h.getLevel().getChunkAt(pos);
        h.getLevel().setBlock(pos,Blocks.STONE.defaultBlockState(),2);for(int i=1;i<=6;i++)h.getLevel().setBlock(pos.above(i),Blocks.AIR.defaultBlockState(),2);return pos;
    }
    private static void clear(GameTestHelper h,FakePlayer p){
        var data=ColossalTrees.get(h.getLevel());for(var t:List.copyOf(data.trees))if(t.owner.equals(p.getUUID())){
            data.trees.remove(t);h.getLevel().setBlock(t.seed,Blocks.AIR.defaultBlockState(),2);
            for(var graft:t.grafts)h.getLevel().setBlock(BlockPos.of(graft.getLong("seed")),Blocks.AIR.defaultBlockState(),2);
        }
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_planting")
    public static void firstPlantNeedsAndConsumesExactlyThreeHundredLevels(GameTestHelper h){
        var p=player(h,"plant-first",299);var pos=ground(h);
        try{check(!AncestralEcology.plant(p,pos),"First plant was free");check(p.experienceLevel==299&&h.getLevel().getBlockState(pos.above()).isAir(),"Rejected planting mutated XP or terrain");
            p.experienceLevel=350;check(AncestralEcology.plant(p,pos),"Paid first planting failed");check(p.experienceLevel==50,"Planting did not charge exactly 300 levels");
            check(AncestralPlanting.permit(p)==null,"A second planting was immediately free");
        }finally{clear(h,p);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_planting")
    public static void paidRepeatCanGraftAndDeathDoesNotResetItsAllowance(GameTestHelper h){
        var p=player(h,"plant-repeat",600);var pos=ground(h);
        try{check(AncestralEcology.plant(p,pos),"First seed failed");var tree=AncestralEcology.owned(p,pos);
            BlockPos next=pos.east(8);h.getLevel().getChunkAt(next);h.getLevel().setBlock(next,Blocks.STONE.defaultBlockState(),2);h.getLevel().setBlock(next.above(),Blocks.AIR.defaultBlockState(),2);
            check(AncestralEcology.plant(p,next)&&tree.grafts.size()==1,"Paid graft failed");check(p.experienceLevel==0,"Graft did not cost 300 levels");
            var respawn=new FakePlayer(h.getLevel(),p.getGameProfile());check(AncestralPlanting.permit(respawn)==null,"A fresh player instance bypassed the saved limit");
        }finally{clear(h,p);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_planting")
    public static void yearlyPlantIsFreeOnceAndResetsTheYearFromItsSuccess(GameTestHelper h){
        var p=player(h,"plant-yearly",300);var pos=ground(h);
        try{check(AncestralEcology.plant(p,pos),"First seed failed");
            var tag=AncestralPlanting.get(p).save(new CompoundTag());long now=p.server.overworld().getGameTime();
            tag.getList("players",10).stream().map(v->(CompoundTag)v).filter(v->v.getUUID("id").equals(p.getUUID())).forEach(v->v.putLong("nextFree",now));
            p.server.overworld().getDataStorage().set("rangi_ancestral_planting",AncestralPlanting.load(tag));
            p.experienceLevel=350;var next=ground(h);check(AncestralEcology.plant(p,next),"Elapsed year did not unlock planting");check(p.experienceLevel==350,"Free annual planting consumed XP");
            p.experienceLevel=0;check(AncestralPlanting.permit(p)==null,"Annual planting could repeat immediately");
            var saved=AncestralPlanting.get(p).save(new CompoundTag());var row=saved.getList("players",10).stream().map(v->(CompoundTag)v).filter(v->v.getUUID("id").equals(p.getUUID())).findFirst().orElseThrow();
            check(row.getLong("nextFree")==now+365L*24000L,"Annual cooldown uses the wrong clock or duration");
            var otherDimension=new FakePlayer(p.server.getLevel(net.minecraft.world.level.Level.END),p.getGameProfile());check(AncestralPlanting.permit(otherDimension)==null,"Changing dimension reset the yearly allowance");
        }finally{clear(h,p);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_planting")
    public static void failedPlantDoesNotChargeOrStartTheYear(GameTestHelper h){
        var p=player(h,"plant-failure",300);var pos=ground(h);h.getLevel().setBlock(pos.above(),Blocks.BEDROCK.defaultBlockState(),2);
        try{check(!AncestralEcology.plant(p,pos)&&p.experienceLevel==300,"Failed planting charged XP");
            var saved=AncestralPlanting.get(p).save(new CompoundTag());check(saved.getList("players",10).stream().map(v->(CompoundTag)v).noneMatch(v->v.getUUID("id").equals(p.getUUID())),"Failed planting started the yearly cooldown");
        }finally{clear(h,p);}h.succeed();
    }
    @GameTest(template="limbo_test_empty",batch="ancestral_planting")
    public static void onlyTheFullPowerFlagExemptsThePlayer(GameTestHelper h){
        var p=player(h,"plant-full-power",0);RangiPowers.grant(p,RangiAbility.values());var pos=ground(h);
        try{check(!RangiPowers.full(p)&&!AncestralEcology.plant(p,pos),"Individually granted abilities bypassed the limit");
            RangiPowers.set(p,true);check(AncestralEcology.plant(p,pos)&&p.experienceLevel==0,"Full Rangi was not exempt");
        }finally{clear(h,p);}h.succeed();
    }
}
