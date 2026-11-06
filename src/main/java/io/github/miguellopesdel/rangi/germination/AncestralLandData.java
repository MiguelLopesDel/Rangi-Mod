package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

/** Tracks authorship from installation onward; explicit areas protect historical natural-material builds. */
@Mod.EventBusSubscriber(modid=Rangi.MOD_ID)
public final class AncestralLandData extends SavedData {
    private final Map<Long,UUID> placed=new HashMap<>();
    private final Map<Long,UUID> generated=new HashMap<>();
    private record Area(UUID owner,BlockPos min,BlockPos max) {
        boolean contains(BlockPos p){return p.getX()>=min.getX()&&p.getX()<=max.getX()&&p.getY()>=min.getY()&&p.getY()<=max.getY()&&p.getZ()>=min.getZ()&&p.getZ()<=max.getZ();}
    }
    private final List<Area> areas=new ArrayList<>();
    public static AncestralLandData get(ServerLevel level){return level.getDataStorage().computeIfAbsent(AncestralLandData::load,AncestralLandData::new,"rangi_ancestral_land");}
    public static AncestralLandData load(CompoundTag tag){
        var data=new AncestralLandData();
        for(Tag v:tag.getList("placed",10)){CompoundTag t=(CompoundTag)v;data.placed.put(t.getLong("pos"),t.getUUID("owner"));}
        for(Tag v:tag.getList("generated",10)){CompoundTag t=(CompoundTag)v;data.generated.put(t.getLong("pos"),t.getUUID("owner"));}
        for(Tag v:tag.getList("areas",10)){CompoundTag t=(CompoundTag)v;data.areas.add(new Area(t.getUUID("owner"),BlockPos.of(t.getLong("min")),BlockPos.of(t.getLong("max"))));}
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag){
        ListTag blocks=new ListTag();placed.forEach((pos,owner)->{CompoundTag t=new CompoundTag();t.putLong("pos",pos);t.putUUID("owner",owner);blocks.add(t);});tag.put("placed",blocks);
        ListTag grown=new ListTag();generated.forEach((pos,owner)->{CompoundTag t=new CompoundTag();t.putLong("pos",pos);t.putUUID("owner",owner);grown.add(t);});tag.put("generated",grown);
        ListTag regions=new ListTag();for(Area a:areas){CompoundTag t=new CompoundTag();t.putUUID("owner",a.owner);t.putLong("min",a.min.asLong());t.putLong("max",a.max.asLong());regions.add(t);}tag.put("areas",regions);return tag;
    }
    public void generated(BlockPos pos,UUID owner){if(!owner.equals(generated.put(pos.asLong(),owner)))setDirty();}
    public UUID author(BlockPos pos){return placed.getOrDefault(pos.asLong(),generated.get(pos.asLong()));}
    public void record(BlockPos pos,UUID owner){placed.put(pos.asLong(),owner);setDirty();}
    public long[] ownedNear(UUID owner,BlockPos center){return java.util.stream.Stream.concat(placed.entrySet().stream(),generated.entrySet().stream()).filter(e->e.getValue().equals(owner)&&BlockPos.of(e.getKey()).distSqr(center)<12*12).mapToLong(Map.Entry::getKey).distinct().limit(8192).toArray();}
    public UUID builder(BlockPos pos){return placed.get(pos.asLong());}
    public boolean protectedAt(BlockPos pos){
        if(placed.containsKey(pos.asLong()))return true;
        for(Area area:areas)if(area.contains(pos))return true;
        return false;
    }
    public boolean protect(UUID owner,BlockPos a,BlockPos b){
        BlockPos min=new BlockPos(Math.min(a.getX(),b.getX()),Math.min(a.getY(),b.getY()),Math.min(a.getZ(),b.getZ()));
        BlockPos max=new BlockPos(Math.max(a.getX(),b.getX()),Math.max(a.getY(),b.getY()),Math.max(a.getZ(),b.getZ()));
        if(areas.removeIf(area->area.owner.equals(owner)&&area.min.equals(min)&&area.max.equals(max))){setDirty();return false;}
        areas.add(new Area(owner,min,max));setDirty();return true;
    }
    public static boolean natural(BlockState s){
        if(s.hasBlockEntity()||s.is(Blocks.BEDROCK)||s.is(Blocks.BARRIER)||s.is(Blocks.END_PORTAL_FRAME))return false;
        if(s.isAir())return false;
        if(s.is(BlockTags.LOGS)||s.is(BlockTags.LEAVES)||s.is(BlockTags.DIRT)||s.is(BlockTags.BASE_STONE_OVERWORLD)||s.is(BlockTags.BASE_STONE_NETHER)
                ||s.is(BlockTags.SAND)||s.is(BlockTags.TERRACOTTA)||s.is(BlockTags.SAPLINGS)||s.is(BlockTags.FLOWERS)||s.is(BlockTags.CROPS)
                ||s.is(BlockTags.NYLIUM)||s.is(BlockTags.ICE)||s.is(BlockTags.COAL_ORES)||s.is(BlockTags.IRON_ORES)||s.is(BlockTags.COPPER_ORES)
                ||s.is(BlockTags.GOLD_ORES)||s.is(BlockTags.REDSTONE_ORES)||s.is(BlockTags.LAPIS_ORES)||s.is(BlockTags.DIAMOND_ORES)||s.is(BlockTags.EMERALD_ORES))return true;
        return s.is(Blocks.WATER)||s.is(Blocks.LAVA)||s.is(Blocks.GRAVEL)||s.is(Blocks.CLAY)||s.is(Blocks.END_STONE)||s.is(Blocks.MOSS_BLOCK)
                ||s.is(Blocks.MYCELIUM)||s.is(Blocks.MUD)||s.is(Blocks.SNOW)||s.is(Blocks.SNOW_BLOCK)||s.is(Blocks.OBSIDIAN)
                ||s.is(Blocks.CRYING_OBSIDIAN)||s.is(Blocks.NETHER_QUARTZ_ORE)||s.is(Blocks.ANCIENT_DEBRIS)||s.is(Blocks.GRASS)||s.is(Blocks.TALL_GRASS)
                ||s.getBlock() instanceof BushBlock;
    }
    /** Preserve nearby historical crafted blocks before the substrate below them can be eaten. */
    public boolean safeToConsume(ServerLevel level,BlockPos pos){
        if(protectedAt(pos)||!natural(level.getBlockState(pos)))return false;
        for(BlockPos near:BlockPos.betweenClosed(pos.offset(-2,-1,-2),pos.offset(2,3,2))){
            BlockState state=level.getBlockState(near);
            if(state.hasBlockEntity()||!state.isAir()&&!natural(state)&&!LivingGrowthData.magical(state)
                    &&!AncestralBlocks.ancestral(state))return false;
        }
        return true;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void broken(BlockEvent.BreakEvent event){
        if(event.getLevel() instanceof ServerLevel level){var data=get(level);data.placed.remove(event.getPos().asLong());data.generated.remove(event.getPos().asLong());data.setDirty();}
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void place(BlockEvent.EntityPlaceEvent event){
        if(!(event.getLevel() instanceof ServerLevel level)||!(event.getEntity() instanceof ServerPlayer player))return;
        AncestralLandData data=get(level);data.record(event.getPos(),player.getUUID());
        if(event instanceof BlockEvent.EntityMultiPlaceEvent multi)for(var block:multi.getReplacedBlockSnapshots())data.record(block.getPos(),player.getUUID());
    }
}
