package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

/** Temporary magical structures survive reloads, but yield neither logs nor seeds. */
@Mod.EventBusSubscriber(modid=Rangi.MOD_ID)
public final class LivingGrowthData extends SavedData {
    private record Growth(UUID owner, long until) { }
    private final Map<Long, Growth> blocks = new LinkedHashMap<>();
    public static LivingGrowthData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(LivingGrowthData::load, LivingGrowthData::new, "rangi_living_growth");
    }
    public static LivingGrowthData load(CompoundTag tag) {
        LivingGrowthData data = new LivingGrowthData();
        for (Tag value : tag.getList("blocks", Tag.TAG_COMPOUND)) {
            CompoundTag t=(CompoundTag)value; data.blocks.put(t.getLong("pos"), new Growth(t.getUUID("owner"),t.getLong("until")));
        }
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag) {
        ListTag list=new ListTag();
        blocks.forEach((pos,g)->{CompoundTag t=new CompoundTag();t.putLong("pos",pos);t.putUUID("owner",g.owner);t.putLong("until",g.until);list.add(t);});
        tag.put("blocks",list);return tag;
    }
    public static boolean magical(BlockState s) {
        return s.is(ModFlora.LIVING_BLOSSOM.get()) || s.is(ModFlora.LIVING_WOOD.get()) || s.is(ModFlora.LIVING_LEAVES.get()) || s.is(ModFlora.ROOT_LADDER.get());
    }
    public boolean place(ServerPlayer owner, BlockPos pos, BlockState state, int duration) {
        ServerLevel level=owner.serverLevel();
        if (!level.hasChunkAt(pos) || !level.isInWorldBounds(pos) || !LimboProtection.allowed(level,pos,owner)) return false;
        Growth existing=blocks.get(pos.asLong());
        if (!level.getBlockState(pos).isAir() && !(existing!=null && existing.owner.equals(owner.getUUID()) && magical(level.getBlockState(pos)))) return false;
        boolean placed;
        LimboProtection.push(owner);
        try { placed=level.setBlock(pos,state,2); } finally { LimboProtection.pop(); }
        if (placed || existing!=null) { blocks.put(pos.asLong(),new Growth(owner.getUUID(),level.getGameTime()+duration));setDirty();return true; }
        return false;
    }
    public void release(ServerLevel level, UUID owner) {
        blocks.replaceAll((pos,g)->g.owner.equals(owner)?new Growth(owner,level.getGameTime()):g);setDirty();
    }
    @SubscribeEvent public static void tick(TickEvent.LevelTickEvent event) {
        if(event.phase!=TickEvent.Phase.END || !(event.level instanceof ServerLevel level))return;
        LivingGrowthData data=get(level);int budget=800;
        var iterator=data.blocks.entrySet().iterator();
        while(iterator.hasNext() && budget>0){
            var e=iterator.next();if(e.getValue().until>level.getGameTime())continue;
            BlockPos pos=BlockPos.of(e.getKey());if(!level.hasChunkAt(pos))continue;
            budget--;
            if(magical(level.getBlockState(pos))) LimboProtection.internal(()->level.setBlock(pos,Blocks.AIR.defaultBlockState(),2));
            iterator.remove();data.setDirty();
        }
    }
}
