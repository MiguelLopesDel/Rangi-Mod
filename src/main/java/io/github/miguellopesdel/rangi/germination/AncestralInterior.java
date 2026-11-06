package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/** A private ground-level hall, its bark gate and an exterior staircase through natural terrain. */
final class AncestralInterior {
    private static final int[][] RING={{-1,-1},{0,-1},{1,-1},{1,0},{1,1},{0,1},{-1,1},{-1,0}};
    static int end(int radius){return (int)Math.ceil(radius*1.6)+8;}
    static int gate(int radius){return (int)Math.ceil(radius*1.18);}
    static int sample(int x,int y,int z,int radius,int above,int rise){
        int dz=z-end(radius);
        if(Math.abs(x)<=3&&Math.abs(dz)<=3&&y>=0&&y<=rise+5){
            if(y==0||y==rise&&(Math.abs(x)>=2||Math.abs(dz)>=2))return ColossalTrees.WOOD;
            if(y<=rise){int[] step=RING[Math.floorMod(y,8)];if(x==step[0]&&dz==step[1])return ColossalTrees.WOOD;}
            return ColossalTrees.HOLLOW;
        }
        // The collar joins solid trunk wood, so nobody can walk around or over the private gate.
        if(z>=(int)(radius*.75)&&z<=gate(radius)+4&&Math.abs(x)<=3&&y>=1&&y<=6&&(Math.abs(x)==3||y==6))return ColossalTrees.WOOD;
        if(z>=0&&z<=end(radius)&&Math.abs(x)<=3&&y==0)return ColossalTrees.WOOD;
        if(z>=0&&z<=end(radius)&&Math.abs(x)<=2&&y>=1&&y<=5)
            return z==gate(radius)?ColossalTrees.PASSAGE:ColossalTrees.HOLLOW;
        double chamber=radius*.36;int ceiling=Math.min(56,Math.max(18,(int)(above*.22)));
        if(y>=1&&y<=ceiling&&x*x+z*z<chamber*chamber)return ColossalTrees.HOLLOW;
        return -1;
    }
    static BlockPos entry(ColossalTrees.Tree t){return t.base.offset(0,Math.max(0,t.entryRise)+1,end(t.radius)+2);}
    static void initialize(ServerLevel level,ColossalTrees.Tree t){
        if(t.entryRise>=0)return;BlockPos at=t.base.offset(0,0,end(t.radius));if(!level.hasChunkAt(at))return;
        int top=t.base.getY()-1;
        // Read the untouched rim too: rebuilding an existing shaft must not mistake its own hole for the surface.
        for(int[] offset:new int[][]{{0,0},{5,0},{-5,0},{0,5},{0,-5}}){
            BlockPos column=at.offset(offset[0],0,offset[1]);if(!level.hasChunkAt(column))return;
            int surface=Math.min(level.getMaxBuildHeight()-7,level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,column.getX(),column.getZ())-1);
            while(surface>t.base.getY()){
                var state=level.getBlockState(new BlockPos(column.getX(),surface,column.getZ()));
                if(!state.isAir()&&!AncestralBlocks.ancestral(state)&&!state.is(ModFlora.ANCESTRAL_FRUIT.get())&&!state.is(BlockTags.LOGS)&&!state.is(BlockTags.LEAVES)&&!state.is(Blocks.LIGHT))break;
                surface--;
            }
            top=Math.max(top,surface);
        }
        t.entryRise=Math.max(0,Math.min(t.floor()+t.height-t.base.getY()-7,top-t.base.getY()+1));
        ColossalTrees.get(level).setDirty();
    }
    /** Opens the access early, without waiting for the whole colossal growth scan to reach it. */
    static void tick(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner){
        initialize(level,t);if(t.entryRise<0)return;
        if(owner!=null&&level.getGameTime()<t.entryMarkerUntil&&level.getGameTime()%10==0){
            var entry=entry(t);for(int dy=0;dy<8;dy+=2)level.sendParticles(owner,ParticleTypes.END_ROD,true,entry.getX()+.5,entry.getY()+dy,entry.getZ()+.5,3,.3,.2,.3,.01);
        }
        int hallway=(end(t.radius)+1)*7*7,total=hallway+49*(t.entryRise+6),checks=0,changes=0;
        var land=AncestralLandData.get(level);
        while(t.accessCursor<total&&checks<768&&changes<48&&t.fuel>0&&!AncestralEcology.late(checks+1)){
            int index=t.accessCursor,x,y,z;
            if(index<hallway){x=index%7-3;z=index/7%(end(t.radius)+1);y=index/(7*(end(t.radius)+1));}
            else{index-=hallway;x=index%7-3;z=end(t.radius)+index/7%7-3;y=index/49;}
            BlockPos pos=t.base.offset(x,y,z);if(!level.hasChunkAt(pos))break;t.accessCursor++;checks++;
            int kind=sample(x,y,z,t.radius,t.height-(t.base.getY()-t.floor()),t.entryRise);
            if(kind==-1||land.protectedAt(pos))continue;
            var old=level.getBlockState(pos);if(old.is(ModFlora.ANCESTRAL_HEART.get())||old.hasBlockEntity())continue;
            if(!old.isAir()&&!old.canBeReplaced()&&!AncestralLandData.natural(old)&&!AncestralBlocks.ancestral(old))continue;
            var state=kind==ColossalTrees.HOLLOW?Blocks.AIR.defaultBlockState():AncestralBlocks.lit(ModFlora.ANCESTRAL_WOOD.get().defaultBlockState().setValue(AncestralBlocks.PASSAGE,kind==ColossalTrees.PASSAGE),t.illuminate);
            if(old==state)continue;
            if(!state.isAir()&&!level.getEntitiesOfClass(LivingEntity.class,new AABB(pos),LivingEntity::isAlive).isEmpty()){t.accessCursor--;break;}
            if(AncestralEcology.write(level,pos,state,owner)){t.fuel--;changes++;}
        }
    }
    private AncestralInterior(){}
}
