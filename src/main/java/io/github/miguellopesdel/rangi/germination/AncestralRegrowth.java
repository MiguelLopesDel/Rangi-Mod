package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;

/** Damaged sections regrow their real shape incrementally, without reclaiming player edits. */
final class AncestralRegrowth {
    static void wound(ServerLevel level,BlockPos pos,BlockState old,Entity actor){
        if(!old.is(ModFlora.ANCESTRAL_WOOD.get())&&!old.is(ModFlora.ANCESTRAL_LEAVES.get())&&!old.is(ModFlora.ANCESTRAL_ROOT.get()))return;
        var t=ColossalTrees.get(level).at(pos);
        if(t==null||!t.evolving||t.dead)return;
        if(old.is(ModFlora.ANCESTRAL_WOOD.get())||old.is(ModFlora.ANCESTRAL_ROOT.get()))AncestralConsciousness.scar(level,t,pos,actor);
        else AncestralConsciousness.attacked(level,t,actor);
        long section=SectionPos.asLong(pos);
        if(!t.wounds.containsKey(section)&&t.wounds.size()>=4096)return;
        if(t.wounds.isEmpty())t.nextBodyRepair=level.getGameTime()+100;
        t.wounds.put(section,0);
        for(int dx:new int[]{-6,6})for(int dy:new int[]{-6,6})for(int dz:new int[]{-6,6})if(t.wounds.size()<4096)t.wounds.putIfAbsent(SectionPos.asLong(pos.offset(dx,dy,dz)),0);
        ColossalTrees.get(level).setDirty();
    }
    static void tick(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner){
        if(t.dead||!t.regeneration||t.wounds.isEmpty()||t.fuel<=0||level.getGameTime()<t.nextBodyRepair)return;
        int checked=0,changed=0,unloaded=0;var land=AncestralLandData.get(level);BlockPos origin=t.origin();
        while(!t.wounds.isEmpty()&&checked<1024&&changed<48&&!AncestralEcology.late(checked+1)){
            var entry=t.wounds.entrySet().iterator().next();long key=entry.getKey();int cursor=entry.getValue();SectionPos section=SectionPos.of(key);
            if(!level.hasChunk(section.x(),section.z())){
                t.wounds.remove(key);t.wounds.put(key,cursor);
                if(++unloaded>=t.wounds.size())break;
                continue;
            }
            BlockPos pos=section.origin().offset(cursor&15,cursor>>>8,(cursor>>>4)&15);
            if(cursor==4095)t.wounds.remove(key);else entry.setValue(cursor+1);checked++;
            int kind=ColossalTrees.shape(t,pos.getX()-origin.getX(),pos.getY()-origin.getY(),pos.getZ()-origin.getZ());
            if(kind!=ColossalTrees.WOOD&&kind!=ColossalTrees.PASSAGE&&kind!=ColossalTrees.LEAVES||land.protectedAt(pos))continue;
            BlockState old=level.getBlockState(pos);
            if(!old.isAir()&&!old.canBeReplaced())continue;
            int cost=kind==ColossalTrees.LEAVES?4:32;
            if(t.fuel<cost){t.wounds.put(key,cursor);break;}
            BlockState state=kind==ColossalTrees.LEAVES?ModFlora.ANCESTRAL_LEAVES.get().defaultBlockState():ModFlora.ANCESTRAL_WOOD.get().defaultBlockState().setValue(AncestralBlocks.PASSAGE,kind==ColossalTrees.PASSAGE);
            if(AncestralEcology.write(level,pos,AncestralConsciousness.bark(t,pos,AncestralBlocks.lit(state,t.illuminate)),owner)){t.fuel-=cost;changed++;}
        }
        ColossalTrees.get(level).setDirty();
    }
    private AncestralRegrowth(){}
}
