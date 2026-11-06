package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.authority.BodyDivision;
import io.github.miguellopesdel.rangi.authority.Division;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.ArrayList;
import java.util.List;

/** Opt-in visual fixture, compiled into dev runs only and never shipped in the mod jar. */
@Mod.EventBusSubscriber(modid=Rangi.MOD_ID,value=Dist.CLIENT)
public final class DivisionVisualProbe {
    private static boolean loading,queued;
    private static volatile boolean ready;
    private static int age;
    private static int revision;
    private static final List<LivingEntity> targets=new ArrayList<>();
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END||!Boolean.getBoolean("rangi.division.preview"))return;
        Minecraft mc=Minecraft.getInstance();
        mc.options.pauseOnLostFocus=false;
        if(revision==0){
            revision=1;age=0;queued=false;ready=false;
            try { var cache=ClientBodyDivision.class.getDeclaredField("BINDINGS");cache.setAccessible(true);((java.util.Map<?,?>)cache.get(null)).clear(); }
            catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
        }
        if(mc.screen instanceof TitleScreen&&!loading){loading=true;mc.createWorldOpenFlows().loadLevel(mc.screen,"division-preview");return;}
        if(mc.player==null||mc.getSingleplayerServer()==null||mc.screen!=null)return;
        if(!queued){queued=true;mc.options.hideGui=true;mc.getSingleplayerServer().execute(()->setup(mc));return;}
        if(!ready)return;age++;
        if(age==60){if(targets.stream().anyMatch(t->mc.level.getEntity(t.getId())==null)){age=59;return;}capture(mc,"01-whole.png");}
        if(age==80)mc.getSingleplayerServer().execute(()->targets.forEach(t->Division.split(t,1200)));
        if(age==130){if(targets.stream().anyMatch(t->{var e=mc.level.getEntity(t.getId());return e==null||ClientBodyDivision.apart(e,0)<.99F;})){age=129;return;}capture(mc,"02-divided.png");}
        if(age==160)mc.getSingleplayerServer().execute(()->{
            ServerPlayer player=mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
            targets.forEach(t->BodyDivision.reunite(player,t));
        });
        if(age==190){if(targets.stream().anyMatch(t->{var e=mc.level.getEntity(t.getId());return e!=null&&ClientBodyDivision.frozen(e);})){age=189;return;}capture(mc,"03-reunited.png");}
    }
    private static void capture(Minecraft mc,String name){Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),c->Rangi.LOGGER.info("Division visual probe: {}",c.getString()));}
    private static void setup(Minecraft mc){
        targets.forEach(LivingEntity::discard);targets.clear();
        var server=mc.getSingleplayerServer();var level=server.overworld();ServerPlayer p=server.getPlayerList().getPlayers().get(0);
        for(var entity:level.getEntitiesOfClass(LivingEntity.class,new net.minecraft.world.phys.AABB(-4112,61,-4112,-4078,74,-4078)))if(!(entity instanceof ServerPlayer))entity.discard();
        p.setGameMode(GameType.CREATIVE);level.setDayTime(6000);level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,server);
        for(BlockPos pos:BlockPos.betweenClosed(-4110,62,-4110,-4080,71,-4080))level.setBlock(pos,pos.getY()==62?Blocks.WHITE_CONCRETE.defaultBlockState():Blocks.AIR.defaultBlockState(),2|16);
        for(BlockPos pos:BlockPos.betweenClosed(-4110,63,-4090,-4080,68,-4090))level.setBlock(pos,Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState(),2|16);
        EntityType<?>[] types={EntityType.ZOMBIE,EntityType.SHEEP,EntityType.CREEPER};
        for(int i=0;i<3;i++){
            LivingEntity e=(LivingEntity)types[i].create(level);if(e==null)continue;
            e.moveTo(-4096+(i-1)*3,63,-4095,180,0);e.setYBodyRot(180);e.setYHeadRot(180);e.setNoGravity(true);
            if(e instanceof Mob mob){mob.setNoAi(true);mob.setPersistenceRequired();}
            if(i==0){e.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));e.setItemSlot(EquipmentSlot.CHEST,new ItemStack(Items.IRON_CHESTPLATE));e.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.IRON_SWORD));}
            level.addFreshEntity(e);targets.add(e);
        }
        p.teleportTo(level,-4096,63,-4102,0,5);p.setNoGravity(true);p.getAbilities().flying=true;p.onUpdateAbilities();ready=true;
    }
}
