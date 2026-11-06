package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.client.AncestralTreeScreen;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Opt-in dev-only visual fixture; no test energy or camera automation ships in the mod jar. */
@Mod.EventBusSubscriber(modid=Rangi.MOD_ID,value=Dist.CLIENT)
public final class GerminationVisualProbe {
    private static boolean loading,queued;
    private static volatile boolean ready;
    private static volatile ColossalTrees.Tree tree;
    private static int stage,age,settled;
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END||!Boolean.getBoolean("rangi.germination.preview"))return;
        Minecraft mc=Minecraft.getInstance();mc.options.pauseOnLostFocus=false;
        if(mc.screen instanceof TitleScreen&&!loading){loading=true;mc.createWorldOpenFlows().loadLevel(mc.screen,"ancestral-preview");return;}
        if(mc.player==null||mc.getSingleplayerServer()==null)return;
        if(!queued&&mc.screen==null){queued=true;mc.options.hideGui=true;mc.options.renderDistance().set(16);mc.getSingleplayerServer().execute(()->setup(mc));return;}
        if(!ready)return;age++;
        if(stage==0){
            if(age%100==0)Rangi.LOGGER.info("Ancestral preview: phase {}, radius {}, progress {}/{}, seed {}, nutrition {}",tree.phase,tree.radius,tree.cursor,tree.total(),tree.seed,tree.fuel);
            if(tree.mature()&&++settled>=100){
                stage=1;age=0;capture(mc,"ancestral-evolving-tree.png");
                mc.getSingleplayerServer().execute(()->{
                    tree.growthPaused=true;tree.terrainEnabled=false;tree.creaturesEnabled=false;tree.regeneration=false;
                    var p=mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
                    p.teleportTo(p.serverLevel(),tree.base.getX(),tree.base.getY()+10,tree.base.getZ()-18,0,0);
                    AncestralManagement.send(p,tree,true);
                });
            }
        }else if(stage==1&&mc.screen instanceof AncestralTreeScreen&&age>60){
            capture(mc,"ancestral-controls.png");stage=2;age=0;
        }else if(stage==2&&age==30){
            if(mc.screen instanceof AncestralTreeScreen screen)screen.onClose();
            mc.getSingleplayerServer().execute(()->chamber(mc));
        }else if(stage==2&&age==110){capture(mc,"ancestral-seed-guardians.png");stage=3;age=0;}
        else if(stage==3&&age>80)mc.stop();
    }
    private static void capture(Minecraft mc,String name){Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),c->Rangi.LOGGER.info("Ancestral preview: {}",c.getString()));}
    private static void setup(Minecraft mc){
        var server=mc.getSingleplayerServer();var level=server.overworld();var p=server.getPlayerList().getPlayers().get(0);
        p.setGameMode(GameType.CREATIVE);p.getAbilities().flying=true;p.onUpdateAbilities();p.setNoGravity(true);
        level.setDayTime(6000);level.setWeatherParameters(0,100000,false,false);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,server);
        int x=-16384,z=-16384;
        for(int dx=-4;dx<=4;dx++)for(int dz=-4;dz<=4;dz++){level.getChunk((x>>4)+dx,(z>>4)+dz);level.setChunkForced((x>>4)+dx,(z>>4)+dz,true);}
        BlockPos top=level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,new BlockPos(x,0,z));
        BlockPos ground=top.below();
        while(ground.getY()>level.getMinBuildHeight()+48&&!level.getBlockState(ground).is(net.minecraft.tags.BlockTags.DIRT)&&!level.getBlockState(ground).is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD))ground=ground.below();
        level.setBlock(ground,Blocks.GRASS_BLOCK.defaultBlockState(),2);
        for(int y=1;y<=5;y++)level.setBlock(ground.above(y),Blocks.AIR.defaultBlockState(),2);
        ColossalTrees.get(level).trees.clear();
        p.teleportTo(level,x,ground.getY()+80,z-150,0,0);
        if(!AncestralEcology.plant(p,ground))throw new IllegalStateException("Visual fixture seed failed");
        tree=ColossalTrees.get(level).trees.get(0);ready=true;
    }
    private static void chamber(Minecraft mc){
        var server=mc.getSingleplayerServer();var level=server.overworld();var p=server.getPlayerList().getPlayers().get(0);BlockPos core=tree.seed;
        for(BlockPos pos:BlockPos.betweenClosed(core.offset(-9,-1,-9),core.offset(9,8,9))){
            if(pos.equals(core))continue;boolean shell=pos.getY()==core.getY()-1||Math.abs(pos.getX()-core.getX())==9||Math.abs(pos.getZ()-core.getZ())==9;
            level.setBlock(pos,shell?ModFlora.ANCESTRAL_ROOT.get().defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        }
        for(int side:new int[]{-1,1})level.setBlock(core.offset(side*7,4,7),Blocks.SHROOMLIGHT.defaultBlockState(),2);
        p.setGameMode(GameType.SPECTATOR);p.teleportTo(level,core.getX()+7,core.getY()+3,core.getZ()-7,45,12);
    }
}
