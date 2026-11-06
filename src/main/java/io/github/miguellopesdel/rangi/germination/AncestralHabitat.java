package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import java.util.*;

/** Owner-requested bough chambers and real, climbable connections built with bounded work. */
final class AncestralHabitat {
    static final int CAPACITY=12;
    record Room(int x,int floor,int z){}
    private record Box(int x,int y,int z,int sx,int sy,int sz){int volume(){return sx*sy*sz;}BlockPos at(int i){return new BlockPos(x+i%sx,y+i/(sx*sz),z+i/sx%sz);}}
    private static final Map<ColossalTrees.Tree,Work> WORK=new WeakHashMap<>();
    private static final class Work {final List<Box> boxes=new ArrayList<>();final int radius,height,count;final boolean closed;int index,cursor;
        Work(ColossalTrees.Tree t,AncestralTreeForm form){radius=t.radius;height=t.height;count=form.rooms.size();closed=form.closed;
            int top=form.rooms.stream().mapToInt(Room::floor).max().orElse(0);
            if(top>0)boxes.add(new Box(-6,form.ground+1,-6,13,top+7,13));
            for(Room room:form.rooms){int length=Math.max(1,(int)Math.ceil(Math.hypot(room.x,room.z)));
                for(int step=0;step<=length;step+=3){int x=(int)Math.round(room.x*step/(double)length),z=(int)Math.round(room.z*step/(double)length);boxes.add(new Box(x-3,form.ground+room.floor,z-3,7,8,7));}
                boxes.add(new Box(room.x-8,form.ground+room.floor,room.z-8,17,13,17));
            }
            int saved=t.mind.getInt("habitatCursor");while(index<boxes.size()&&saved>=boxes.get(index).volume())saved-=boxes.get(index++).volume();cursor=saved;
        }
    }
    static int[] stair(int y){int p=Math.floorMod(y,40);return p<10?new int[]{-5+p,-5}:p<20?new int[]{5,-5+p-10}:p<30?new int[]{5-(p-20),5}:new int[]{-5,5-(p-30)};}
    static int sample(int x,int y,int z,List<Room> rooms,boolean closed){
        if(rooms.isEmpty()||y<1)return -1;int top=0;for(Room room:rooms)top=Math.max(top,room.floor);
        if(Math.abs(x)<=5&&Math.abs(z)<=5){
            int[] step=stair(y);if(y<=top&&x==step[0]&&z==step[1])return ColossalTrees.WOOD;
            int[] a=stair(y-1),b=stair(y-2);
            if(y<=top+2&&(x==a[0]&&z==a[1]||x==b[0]&&z==b[1]))return ColossalTrees.HOLLOW;
        }
        for(Room room:rooms){int dy=y-room.floor;if(dy<0||dy>7)continue;
            double length=room.x*(double)room.x+room.z*(double)room.z;
            double along=Math.max(0,Math.min(1,(x*(double)room.x+z*(double)room.z)/Math.max(1,length)));
            double distance=Math.hypot(x-room.x*along,z-room.z*along);
            if(distance>3)continue;
            if(dy==0){int[] a=stair(y-1),b=stair(y-2);if(x==a[0]&&z==a[1]||x==b[0]&&z==b[1])return ColossalTrees.HOLLOW;return ColossalTrees.WOOD;}
            if(dy==7||distance>=2.3)return ColossalTrees.WOOD;
            if(closed&&along>.80&&along<.84)return ColossalTrees.PASSAGE;
            return ColossalTrees.HOLLOW;
        }
        for(Room room:rooms){int dy=y-room.floor,dx=x-room.x,dz=z-room.z;
            if(dx*dx+dz*dz<=64&&dy>=0&&dy<=12){
                boolean shell=dx*dx+dz*dz>=49||dy==0||dy>=11;
                if(shell)return ColossalTrees.WOOD;
                return ColossalTrees.HOLLOW;
            }
        }
        if(Math.abs(x)<=6&&Math.abs(z)<=6&&y<=top+7){
            for(Room room:rooms)if(y==room.floor){int[] a=stair(y-1),b=stair(y-2);if(x==a[0]&&z==a[1]||x==b[0]&&z==b[1])return ColossalTrees.HOLLOW;return ColossalTrees.WOOD;}
            int[] step=stair(y);if(y<=top&&x==step[0]&&z==step[1])return ColossalTrees.WOOD;
            if(Math.abs(x)==6||Math.abs(z)==6)return ColossalTrees.WOOD;
            return ColossalTrees.HOLLOW;
        }
        return -1;
    }
    static boolean request(ServerPlayer player,ColossalTrees.Tree t){
        int rooms=t.mind.getInt("rooms");if(rooms>=CAPACITY)return false;
        if(AncestralConsciousness.state(t)>=2){player.displayClientMessage(net.minecraft.network.chat.Component.translatable("rangi.ancestral.room_danger"),true);return false;}
        if(t.fuel<1000||AncestralConsciousness.reserve(t,"vegetation")<128){player.displayClientMessage(net.minecraft.network.chat.Component.translatable("rangi.ancestral.room_cost"),true);return false;}
        t.fuel-=1000;AncestralConsciousness.spend(t,"vegetation",128);t.mind.putInt("rooms",rooms+1);t.mind.putInt("habitatCursor",0);t.mind.putBoolean("habitatBlocked",false);t.mind.putBoolean("habitatComplete",false);AncestralConsciousness.revise(t);WORK.remove(t);
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("rangi.ancestral.room_requested"),false);return true;
    }
    static void shutters(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner){
        if(t.mind.getInt("rooms")==0)return;var form=AncestralTreeForm.of(t);var land=AncestralLandData.get(level);int changed=0;
        for(Room room:form.rooms){double length=Math.max(1,Math.hypot(room.x,room.z));
            for(int dy=1;dy<=6;dy++)for(int across=-2;across<=2;across++){
                int x=(int)Math.round(room.x*.82-room.z/length*across),z=(int)Math.round(room.z*.82+room.x/length*across);
                BlockPos local=new BlockPos(x,form.ground+room.floor+dy,z),pos=t.origin().offset(local);
                if(changed>=24)return;
                if(!level.hasChunkAt(pos)||land.protectedAt(pos))continue;
                int kind=form.sample(local.getX(),local.getY(),local.getZ());var old=level.getBlockState(pos);
                if(form.closed&&kind==ColossalTrees.PASSAGE&&(old.isAir()||old.is(ModFlora.ANCESTRAL_WOOD.get()))){
                    var state=AncestralBlocks.lit(ModFlora.ANCESTRAL_WOOD.get().defaultBlockState().setValue(AncestralBlocks.PASSAGE,true),t.illuminate);
                    if(old!=state&&t.fuel>=2&&AncestralEcology.write(level,pos,state,owner)){t.fuel-=2;changed++;}
                }else if(!form.closed&&kind==ColossalTrees.HOLLOW&&old.is(ModFlora.ANCESTRAL_WOOD.get())&&old.getValue(AncestralBlocks.PASSAGE)){
                    if(AncestralEcology.write(level,pos,Blocks.AIR.defaultBlockState(),owner))changed++;
                }
            }
        }
    }
    static void tick(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner){
        if(t.dead||t.mind.getInt("rooms")==0||t.fuel<=0||AncestralConsciousness.state(t)==3)return;
        var form=AncestralTreeForm.of(t);var work=WORK.get(t);
        if(work==null||work.radius!=t.radius||work.height!=t.height||work.count!=form.rooms.size()||work.closed!=form.closed){
            if(t.mind.getInt("planRadius")!=t.radius||t.mind.getInt("planHeight")!=t.height||t.mind.getInt("planProfile")!=form.profile)t.mind.putInt("habitatCursor",0);
            t.mind.putInt("planRadius",t.radius);t.mind.putInt("planHeight",t.height);t.mind.putInt("planProfile",form.profile);
            work=new Work(t,form);WORK.put(t,work);
        }
        int checks=0,changes=0;var land=AncestralLandData.get(level);
        while(work.index<work.boxes.size()&&checks<768&&changes<48&&!AncestralEcology.late(checks+1)){
            Box box=work.boxes.get(work.index);if(work.cursor>=box.volume()){work.index++;work.cursor=0;continue;}
            BlockPos local=box.at(work.cursor),pos=t.origin().offset(local);if(!level.hasChunkAt(pos))break;
            work.cursor++;checks++;t.mind.putInt("habitatCursor",t.mind.getInt("habitatCursor")+1);
            int kind=form.sample(local.getX(),local.getY(),local.getZ());if(kind==ColossalTrees.NONE||land.protectedAt(pos)){if(land.protectedAt(pos))t.mind.putBoolean("habitatBlocked",true);continue;}
            var old=level.getBlockState(pos);if(old.is(ModFlora.ANCESTRAL_HEART.get())||old.hasBlockEntity())continue;
            if(!old.isAir()&&!old.canBeReplaced()&&!AncestralLandData.natural(old)&&!AncestralBlocks.ancestral(old))continue;
            var state=kind==ColossalTrees.HOLLOW?Blocks.AIR.defaultBlockState():AncestralBlocks.lit((kind==ColossalTrees.LEAVES?ModFlora.ANCESTRAL_LEAVES.get():ModFlora.ANCESTRAL_WOOD.get()).defaultBlockState(),t.illuminate);
            if(state.hasProperty(AncestralBlocks.PASSAGE))state=state.setValue(AncestralBlocks.PASSAGE,kind==ColossalTrees.PASSAGE);
            if(old==state)continue;
            if(!state.isAir()&&!level.getEntitiesOfClass(LivingEntity.class,new AABB(pos),LivingEntity::isAlive).isEmpty())continue;
            if(t.fuel<4)break;
            if(AncestralEcology.write(level,pos,state,owner)){t.fuel-=4;changes++;}
        }
        if(work.index>=work.boxes.size())t.mind.putBoolean("habitatComplete",true);
    }
    private AncestralHabitat(){}
}
