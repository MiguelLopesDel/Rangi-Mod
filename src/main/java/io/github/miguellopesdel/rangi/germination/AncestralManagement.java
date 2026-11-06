package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.*;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import java.util.*;

@Mod.EventBusSubscriber(modid=Rangi.MOD_ID)
public final class AncestralManagement {
    public static final Item[] WOOD_TYPES={Items.OAK_LOG,Items.SPRUCE_LOG,Items.BIRCH_LOG,Items.JUNGLE_LOG,Items.ACACIA_LOG,Items.DARK_OAK_LOG,Items.MANGROVE_LOG,Items.CHERRY_LOG,Items.CRIMSON_STEM,Items.WARPED_STEM,Items.BAMBOO_BLOCK};
    public static java.util.List<Item> woodTypes(){
        var list=new java.util.ArrayList<Item>();
        for(Item item:net.minecraftforge.registries.ForgeRegistries.ITEMS)if(item instanceof BlockItem block&&item!=ModFlora.ANCESTRAL_WOOD_ITEM.get()){
            var state=block.getBlock().defaultBlockState();
            if(state.is(net.minecraft.tags.BlockTags.LOGS)||state.is(net.minecraft.tags.BlockTags.PLANKS)||item==Items.BAMBOO_BLOCK)list.add(item);
        }
        list.sort(java.util.Comparator.comparing(i->String.valueOf(net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(i))));
        return list.isEmpty()?java.util.List.of(WOOD_TYPES):java.util.List.copyOf(list);
    }
    public static void send(ServerPlayer player,ColossalTrees.Tree t,boolean open){
        if(open)player.getPersistentData().putUUID("rangi:ancestral_panel",t.id);
        CompoundTag tag=new CompoundTag();tag.putUUID("id",t.id);tag.putInt("diameter",t.radius*2);tag.putInt("tier",AncestralEcology.tier(t));tag.putLong("biomass",t.biomass);tag.putLong("offense",t.offensive);
        tag.putDouble("life",t.life);tag.putDouble("maxLife",AncestralEcology.maxLife(t));tag.putDouble("seedLife",t.seedLife);tag.putDouble("maxSeedLife",AncestralEcology.maxSeedLife(t));
        tag.putLong("seed",t.seed.asLong());tag.putLong("entities",t.entitiesEaten);tag.putLong("blocks",t.blocksEaten);tag.putInt("fuel",t.fuel);
        tag.putInt("growth",(int)(100L*t.cursor/Math.max(1,t.total())));tag.putInt("fruit",t.apples+t.fruit+t.nectar);tag.putInt("potency",AncestralEcology.potency(t));
        tag.putBoolean("growthPaused",t.growthPaused);tag.putBoolean("terrain",t.terrainEnabled);tag.putBoolean("creatures",t.creaturesEnabled);tag.putBoolean("regeneration",t.regeneration);tag.putBoolean("redirect",t.redirect);tag.putBoolean("illuminate",t.illuminate);
        tag.put("mind",t.mind.copy());tag.putInt("roomCapacity",AncestralHabitat.CAPACITY);
        tag.putInt("knowledge",t.knowledge.getAllKeys().size());tag.putInt("merges",t.merges);tag.putBoolean("dead",t.dead);
        if(player.connection==null)return;
        ownership(player,tag);RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(()->player),new AncestralStatePacket(tag,open));
    }
    static void ownership(ServerPlayer player,CompoundTag tag){
        ListTag list=new ListTag();for(var tree:ColossalTrees.get(player.serverLevel()).trees){
            CompoundTag t=new CompoundTag();t.putUUID("owner",tree.owner);t.putLong("base",tree.base.asLong());t.putLong("seed",tree.seed.asLong());t.putInt("radius",tree.reach()+24);t.putInt("height",tree.height);t.putBoolean("dead",tree.dead);t.putDouble("armor",1+Math.min(3,AncestralConsciousness.reserve(tree,"minerals")/20000.0));
            var scars=tree.mind.getCompound("scars");var keys=new java.util.ArrayList<>(scars.getAllKeys());
            long[] sections=new long[keys.size()];int[] hits=new int[keys.size()];for(int i=0;i<keys.size();i++){sections[i]=Long.parseLong(keys.get(i));hits[i]=scars.getCompound(keys.get(i)).getInt("hits");}t.putLongArray("scarSections",sections);t.putIntArray("scarHits",hits);list.add(t);
        }tag.put("ownership",list);tag.putString("dimension",player.level().dimension().location().toString());
        tag.putLongArray("placed",AncestralLandData.get(player.serverLevel()).ownedNear(player.getUUID(),player.blockPosition()));
    }
    public static boolean action(ServerPlayer player,UUID id,int action,int value){
        var data=ColossalTrees.get(player.serverLevel());var t=data.byId(id);
        if(t==null||t.dead||!t.owner.equals(player.getUUID())||t.base.distSqr(player.blockPosition())>Math.pow(t.reach()+128,2))return false;
        switch(action){
            case 0->t.growthPaused=!t.growthPaused;
            case 1->t.terrainEnabled=!t.terrainEnabled;
            case 2->t.creaturesEnabled=!t.creaturesEnabled;
            case 3->t.regeneration=!t.regeneration;
            case 4->t.redirect=!t.redirect;
            case 5->harvest(player,t);
            case 6->{if(!convert(player,value))return false;}
            case 7->{player.getPersistentData().remove("rangi:ancestral_panel");return true;}
            case 8->AncestralEcology.illuminate(player.serverLevel(),t,!t.illuminate);
            case 9->{t.cursor=0;t.reshaping=true;t.entryRise=-1;t.accessCursor=0;}
            case 10->{
                AncestralInterior.initialize(player.serverLevel(),t);t.entryMarkerUntil=player.serverLevel().getGameTime()+600;
                var entry=AncestralInterior.entry(t);
                player.displayClientMessage(Component.translatable("rangi.ancestral.entry_position",entry.getX(),entry.getY(),entry.getZ()),false);
            }
            case 11->{if(!AncestralHabitat.request(player,t))return false;}
            default->{return false;}
        }
        data.setDirty();send(player,t,false);return true;
    }
    public static boolean convert(ServerPlayer player,int type){
        var types=woodTypes();if(type<0||type>=types.size())return false;
        for(int slot=0;slot<player.getInventory().getContainerSize();slot++){
            ItemStack stack=player.getInventory().getItem(slot);if(!stack.is(ModFlora.ANCESTRAL_WOOD_ITEM.get()))continue;
            stack.shrink(1);give(player,new ItemStack(types.get(type)),1000);player.getInventory().setChanged();return true;
        }return false;
    }
    public static void harvest(ServerPlayer player,ColossalTrees.Tree t){
        giveFruit(player,t,Items.ENCHANTED_GOLDEN_APPLE,t.apples);giveFruit(player,t,ModFlora.PRIMORDIAL_FRUIT.get(),t.fruit);giveFruit(player,t,ModFlora.WORLD_NECTAR.get(),t.nectar);
        t.apples=t.fruit=t.nectar=0;AncestralEcology.fruits(player.serverLevel(),t);
    }
    private static void giveFruit(ServerPlayer p,ColossalTrees.Tree tree,Item item,int amount){
        ItemStack stack=new ItemStack(item);stack.getOrCreateTag().putInt("rangi:ancestral_potency",AncestralEcology.potency(tree));stack.getOrCreateTag().putUUID("rangi:ancestral_tree",tree.id);give(p,stack,amount);
    }
    private static void give(ServerPlayer p,ItemStack template,int amount){
        while(amount>0){int count=Math.min(template.getMaxStackSize(),amount);ItemStack stack=template.copy();stack.setCount(count);if(!p.getInventory().add(stack))p.drop(stack,false);amount-=count;}
    }
    public static void protect(ServerPlayer p,BlockPos pos){
        CompoundTag tag=p.getPersistentData().getCompound("rangi:ancestral_protect");String dim=p.level().dimension().location().toString();
        if(!tag.contains("pos")||!tag.getString("dimension").equals(dim)){
            tag=new CompoundTag();tag.putLong("pos",pos.asLong());tag.putString("dimension",dim);p.getPersistentData().put("rangi:ancestral_protect",tag);
            p.displayClientMessage(Component.translatable("rangi.ancestral.protect_first"),true);return;
        }
        BlockPos first=BlockPos.of(tag.getLong("pos"));boolean protectedNow=AncestralLandData.get(p.serverLevel()).protect(p.getUUID(),first,pos);p.getPersistentData().remove("rangi:ancestral_protect");
        p.displayClientMessage(Component.translatable(protectedNow?"rangi.ancestral.protected":"rangi.ancestral.unprotected"),true);
    }
    @SubscribeEvent public static void playerTick(TickEvent.PlayerTickEvent event){
        if(event.phase!=TickEvent.Phase.END||!(event.player instanceof ServerPlayer player)||player.tickCount%20!=0)return;
        if(player.getPersistentData().hasUUID("rangi:ancestral_panel")){
            var t=ColossalTrees.get(player.serverLevel()).byId(player.getPersistentData().getUUID("rangi:ancestral_panel"));
            if(t!=null&&!t.dead&&t.owner.equals(player.getUUID())&&t.base.distSqr(player.blockPosition())<Math.pow(t.reach()+128,2)){send(player,t,false);return;}
            player.getPersistentData().remove("rangi:ancestral_panel");
        }
        CompoundTag tag=new CompoundTag();ownership(player,tag);
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(()->player),new AncestralStatePacket(tag,false));
    }
}
