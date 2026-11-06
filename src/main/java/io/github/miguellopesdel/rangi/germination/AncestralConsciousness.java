package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.tags.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.*;

/** Persistent needs, danger memory and readable decisions, independent of combat maturation. */
final class AncestralConsciousness {
    static int state(ColossalTrees.Tree t){return t.mind.getInt("state");}
    static long reserve(ColossalTrees.Tree t,String key){return Math.max(0,t.mind.getLong(key));}
    static void feed(ColossalTrees.Tree t,String key,long amount){t.mind.putLong(key,Math.min(1_000_000,reserve(t,key)+Math.max(0,Math.min(1_000_000,amount))));}
    static boolean spend(ColossalTrees.Tree t,String key,long amount){if(reserve(t,key)<amount)return false;t.mind.putLong(key,reserve(t,key)-amount);return true;}
    static void revise(ColossalTrees.Tree t){t.mind.putInt("revision",t.mind.getInt("revision")+1);}
    static void nourish(ColossalTrees.Tree t,BlockState state){
        if(state.getFluidState().is(FluidTags.WATER))feed(t,"water",20);
        else if(state.getFluidState().is(FluidTags.LAVA))feed(t,"minerals",12);
        else if(state.is(BlockTags.LOGS)||state.is(BlockTags.LEAVES)||state.is(BlockTags.SAPLINGS)||state.is(BlockTags.FLOWERS)||state.getBlock() instanceof net.minecraft.world.level.block.BushBlock||state.is(net.minecraft.world.level.block.Blocks.MOSS_BLOCK))feed(t,"vegetation",16);
        else if(state.is(BlockTags.BASE_STONE_OVERWORLD)||state.is(BlockTags.BASE_STONE_NETHER))feed(t,"minerals",2);
        else if(state.is(BlockTags.DIRT))feed(t,"vegetation",2);
        else feed(t,"minerals",6);
    }
    static int appetite(ColossalTrees.Tree t,BlockState food){
        if(food.getFluidState().is(FluidTags.WATER)&&reserve(t,"water")<64)return 12;
        if((food.is(BlockTags.LOGS)||food.is(BlockTags.LEAVES))&&reserve(t,"vegetation")<256)return 6;
        return 0;
    }
    static void initialize(ServerLevel level,ColossalTrees.Tree t){
        if(t.mind.getBoolean("profileReady"))return;
        int low=Integer.MAX_VALUE,high=Integer.MIN_VALUE,water=0,forest=0,loaded=0,heading=0;int[] waterBySide=new int[4],heights=new int[16];
        for(int i=0;i<16;i++){
            double angle=i*Math.PI/8;BlockPos at=t.base.offset((int)(Math.cos(angle)*(t.radius+12)),0,(int)(Math.sin(angle)*(t.radius+12)));
            if(!level.hasChunkAt(at))continue;loaded++;
            int y=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,at.getX(),at.getZ())-1;
            while(y>level.getMinBuildHeight()){
                BlockState top=level.getBlockState(new BlockPos(at.getX(),y,at.getZ()));
                if(!top.isAir()&&!AncestralBlocks.ancestral(top)&&!top.is(ModFlora.ANCESTRAL_FRUIT.get()))break;y--;
            }
            heights[i]=Math.max(-24,Math.min(24,y-t.base.getY()+1));
            low=Math.min(low,y);high=Math.max(high,y);
            for(int dy=-3;dy<=4;dy++){
                var pos=new BlockPos(at.getX(),y+dy,at.getZ());var block=level.getBlockState(pos);
                if(block.getFluidState().is(FluidTags.WATER)){water++;waterBySide[i/4]++;}
                if(block.is(BlockTags.LOGS)||block.is(BlockTags.LEAVES))forest++;
            }
        }
        if(loaded<4)return;
        for(int i=1;i<4;i++)if(waterBySide[i]>waterBySide[heading])heading=i;
        int profile=water>=3?1:forest>=4?3:high-low>=12?2:0;
        t.mind.putBoolean("profileReady",true);t.mind.putInt("profile",profile);t.mind.putInt("heading",heading);t.mind.putIntArray("rootHeights",heights);
        if(!t.mind.getBoolean("reservesReady")){feed(t,"water",100);feed(t,"vegetation",100);t.mind.putBoolean("reservesReady",true);}
        revise(t);
        if(t.cursor>0&&!t.growthPaused){t.cursor=0;t.reshaping=true;}
    }
    static void attacked(ServerLevel level,ColossalTrees.Tree t,Entity attacker){
        if(attacker!=null&&attacker.getUUID().equals(t.owner))return;
        long now=level.getGameTime();int pressure=now-t.mind.getLong("lastAttack")<200?t.mind.getInt("pressure")+1:1;
        t.mind.putLong("lastAttack",now);t.mind.putBoolean("attacked",true);t.mind.putInt("pressure",Math.min(100,pressure));
        if(attacker!=null){double angle=Math.atan2(attacker.getZ()-t.seed.getZ(),attacker.getX()-t.seed.getX());t.mind.putInt("side",Math.floorMod((int)Math.round(angle/(Math.PI/2)),4));}
    }
    static void scar(ServerLevel level,ColossalTrees.Tree t,BlockPos pos,Entity actor){
        attacked(level,t,actor);
        // One scar per damaged section and quiet interval, not one mutation per voxel of a large blast.
        String key=Long.toString(SectionPos.asLong(pos));CompoundTag scars=t.mind.getCompound("scars");
        if(!scars.contains(key)&&scars.size()>=64)return;
        CompoundTag scar=scars.getCompound(key);long now=level.getGameTime();
        if(!scar.contains("last")||now-scar.getLong("last")>=40){
            scar.putLong("pos",pos.asLong());scar.putLong("last",now);scar.putInt("hits",Math.min(8,scar.getInt("hits")+1));scars.put(key,scar);t.mind.put("scars",scars);revise(t);
        }
    }
    static double hardness(ColossalTrees.Tree t,BlockPos pos){
        var scar=t.mind.getCompound("scars").getCompound(Long.toString(SectionPos.asLong(pos)));
        return 1+Math.min(3,scar.getInt("hits")*.25+reserve(t,"minerals")/20000.0);
    }
    static BlockState bark(ColossalTrees.Tree t,BlockPos pos,BlockState state){
        if(!state.hasProperty(AncestralBlocks.SCAR))return state;
        if(t.mind.getCompound("scars").contains(Long.toString(SectionPos.asLong(pos)))&&Math.floorMod(pos.getX()*3+pos.getZ()*5-pos.getY(),11)<2)
            return state.setValue(AncestralBlocks.SCAR,true);
        return state.setValue(AncestralBlocks.SCAR,false);
    }
    static int observation(ColossalTrees.Tree t){return spend(t,"hunt",1)?20:5;}
    static int attackBudget(ColossalTrees.Tree t){return state(t)==3?2:Math.min(32,8+AncestralEcology.tier(t));}
    static double healing(ColossalTrees.Tree t){
        boolean wounded=t.seedLife<AncestralEcology.maxSeedLife(t)||t.life<AncestralEcology.maxLife(t);
        return wounded&&spend(t,"water",1)?(state(t)==3?.04:.03):.01;
    }
    static int desiredState(ColossalTrees.Tree t,long now){
        double health=Math.min(t.seedLife/AncestralEcology.maxSeedLife(t),t.life/AncestralEcology.maxLife(t));
        if(health<.35)return 3;
        if(!t.mind.getBoolean("attacked")||now-t.mind.getLong("lastAttack")>=600)return t.mind.contains("lastIntruder")&&now-t.mind.getLong("lastIntruder")<100?1:0;
        return health<.35?3:health<.75||t.mind.getInt("pressure")>=3||t.wounds.size()>=3?2:1;
    }
    static void pulse(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner){
        int before=state(t),next=desiredState(t,level.getGameTime());
        t.mind.putInt("priority",next>0?next:t.fuel<64?4:!t.wounds.isEmpty()?5:t.mind.getInt("rooms")>0&&!t.mind.getBoolean("habitatComplete")?6:0);
        if(next==3)t.nextMove=Math.min(t.nextMove,level.getGameTime()+60);
        if(before!=next){
            t.mind.putInt("state",next);t.mind.putInt("habitatCursor",0);t.mind.putBoolean("habitatComplete",false);revise(t);AncestralEcology.fruits(level,t);
            if(next>=2)reinforce(level,t,owner);
            if(owner!=null)owner.displayClientMessage(net.minecraft.network.chat.Component.translatable("rangi.ancestral.awareness."+next),false);
            if(owner!=null)owner.playNotifySound(SoundEvents.WARDEN_HEARTBEAT,SoundSource.BLOCKS,.6F,next==3?1.6F:next==0?.65F:1F);
            level.playSound(null,t.base,SoundEvents.WARDEN_HEARTBEAT,SoundSource.BLOCKS,2F,next==3?1.6F:.7F);
        }
        if(next>=2&&level.getGameTime()%40==0||before>=2&&next<2)defensiveRoot(level,t,next>=2);
        AncestralHabitat.shutters(level,t,owner);
        if(next>=2){
            if(level.getGameTime()%100==0)reinforce(level,t,owner);
            for(var guard:level.getEntitiesOfClass(AncestralEntity.class,new AABB(t.base).inflate(t.reach()+24,t.height,t.reach()+24)))if(!guard.avatar()&&guard.tree()==t){
                if(t.threat!=null&&level.getEntity(t.threat) instanceof LivingEntity threat)guard.setTarget(threat);
                if(guard.distanceToSqr(Vec3.atCenterOf(t.seed))>24*24){BlockPos post=nearSeed(level,t,guard);if(post!=null)guard.moveTo(post.getX()+.5,post.getY(),post.getZ()+.5);}
            }
        }
        if(next==0){t.threat=null;t.mind.putInt("pressure",0);}
        if(owner!=null&&level.getGameTime()>=t.mind.getLong("nextNotice")){
            if(t.fuel<64)owner.displayClientMessage(net.minecraft.network.chat.Component.translatable("rangi.ancestral.hungry"),true);
            else if(reserve(t,"water")==0)owner.displayClientMessage(net.minecraft.network.chat.Component.translatable("rangi.ancestral.thirsty"),true);
            t.mind.putLong("nextNotice",level.getGameTime()+1200);
        }
        if(owner!=null&&insideOwner(t,owner)&&level.getGameTime()%100==0)
            level.sendParticles(owner,next==0?ParticleTypes.HAPPY_VILLAGER:ParticleTypes.SOUL,true,t.base.getX()+.5,t.base.getY()+3,t.base.getZ()+.5,8,.6,.6,.6,.02);
    }
    private static void defensiveRoot(ServerLevel level,ColossalTrees.Tree t,boolean on){
        var form=AncestralTreeForm.of(t);Vec3 from=Vec3.atCenterOf(t.base.above(5));
        if(!form.anchors.isEmpty())from=Vec3.atCenterOf(t.origin().offset(form.anchors.get(Math.floorMod(t.mind.getInt("side")*3,form.anchors.size())).support()));
        var packet=new io.github.miguellopesdel.rangi.network.AncestralRootPacket(t.id.getLeastSignificantBits()^t.id.getMostSignificantBits()^0x5eeda11L,from,Vec3.atCenterOf(t.seed),on);
        for(ServerPlayer player:level.players())if(player.distanceToSqr(from)<512*512||player.distanceToSqr(Vec3.atCenterOf(t.seed))<512*512)
            io.github.miguellopesdel.rangi.network.RangiNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(()->player),packet);
    }
    private static boolean insideOwner(ColossalTrees.Tree t,ServerPlayer owner){return owner.blockPosition().distSqr(t.base)<(t.reach()+24.0)*(t.reach()+24.0);}
    static BlockPos nearSeed(ServerLevel level,ColossalTrees.Tree t,AncestralEntity guard){
        for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++)for(int dy=1;dy<=4;dy++){
            BlockPos at=t.seed.offset(dx,dy,dz);if(!level.hasChunkAt(at)||!level.getBlockState(at.below()).isFaceSturdy(level,at.below(),Direction.UP))continue;
            var box=guard.getBoundingBox().move(Vec3.atBottomCenterOf(at).subtract(guard.position()));if(level.noCollision(guard,box)&&level.getFluidState(at).isEmpty())return at;
        }return null;
    }
    private static void reinforce(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner){
        int changed=0,side=t.mind.getInt("side");var land=AncestralLandData.get(level);
        for(int y=-2;y<=2;y++)for(int a=-2;a<=2;a++){
            int dx=side==0?3:side==2?-3:a,dz=side==1?3:side==3?-3:a;
            BlockPos pos=t.seed.offset(dx,y,dz);
            if(changed>=16||t.fuel<8||reserve(t,"minerals")<2)return;
            if(!level.hasChunkAt(pos)||land.protectedAt(pos)||!level.getEntitiesOfClass(LivingEntity.class,new AABB(pos),LivingEntity::isAlive).isEmpty())continue;
            var old=level.getBlockState(pos);if(!old.isAir()&&!AncestralLandData.natural(old))continue;
            if(AncestralEcology.write(level,pos,ModFlora.ANCESTRAL_ROOT.get().defaultBlockState(),owner)){spend(t,"minerals",2);t.fuel-=8;changed++;}
        }
    }
    private AncestralConsciousness(){}
}
