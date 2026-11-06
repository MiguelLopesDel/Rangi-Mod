package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.ability.RangiPowers;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

/** A player-wide planting allowance, persisted in the overworld across lives and dimensions. */
final class AncestralPlanting extends SavedData {
    static final int LEVEL_COST=300;
    static final long YEAR=365L*24000L;
    private final Map<UUID,Long> nextFree=new HashMap<>();
    static AncestralPlanting get(ServerPlayer player){return player.server.overworld().getDataStorage().computeIfAbsent(AncestralPlanting::load,AncestralPlanting::new,"rangi_ancestral_planting");}
    record Permit(AncestralPlanting data,int levels){
        void commit(ServerPlayer player){
            if(data==null)return;
            if(levels>0)player.giveExperienceLevels(-levels);
            data.nextFree.put(player.getUUID(),player.server.overworld().getGameTime()+YEAR);data.setDirty();
            player.displayClientMessage(Component.translatable(levels>0?"rangi.ancestral.plant_paid":"rangi.ancestral.plant_yearly"),false);
        }
    }
    static Permit permit(ServerPlayer player){
        if(RangiPowers.full(player))return new Permit(null,0);
        var data=get(player);long now=player.server.overworld().getGameTime();Long due=data.nextFree.get(player.getUUID());
        if(due!=null&&now>=due)return new Permit(data,0);
        if(player.experienceLevel>=LEVEL_COST)return new Permit(data,LEVEL_COST);
        if(due==null)player.displayClientMessage(Component.translatable("rangi.ancestral.plant_first_cost"),true);
        else player.displayClientMessage(Component.translatable("rangi.ancestral.plant_wait",Math.max(1,(due-now+23999)/24000)),true);
        return null;
    }
    static AncestralPlanting load(CompoundTag tag){
        var data=new AncestralPlanting();
        for(Tag entry:tag.getList("players",10)){var player=(CompoundTag)entry;if(player.hasUUID("id"))data.nextFree.put(player.getUUID("id"),player.getLong("nextFree"));}
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag){
        ListTag players=new ListTag();nextFree.forEach((id,due)->{CompoundTag player=new CompoundTag();player.putUUID("id",id);player.putLong("nextFree",due);players.add(player);});tag.put("players",players);return tag;
    }
}
