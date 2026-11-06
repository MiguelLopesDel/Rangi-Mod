package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.authority.Germination;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.entity.living.*;
import net.minecraftforge.event.level.*;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

/** Persistent organism lifecycle. World mutations are loaded-only, bounded and ownership-aware. */
@Mod.EventBusSubscriber(modid=Rangi.MOD_ID)
public final class AncestralEcology {
    public static final long POINT_LIMIT=1_000_000_000_000L;
    public static int tier(ColossalTrees.Tree t){return Math.min(30,1+(int)(Math.log1p(AncestralDevelopment.lifePower(t))/Math.log(2)));}
    public static double maxLife(ColossalTrees.Tree t){return Math.min(1e12,500*Math.pow(1+AncestralDevelopment.lifePower(t),1.6));}
    public static double maxSeedLife(ColossalTrees.Tree t){return maxLife(t)*.4;}
    public static float damage(ColossalTrees.Tree t){return (float)Math.min(1e9,6*Math.pow(1+AncestralDevelopment.attackPower(t),1.35));}
    public static int desiredRadius(ColossalTrees.Tree t){
        double resource=Math.min(1,t.biomass/4_000_000.0);
        double areaBonus=Math.sqrt(Math.max(1,t.merges))*40;
        return Math.min(110,Math.max(40,(int)Math.round(areaBonus+70*Math.pow(resource,.65))));
    }
    public static int potency(ColossalTrees.Tree t){return Math.min(30,tier(t));}
    public static void gain(ColossalTrees.Tree t,long biomass,long offense){
        t.biomass=Math.min(POINT_LIMIT,t.biomass+Math.min(POINT_LIMIT,Math.max(0,biomass)));t.offensive=Math.min(POINT_LIMIT,t.offensive+Math.min(POINT_LIMIT,Math.max(0,offense)));
        t.fuel=(int)Math.min(2_000_000L,t.fuel+Math.max(0,biomass));
    }
    public static ColossalTrees.Tree owned(ServerPlayer p,BlockPos near){
        return ColossalTrees.get(p.serverLevel()).trees.stream().filter(t->!t.dead&&t.owner.equals(p.getUUID()))
                .min(Comparator.comparingDouble(t->t.base.distSqr(near))).filter(t->t.base.distSqr(near)<(t.reach()+128.0)*(t.reach()+128.0)).orElse(null);
    }
    public static boolean plant(ServerPlayer owner,BlockPos touched){
        ServerLevel level=owner.serverLevel();BlockPos ground=touched;
        if(!Germination.organic(level.getBlockState(ground))&&!AncestralLandData.natural(level.getBlockState(ground)))return false;
        for(int i=0;i<96&&ground.getY()>level.getMinBuildHeight()+1;i++){
            BlockState s=level.getBlockState(ground);if(s.is(BlockTags.DIRT)||s.is(BlockTags.BASE_STONE_OVERWORLD)||s.is(Blocks.MOSS_BLOCK)||s.is(BlockTags.NYLIUM))break;
            if(!s.isAir()&&!Germination.organic(s))break;ground=ground.below();
        }
        BlockPos base=ground.above();int height=Math.min(144,level.getMaxBuildHeight()-base.getY()-1);
        if(height<80){owner.displayClientMessage(Component.translatable("rangi.message.germination_ceiling"),true);return false;}
        var land=AncestralLandData.get(level);
        if(land.protectedAt(base)||!LimboProtection.allowed(level,base,owner)||!replaceable(level,base))return false;
        ColossalTrees data=ColossalTrees.get(level);
        ColossalTrees.Tree merge=data.trees.stream().filter(t->t.evolving&&!t.dead&&t.owner.equals(owner.getUUID())&&t.base.distSqr(base)<256*256)
                .min(Comparator.comparingDouble(t->t.base.distSqr(base))).orElse(null);
        if(merge!=null&&merge.grafts.size()>=32)return false;
        var permit=AncestralPlanting.permit(owner);if(permit==null)return false;
        if(merge!=null){
            if(!write(level,base,ModFlora.ANCESTRAL_HEART.get().defaultBlockState(),owner))return false;
            CompoundTag graft=new CompoundTag();graft.putLong("seed",base.asLong());graft.putInt("goalY",Math.max(level.getMinBuildHeight()+6,base.getY()-40));merge.grafts.add(graft);permit.commit(owner);
            AncestralManagement.send(owner,merge,false);owner.displayClientMessage(Component.translatable("rangi.ancestral.grafting"),true);data.setDirty();return true;
        }
        if(!write(level,base,ModFlora.ANCESTRAL_HEART.get().defaultBlockState(),owner))return false;
        var tree=new ColossalTrees.Tree(owner.getUUID(),base,height,40);tree.evolving=true;tree.seed=base;
        tree.seedGoal=base.below(Math.min(40,base.getY()-level.getMinBuildHeight()-6));tree.fuel=4000;tree.scan=ColossalTrees.COLUMNS;
        tree.floor=tree.seedGoal.getY()-2;tree.height=tallest(level,tree);
        data.trees.add(tree);permit.commit(owner);data.setDirty();AncestralManagement.send(owner,tree,false);owner.displayClientMessage(Component.translatable("rangi.ancestral.planted"),true);return true;
    }
    // ------------------------------------------------------------------ keeping the game smooth
    /**
     * Everything the trees change in one tick goes into one batch (written straight into chunk
     * sections, one packet per section), and all their work in a tick shares a time budget.
     */
    private static io.github.miguellopesdel.rangi.launch.TerrainBatch batch;
    private static long deadline;
    /** Milliseconds a tick may spend on trees: less when the server is already behind. */
    static void beginTick(ServerLevel level){
        double mspt=level.getServer().getAverageTickTime();
        long budget=mspt>45?500_000L:mspt>35?1_500_000L:4_000_000L;
        deadline=System.nanoTime()+budget;batch=new io.github.miguellopesdel.rangi.launch.TerrainBatch(level);
    }
    static void endTick(){if(batch!=null){var b=batch;batch=null;b.close();}}
    /** Whether this tick's time for trees is used up (checked every few steps of a loop). */
    static boolean late(int step){return (step&15)==0&&batch!=null&&System.nanoTime()>deadline;}
    /** Sets a block through the tick's batch when there is one, else through the level. */
    static boolean put(ServerLevel level,BlockPos pos,BlockState state){
        return AncestralLife.organismWrite(()->batch!=null?batch.set(pos,state):level.setBlock(pos,state,2));
    }
    /** An ancestral tree rises from its seed's depth as high as the world lets it. */
    static int tallest(ServerLevel level,ColossalTrees.Tree t){return Math.max(80,level.getMaxBuildHeight()-t.floor()-4);}
    static boolean write(ServerLevel level,BlockPos pos,BlockState state,ServerPlayer owner){
        if(!level.hasChunkAt(pos)||!level.isInWorldBounds(pos)||!LimboProtection.allowed(level,pos,owner))return false;
        if(owner!=null)LimboProtection.push(owner);
        try{
            boolean placed=put(level,pos,state);
            if(placed&&AncestralBlocks.ancestral(state)&&!state.is(ModFlora.ANCESTRAL_LEAVES.get())){
                // A living tree's body is known by its territory; only blocks outside one are recorded
                var tree=ColossalTrees.get(level).at(pos);
                UUID author=owner!=null?owner.getUUID():tree==null?null:tree.owner;
                if(author!=null&&(tree==null||!tree.owner.equals(author)))AncestralLandData.get(level).generated(pos,author);
            }
            return placed;
        }finally{if(owner!=null)LimboProtection.pop();}
    }
    static boolean replaceable(ServerLevel level,BlockPos pos){BlockState state=level.getBlockState(pos);return state.isAir()||state.canBeReplaced()||state.is(BlockTags.LEAVES);}
    public static void read(ColossalTrees.Tree t,CompoundTag n){
        if(!n.getBoolean("organism")){
            if(n.getInt("tree_format")>=2)return;
            // Older planted trees acquire a buried heart and are rebuilt with ancestral materials.
            t.evolving=true;t.seed=t.base;t.seedGoal=t.base.below(40);t.cursor=0;t.biomass=Math.max(0,t.fuel);
            t.life=maxLife(t);t.seedLife=maxSeedLife(t);return;
        }
        t.evolving=true;if(n.hasUUID("organismId"))t.id=n.getUUID("organismId");
        t.seed=BlockPos.of(n.getLong("seed"));t.seedGoal=BlockPos.of(n.getLong("seedGoal"));t.phase=n.getInt("phase");
        t.biomass=n.getLong("biomass");t.offensive=n.getLong("offensive");t.blocksEaten=n.getLong("blocksEaten");t.entitiesEaten=n.getLong("entitiesEaten");
        t.life=n.getDouble("life");t.seedLife=n.getDouble("seedLife");t.growthPaused=n.getBoolean("growthPaused");
        t.terrainEnabled=n.getBoolean("terrainEnabled");t.creaturesEnabled=n.getBoolean("creaturesEnabled");t.regeneration=n.getBoolean("regeneration");t.redirect=n.getBoolean("redirect");t.dead=n.getBoolean("dead");
        t.soilCursor=n.getInt("soilCursor");t.rootCursor=n.getInt("rootCursor");t.decayCursor=n.getInt("decayCursor");t.merges=Math.max(1,n.getInt("merges"));
        t.nextEvolution=n.getLong("nextEvolution");t.nextWave=n.getLong("nextWave");t.nextMove=n.getLong("nextMove");t.nextGuard=n.getLong("nextGuard");
        if(n.hasUUID("avatar"))t.avatar=n.getUUID("avatar");if(n.hasUUID("seedAvatar"))t.seedAvatar=n.getUUID("seedAvatar");if(n.hasUUID("threat"))t.threat=n.getUUID("threat");
        if(n.contains("waveOrigin"))t.waveOrigin=BlockPos.of(n.getLong("waveOrigin"));t.waveCursor=n.getInt("waveCursor");
        t.knowledge.merge(n.getCompound("knowledge"));for(Tag v:n.getList("recovery",10))t.recovery.add(((CompoundTag)v).copy());
        for(Tag v:n.getList("grafts",10))t.grafts.add(((CompoundTag)v).copy());
        t.illuminate=n.getBoolean("illuminate");t.lighting=n.getBoolean("lighting");t.lightCursor=n.getInt("lightCursor");t.reshaping=n.getBoolean("reshaping");
        for(long l:n.getLongArray("lights"))t.lights.add(l);
        for(long l:n.getLongArray("fruitClusters"))t.fruitClusters.add(l);
        t.mind.merge(n.getCompound("mind"));
        t.development=n.getDouble("development");t.developmentTicks=Math.floorMod(n.getInt("developmentTicks"),20);
        t.entryRise=n.contains("entryRise")?n.getInt("entryRise"):-1;t.accessCursor=n.getInt("accessCursor");
        t.nextBodyRepair=n.getLong("nextBodyRepair");
        for(Tag entry:n.getList("wounds",10)){var wound=(CompoundTag)entry;if(t.wounds.size()<4096)t.wounds.put(wound.getLong("section"),Math.max(0,Math.min(4095,wound.getInt("cursor"))));}
        if(!n.contains("development")){t.life=Math.min(t.life,maxLife(t));t.seedLife=Math.min(t.seedLife,maxSeedLife(t));}
        // Trees grown before the trunk took its radius are rebuilt to their new form in place
        if(n.contains("floor"))t.floor=n.getInt("floor");t.relicCursor=n.getLong("relicCursor");
        // Trees grown in an older form are rebuilt in place: from the seed's depth, solid, taller
        if(n.getInt("tree_format")<4){t.floor=Math.min(t.seed.getY(),t.seedGoal.getY())-2;t.height=0;t.cursor=0;t.reshaping=true;}
        else if(n.getInt("tree_format")<9){t.cursor=0;t.reshaping=true;} // rebuild older crowns in place, preserving all organism state
    }
    public static void write(ColossalTrees.Tree t,CompoundTag n){
        if(!t.evolving)return;n.putBoolean("organism",true);n.putUUID("organismId",t.id);n.putLong("seed",t.seed.asLong());n.putLong("seedGoal",t.seedGoal.asLong());n.putInt("phase",t.phase);
        n.put("mind",t.mind.copy());
        n.putInt("entryRise",t.entryRise);n.putInt("accessCursor",t.accessCursor);
        n.putDouble("development",t.development);n.putInt("developmentTicks",t.developmentTicks);n.putLong("nextBodyRepair",t.nextBodyRepair);
        ListTag wounds=new ListTag();t.wounds.forEach((section,cursor)->{CompoundTag wound=new CompoundTag();wound.putLong("section",section);wound.putInt("cursor",cursor);wounds.add(wound);});n.put("wounds",wounds);
        n.putLong("biomass",t.biomass);n.putLong("offensive",t.offensive);n.putLong("blocksEaten",t.blocksEaten);n.putLong("entitiesEaten",t.entitiesEaten);n.putDouble("life",t.life);n.putDouble("seedLife",t.seedLife);
        n.putBoolean("growthPaused",t.growthPaused);n.putBoolean("terrainEnabled",t.terrainEnabled);n.putBoolean("creaturesEnabled",t.creaturesEnabled);n.putBoolean("regeneration",t.regeneration);n.putBoolean("redirect",t.redirect);n.putBoolean("dead",t.dead);
        n.putInt("soilCursor",t.soilCursor);n.putInt("rootCursor",t.rootCursor);n.putInt("decayCursor",t.decayCursor);n.putInt("merges",t.merges);
        n.putLong("nextEvolution",t.nextEvolution);n.putLong("nextWave",t.nextWave);n.putLong("nextMove",t.nextMove);n.putLong("nextGuard",t.nextGuard);
        if(t.avatar!=null)n.putUUID("avatar",t.avatar);if(t.seedAvatar!=null)n.putUUID("seedAvatar",t.seedAvatar);if(t.threat!=null)n.putUUID("threat",t.threat);n.put("knowledge",t.knowledge.copy());
        if(t.waveOrigin!=null)n.putLong("waveOrigin",t.waveOrigin.asLong());n.putInt("waveCursor",t.waveCursor);
        ListTag list=new ListTag();for(CompoundTag r:t.recovery)list.add(r.copy());n.put("recovery",list);
        ListTag grafts=new ListTag();for(CompoundTag r:t.grafts)grafts.add(r.copy());n.put("grafts",grafts);
        n.putInt("floor",t.floor());n.putLong("relicCursor",t.relicCursor);
        n.putBoolean("illuminate",t.illuminate);n.putBoolean("lighting",t.lighting);n.putInt("lightCursor",t.lightCursor);n.putBoolean("reshaping",t.reshaping);
        n.putLongArray("lights",t.lights.stream().mapToLong(Long::longValue).toArray());
        n.putLongArray("fruitClusters",t.fruitClusters.stream().mapToLong(Long::longValue).toArray());
    }
    public static boolean consume(ServerLevel level,ColossalTrees.Tree t,BlockPos pos,ServerPlayer owner){return consume(level,t,pos,owner,false);}
    /**
     * Eats one block, turning it into a root. Only whole regions swallowed at once grow back
     * (regrow), later and richer in ore; what the roots take as they spread stays taken.
     */
    public static boolean consume(ServerLevel level,ColossalTrees.Tree t,BlockPos pos,ServerPlayer owner,boolean regrow){
        if(t.recovery.size()>=32768||!level.hasChunkAt(pos)||!level.isInWorldBounds(pos)||!LimboProtection.allowed(level,pos,owner))return false;
        if(owner!=null&&new AABB(pos).inflate(2).intersects(owner.getBoundingBox()))return false;
        var land=AncestralLandData.get(level);BlockState old=level.getBlockState(pos);
        if(relic(level,t,pos,old)){
            // what is left of an ancient tree: its wood feeds the new one, and is never given back
            long worth=old.is(ModFlora.ANCESTRAL_WOOD.get())?16_000:old.is(ModFlora.ANCESTRAL_ROOT.get())?4_000:200;
            boolean underground=pos.getY()<level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG,pos.getX(),pos.getZ())-1;
            if(!write(level,pos,underground?root(t):Blocks.AIR.defaultBlockState(),owner))return false;
            AncestralConsciousness.nourish(t,old);
        AncestralFlows.block(level,t,pos,old);t.blocksEaten++;gain(t,worth,worth/8);return true;
        }
        if(!land.safeToConsume(level,pos))return false;
        long points=points(old);
        if(!write(level,pos,root(t),owner))return false;
        AncestralConsciousness.nourish(t,old);
        AncestralFlows.block(level,t,pos,old);
        if(!regrow){t.blocksEaten++;gain(t,points,old.getFluidState().isEmpty()?0:2);return true;}
        CompoundTag restore=new CompoundTag();restore.putLong("pos",pos.asLong());restore.put("state",NbtUtils.writeBlockState(old));restore.putLong("due",level.getGameTime()+1200);restore.putInt("cost",(int)Math.max(1,points/10));
        t.recovery.add(restore);t.blocksEaten++;gain(t,points,old.getFluidState().isEmpty()?0:2);return true;
    }
    /**
     * Ancestral wood, roots or leaves that no living tree holds (an ancient tree's remains): never a
     * player's own placed blocks, and never a living tree's body, this one's included.
     */
    static boolean relic(ServerLevel level,ColossalTrees.Tree t,BlockPos pos,BlockState state){
        if(!state.is(ModFlora.ANCESTRAL_WOOD.get())&&!state.is(ModFlora.ANCESTRAL_ROOT.get())&&!state.is(ModFlora.ANCESTRAL_LEAVES.get()))return false;
        if(AncestralLandData.get(level).protectedAt(pos))return false;
        for(ColossalTrees.Tree living:ColossalTrees.get(level).trees)if(!living.dead&&claims(living,pos,state))return false;
        return true;
    }
    /** Whether a living tree's own form (or root mass) includes this block. */
    static boolean claims(ColossalTrees.Tree t,BlockPos pos,BlockState state){
        int x=pos.getX()-t.base.getX(),z=pos.getZ()-t.base.getZ();
        if(state.is(ModFlora.ANCESTRAL_ROOT.get()))
            return x*x+z*z<=Math.pow(t.radius+17,2)&&pos.getY()>=Math.min(t.floor(),t.base.getY()-48)-8&&pos.getY()<=t.base.getY()+16||pos.distSqr(t.seed)<=16*16;
        int y=pos.getY()-t.floor();
        if(!t.evolving)return Math.abs(x)<=t.reach()&&Math.abs(z)<=t.reach()&&y>=0&&y<t.height+(t.base.getY()-t.floor());
        return Math.abs(x)<=t.reach()&&Math.abs(z)<=t.reach()&&y>=0&&y<t.height&&ColossalTrees.shape(t,x,y,z)!=ColossalTrees.NONE;
    }
    /** A root of this tree, lit as its owner chose. */
    static BlockState root(ColossalTrees.Tree t){return AncestralBlocks.lit(ModFlora.ANCESTRAL_ROOT.get().defaultBlockState(),t.illuminate);}
    public static long points(BlockState state){
        if(state.is(BlockTags.DIAMOND_ORES)||state.is(Blocks.ANCIENT_DEBRIS))return 500;
        if(state.is(BlockTags.EMERALD_ORES)||state.is(BlockTags.GOLD_ORES))return 160;
        if(state.is(BlockTags.IRON_ORES)||state.is(BlockTags.COPPER_ORES)||state.is(BlockTags.REDSTONE_ORES)||state.is(BlockTags.LAPIS_ORES))return 60;
        if(state.is(Blocks.LAVA))return 80;if(state.is(Blocks.WATER))return 24;if(state.is(BlockTags.LOGS))return 16;if(state.is(BlockTags.LEAVES))return 2;return 6;
    }
    private static int soil(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner,int budget){
        int radius=t.radius+16,width=radius*2+1,depth=64,total=width*width*depth,spent=0;
        while(spent<budget&&!late(spent+1)){
            int index=(int)((long)(t.soilCursor++&Integer.MAX_VALUE)*7919%total);
            int x=index%width-radius,z=index/width%width-radius,y=index/(width*width)-48;
            if(x*x+z*z<=radius*radius)consume(level,t,t.base.offset(x,y,z),owner,false);
            spent++;
        }return spent;
    }
    private static int grow(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner,int budget){
        int used=0,checks=0,reach=t.reach();BlockPos origin=t.origin();int[] sections=t.sections();
        var land=AncestralLandData.get(level);
        // creatures in the way, looked up once a second rather than at every block
        if(t.occupants==null||level.getGameTime()%20==0){
            t.occupants=new ArrayList<>();
            for(LivingEntity e:level.getEntitiesOfClass(LivingEntity.class,new AABB(origin).inflate(reach,0,reach).expandTowards(0,t.height,0),LivingEntity::isAlive))t.occupants.add(e.getBoundingBox());
        }
        while(t.cursor<t.total()&&used<budget&&checks++<18000&&t.fuel>0&&!late(checks)){
            int cursor=t.cursor;BlockPos pos=t.step(cursor,sections);
            if(pos==null){t.cursor++;continue;}
            int kind=ColossalTrees.shape(t,pos.getX()-origin.getX(),pos.getY()-origin.getY(),pos.getZ()-origin.getZ());
            if(kind==ColossalTrees.NONE&&!t.reshaping){t.cursor++;continue;}
            if(!level.hasChunkAt(pos))break;t.cursor++;
            if(land.protectedAt(pos))continue;
            BlockState old=level.getBlockState(pos);
            if(old.is(ModFlora.ANCESTRAL_HEART.get()))continue; // the seed is never overgrown
            boolean body=old.is(ModFlora.ANCESTRAL_WOOD.get())||old.is(ModFlora.ANCESTRAL_LEAVES.get());
            boolean ownRoot=old.is(ModFlora.ANCESTRAL_ROOT.get())&&claims(t,pos,old);
            // any ground is soil to it: natural blocks in its way are absorbed (never a player's build)
            boolean soil=!old.isAir()&&!body&&!ownRoot&&AncestralLandData.natural(old);
            if(kind==ColossalTrees.NONE){
                // reshaping into a new form: the old body where the new one has none is taken back
                if(body&&ColossalTrees.get(level).at(pos)==t&&write(level,pos,Blocks.AIR.defaultBlockState(),owner))used++;
                continue;
            }
            if(kind==ColossalTrees.HOLLOW){
                if(old.isAir())continue;
                if(!body&&!ownRoot&&!soil&&!replaceable(level,pos))continue;
                if(soil){AncestralConsciousness.nourish(t,old);gain(t,points(old),0);}
                if(write(level,pos,Blocks.AIR.defaultBlockState(),owner))used++;
                continue;
            }
            if(occupied(t,pos))continue;
            BlockState want=kind==ColossalTrees.LEAVES?ModFlora.ANCESTRAL_LEAVES.get().defaultBlockState()
                    :ModFlora.ANCESTRAL_WOOD.get().defaultBlockState().setValue(AncestralBlocks.PASSAGE,kind==ColossalTrees.PASSAGE);
            want=AncestralConsciousness.bark(t,pos,AncestralBlocks.lit(want,t.illuminate));
            if(old==want)continue;
            if(!replaceable(level,pos)&&!body&&!ownRoot&&!soil&&!old.is(ModFlora.LIVING_WOOD.get())&&!old.is(ModFlora.LIVING_LEAVES.get()))continue;
            if(soil){AncestralConsciousness.nourish(t,old);gain(t,points(old),0);t.blocksEaten++;}
            if(write(level,pos,want,owner)){used++;if((cursor&7)==0)t.fuel--;}
        }
        if(t.cursor>=t.total())t.reshaping=false;
        return used;
    }
    private static boolean occupied(ColossalTrees.Tree t,BlockPos pos){
        if(t.occupants==null||t.occupants.isEmpty())return false;
        AABB cell=new AABB(pos);for(AABB box:t.occupants)if(box.intersects(cell))return true;return false;
    }
    static void recover(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner,int budget){
        for(int i=0;i<budget&&!t.recovery.isEmpty()&&!late(i+1);i++){
            CompoundTag n=t.recovery.peek();if(n.getLong("due")>level.getGameTime())break;
            BlockPos pos=BlockPos.of(n.getLong("pos"));if(!level.hasChunkAt(pos))break;
            if(t.fuel<n.getInt("cost"))break;t.recovery.poll();
            if(AncestralLandData.get(level).protectedAt(pos))continue;
            BlockState old=level.getBlockState(pos);if(!old.isAir()&&!old.is(ModFlora.ANCESTRAL_ROOT.get()))continue;
            if(!level.getEntitiesOfClass(LivingEntity.class,new AABB(pos),LivingEntity::isAlive).isEmpty()){n.putLong("due",level.getGameTime()+100);t.recovery.add(n);continue;}
            BlockState restored=NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),n.getCompound("state"));
            if(restored.is(BlockTags.BASE_STONE_OVERWORLD)&&level.random.nextInt(12)==0){
                Block[] ores={Blocks.COAL_ORE,Blocks.IRON_ORE,Blocks.COPPER_ORE,Blocks.GOLD_ORE,Blocks.REDSTONE_ORE,Blocks.LAPIS_ORE,Blocks.DIAMOND_ORE,Blocks.EMERALD_ORE};
                restored=ores[level.random.nextInt(Math.min(ores.length,2+tier(t)))].defaultBlockState();
            }
            if(write(level,pos,restored,owner))t.fuel-=n.getInt("cost");
        }
    }
    private static void sink(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner){
        if(t.seed.getY()<=t.seedGoal.getY()){t.phase=1;return;}
        BlockPos next=t.seed.below();
        if(AncestralLandData.get(level).protectedAt(next)||!LimboProtection.allowed(level,next,owner)||level.getBlockState(next).hasBlockEntity()){
            t.seedGoal=t.seed;t.phase=1;return;
        }
        BlockState old=level.getBlockState(next);
        if(!old.isAir()&&!AncestralLandData.natural(old)){t.seedGoal=t.seed;t.phase=1;return;}
        if(!old.isAir())gain(t,points(old),0);
        if(write(level,next,ModFlora.ANCESTRAL_HEART.get().defaultBlockState(),owner)){
            write(level,t.seed,root(t),owner);t.seed=next;
            level.sendParticles(ParticleTypes.END_ROD,next.getX()+.5,next.getY()+.5,next.getZ()+.5,4,.4,.4,.4,0);
        }
    }
    static boolean removeGraft(ColossalTrees.Tree t,BlockPos pos){return t.grafts.removeIf(g->g.getLong("seed")==pos.asLong());}
    private static void grafts(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner){
        for(CompoundTag graft:List.copyOf(t.grafts)){
            BlockPos seed=BlockPos.of(graft.getLong("seed"));if(!level.hasChunkAt(seed))continue;
            if(!level.getBlockState(seed).is(ModFlora.ANCESTRAL_HEART.get())){t.grafts.remove(graft);continue;}
            if(seed.getY()<=graft.getInt("goalY")){
                write(level,seed,root(t),owner);t.grafts.remove(graft);
                t.merges++;gain(t,25000,5000);t.nextEvolution=level.getGameTime();continue;
            }
            BlockPos next=seed.below();
            if(AncestralLandData.get(level).protectedAt(next)||!LimboProtection.allowed(level,next,owner)
                    ||!level.getBlockState(next).isAir()&&!AncestralLandData.natural(level.getBlockState(next))){graft.putInt("goalY",seed.getY());continue;}
            if(write(level,next,ModFlora.ANCESTRAL_HEART.get().defaultBlockState(),owner)){write(level,seed,root(t),owner);graft.putLong("seed",next.asLong());}
        }
    }
    static void tick(ServerLevel level,ColossalTrees data,ColossalTrees.Tree t,int budget){
        if(!level.hasChunkAt(t.seed)||!level.hasChunkAt(t.base))return;
        ServerPlayer owner=level.getServer().getPlayerList().getPlayer(t.owner);long now=level.getGameTime();
        if(t.dead){if(!AncestralFruitClusters.clear(level,t))decay(level,data,t,budget);return;}
        if(!level.getBlockState(t.seed).is(ModFlora.ANCESTRAL_HEART.get())){kill(level,t);return;}
        if(!t.growthPaused)grafts(level,t,owner);
        if(t.phase==0){if(!t.growthPaused)sink(level,t,owner);data.setDirty();return;}
        if(t.height<=0)t.height=tallest(level,t);
        AncestralConsciousness.initialize(level,t);
        AncestralHabitat.tick(level,t,owner);
        AncestralInterior.tick(level,t,owner);
        AncestralDevelopment.tick(t);
        AncestralFruitClusters.tick(level,t);
        if(t.regeneration)AncestralRegrowth.tick(level,t,owner);
        if(t.terrainEnabled){forage(level,t,owner);soil(level,t,owner,Math.max(64,budget));processWave(level,t,owner,Math.max(64,budget/2));relics(level,t,owner);}
        if((!t.growthPaused||t.reshaping)&&!t.mature())grow(level,t,owner,Math.max(40,budget*3/4));
        if(t.mature()&&t.phase==1){t.phase=2;t.nextEvolution=now+600;}
        if(t.phase==2&&t.mature()&&!t.growthPaused&&now>=t.nextEvolution){
            int desired=desiredRadius(t);if(desired>t.radius){t.radius=Math.min(desired,t.radius+1+(int)Math.min(7,t.offensive/100000+t.biomass/1000000));t.entryRise=-1;t.accessCursor=0;t.height=tallest(level,t);t.cursor=0;t.reshaping=true;}
            t.nextEvolution=now+Math.max(120,600-tier(t)*20L);
        }
        if(t.regeneration)recover(level,t,owner,Math.max(4,budget/8));
        if(t.lighting)relight(level,t,owner);
        if(now%20==0){
            AncestralLife.pulse(level,t,owner);
            if(t.terrainEnabled&&tier(t)>=4&&t.waveOrigin==null&&now>=t.nextWave){wave(level,t,owner);t.nextWave=now+Math.max(100,600-tier(t)*20L);}
            if(AncestralConsciousness.state(t)<2&&(t.mature()||AncestralFruitClusters.bearing(level,t))&&now>=t.nextFruit&&t.apples+t.fruit+t.nectar<128){int kind=t.fruitCycle%3,cost=kind==0?128:kind==1?256:512;if(t.fuel>=cost){t.fuel-=cost;if(kind==0)t.apples++;else if(kind==1)t.fruit++;else t.nectar++;t.fruitCycle++;t.nextFruit=now+100;}}
            if(now%100==0)fruits(level,t);
        }
        data.setDirty();
    }
    private static void wave(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner){
        int ring=t.reach()+8;double angle=(t.soilCursor*.61803398875)%(Math.PI*2);
        t.waveOrigin=t.base.offset((int)(Math.cos(angle)*ring),-8,(int)(Math.sin(angle)*ring));t.waveCursor=0;
        level.sendParticles(ParticleTypes.SOUL,t.waveOrigin.getX(),t.waveOrigin.getY()+8,t.waveOrigin.getZ(),60,8,4,8,.05);
    }
    static final int REGION=32*16*32;
    // ------------------------------------------------------------------ fruit on living boughs
    public static void fruits(ServerLevel level,ColossalTrees.Tree tree){AncestralFruitClusters.refresh(level,tree);}
    // ------------------------------------------------------------------ foraging
    /** Side of the patch a giant root strips (columns), and how far past its crown it reaches for food. */
    static final int FORAGE=24, FORAGE_RANGE=96;
    /** How rich a column's surface is to a hungry tree: forest above all, then water, then plants. */
    private static int richness(BlockState top){
        if(top.is(BlockTags.LOGS)||top.is(BlockTags.LEAVES))return 3;
        if(top.is(Blocks.WATER))return 2;
        if(top.getBlock() instanceof BushBlock||top.is(Blocks.VINE)||top.is(BlockTags.FLOWERS))return 1;
        return 0;
    }
    /** What a foraging root takes from a column: everything living or flowing above the bare ground. */
    private static boolean edible(BlockState s){
        return richness(s)>0||s.is(Blocks.SEAGRASS)||s.is(Blocks.TALL_SEAGRASS)||s.is(Blocks.KELP)||s.is(Blocks.KELP_PLANT)||s.is(BlockTags.SAPLINGS)
                ||s.is(Blocks.COCOA)||s.is(Blocks.SNOW)||s.is(Blocks.LILY_PAD)||s.is(Blocks.MOSS_CARPET)||s.is(Blocks.BAMBOO);
    }
    /**
     * The tree reaches out for food: it picks the richest spot it can find around it (forest, water,
     * plants), stretches a giant root there, and strips the patch column by column, top down, of
     * everything living or flowing (never the bare ground beneath, never a player's build).
     */
    static void forage(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner){
        long now=level.getGameTime();
        if(t.forage==null){
            if(now<t.nextForage)return;
            t.nextForage=now+40;
            BlockPos best=null;int score=0;
            for(int i=0;i<40;i++){
                double a=level.random.nextDouble()*Math.PI*2,d=t.radius+8+level.random.nextDouble()*(t.reach()+FORAGE_RANGE-t.radius-8);
                BlockPos column=t.base.offset((int)(Math.cos(a)*d),0,(int)(Math.sin(a)*d));
                if(!level.hasChunkAt(column))continue;
                BlockPos top=level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE,column).below();
                if(ColossalTrees.get(level).at(top)==t&&AncestralBlocks.ancestral(level.getBlockState(top)))continue; // its own crown
                int value=richness(level.getBlockState(top));
                if(value>0)value+=AncestralConsciousness.appetite(t,level.getBlockState(top));
                if(value>score){score=value;best=top;}
            }
            if(best==null)return;
            t.forage=best;t.forageCursor=0;t.forageShown=0;
        }
        if(now-t.forageShown>=40){t.forageShown=now;showRoot(level,t,true);}
        int columns=FORAGE*FORAGE,eaten=0;var land=AncestralLandData.get(level);
        while(t.forageCursor<columns&&eaten<400&&!late(eaten+1)){
            int n=t.forageCursor++;BlockPos column=t.forage.offset(n%FORAGE-FORAGE/2,0,n/FORAGE-FORAGE/2);
            if(!level.hasChunkAt(column))continue;
            BlockPos top=level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE,column);
            for(BlockPos.MutableBlockPos pos=top.below().mutable();pos.getY()>level.getMinBuildHeight();pos.move(0,-1,0)){
                BlockState s=level.getBlockState(pos);
                if(s.isAir())continue;
                if(!edible(s)||land.protectedAt(pos)||s.hasBlockEntity())break; // bare ground (or a build): this column is done
                if(AncestralBlocks.ancestral(s))break;
                if(write(level,pos,Blocks.AIR.defaultBlockState(),owner)){
                    AncestralConsciousness.nourish(t,s);
                    gain(t,points(s),s.getFluidState().isEmpty()?0:2);t.blocksEaten++;eaten++;
                    AncestralFlows.block(level,t,pos.immutable(),s);
                }
            }
        }
        if(t.forageCursor>=columns){showRoot(level,t,false);t.forage=null;t.nextForage=now+100;}
    }
    /** Tells players near it where the giant root runs: from the trunk's foot toward the patch it strips. */
    private static void showRoot(ServerLevel level,ColossalTrees.Tree t,boolean on){
        Vec3 target=Vec3.atCenterOf(t.forage);
        Vec3 dir=new Vec3(target.x-t.base.getX(),0,target.z-t.base.getZ()).normalize();
        Vec3 from=new Vec3(t.base.getX()+.5,t.base.getY(),t.base.getZ()+.5).add(dir.scale(t.radius*1.15));
        var packet=new io.github.miguellopesdel.rangi.network.AncestralRootPacket(t.id.getMostSignificantBits()^t.id.getLeastSignificantBits(),from,target,on);
        for(ServerPlayer player:level.players())if(player.distanceToSqr(target)<256*256||player.distanceToSqr(from)<256*256)
            io.github.miguellopesdel.rangi.network.RangiNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(()->player),packet);
    }
    /**
     * Searches its surroundings, a slice at a time, for an ancient tree's remains (ancestral wood no
     * living tree's form claims) and absorbs them.
     */
    static void relics(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner){
        int span=t.reach()+48,width=span*2+1,bottom=Math.min(t.floor(),t.base.getY()-48)-8,depth=level.getMaxBuildHeight()-bottom;
        long total=(long)width*width*depth;int eaten=0;
        for(int i=0;i<6000&&eaten<200&&!late(i+1);i++){
            if(t.relicCursor>=total)t.relicCursor=0;
            long n=t.relicCursor++;int column=(int)(n/depth),y=bottom+(int)(n%depth);
            BlockPos pos=new BlockPos(t.base.getX()+column%width-span,y,t.base.getZ()+column/width-span);
            if(n%depth==0&&!level.hasChunkAt(pos)){t.relicCursor+=depth-1;continue;}
            BlockState state=level.getBlockState(pos);
            if(!AncestralBlocks.ancestral(state)||state.is(ModFlora.ANCESTRAL_HEART.get()))continue;
            if(relic(level,t,pos,state)&&consume(level,t,pos,owner)){
                eaten++;
                if(eaten%16==1)level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK,state),pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,6,.4,.4,.4,.05);
            }
        }
    }
    static void processWave(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner,int budget){
        if(t.waveOrigin==null)return;
        // a whole region swallowed at once (32 x 16 x 32), to grow back later richer in ore
        for(int i=0;i<budget&&t.waveCursor<REGION&&!late(i+1);i++){
            int index=t.waveCursor;BlockPos pos=t.waveOrigin.offset(index%32-16,index/1024-8,index/32%32-16);
            if(!level.hasChunkAt(pos))break;t.waveCursor++;
            if(consume(level,t,pos,owner,true))write(level,pos,Blocks.AIR.defaultBlockState(),owner);
        }
        if(t.waveCursor>=REGION){t.waveOrigin=null;t.waveCursor=0;}
    }
    /** Its owner turns the tree's light on or off: its blocks follow over the next minutes. */
    public static void illuminate(ServerLevel level,ColossalTrees.Tree t,boolean on){
        t.illuminate=on;t.lighting=true;t.lightCursor=0;
        if(!on)darken(level,t);
    }
    /** Takes away the light sources the tree set on the ground. */
    static void darken(ServerLevel level,ColossalTrees.Tree t){
        for(long l:t.lights){BlockPos pos=BlockPos.of(l);if(level.hasChunkAt(pos)&&level.getBlockState(pos).is(Blocks.LIGHT))level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);}
        t.lights.clear();
    }
    /** Spacing of the light sources over the tree's ground. */
    static final int LIGHT_GRID=10;
    /**
     * One step of bringing the tree in line with its light: every block of its body and roots lit or
     * unlit, and (lit) light sources over the ground around it so its whole area is bright.
     */
    static void relight(ServerLevel level,ColossalTrees.Tree t,ServerPlayer owner){
        int span=t.reach()+24,width=span*2+1,bottom=Math.min(Math.min(t.seed.getY(),t.base.getY()-48),t.floor())-4,top=t.floor()+t.height,depth=top-bottom+1;
        long total=(long)width*width*depth;int changed=0,checks=0;
        while(t.lightCursor<total&&checks++<24_000&&changed<800&&!late(checks)){
            long n=t.lightCursor++;int column=(int)(n/depth),y=bottom+(int)(n%depth);
            int x=column%width-span,z=column/width-span;
            BlockPos pos=new BlockPos(t.base.getX()+x,y,t.base.getZ()+z);
            if(y==bottom){
                if(!level.hasChunkAt(pos)){t.lightCursor+=depth-1;continue;}
                if(t.illuminate&&Math.floorMod(x,LIGHT_GRID)==0&&Math.floorMod(z,LIGHT_GRID)==0)lightGround(level,t,pos,owner);
            }
            BlockState state=level.getBlockState(pos);
            if(state.hasProperty(AncestralBlocks.LIT)&&AncestralBlocks.ancestral(state)&&state.getValue(AncestralBlocks.LIT)!=t.illuminate){
                LimboProtection.internal(()->put(level,pos,state.setValue(AncestralBlocks.LIT,t.illuminate)));changed++;
            }
        }
        if(t.lightCursor>=total)t.lighting=false;
    }
    /** A light source just above the ground of one column (outside the trunk), if there is room. */
    private static void lightGround(ServerLevel level,ColossalTrees.Tree t,BlockPos column,ServerPlayer owner){
        double dx=column.getX()-t.base.getX(),dz=column.getZ()-t.base.getZ();
        if(dx*dx+dz*dz<=Math.pow(t.radius+3,2))return;
        BlockPos ground=level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,column);
        // under a bough or the crown: down through the tree (and the air beneath it) to the real ground
        if(AncestralBlocks.ancestral(level.getBlockState(ground.below()))){
            BlockPos.MutableBlockPos at=ground.below().mutable();int floor=Math.max(level.getMinBuildHeight()+1,t.base.getY()-64);
            while(at.getY()>floor&&(AncestralBlocks.ancestral(level.getBlockState(at))||level.getBlockState(at).isAir()))at.move(0,-1,0);
            ground=at.above().immutable();
        }
        if(level.getBlockState(ground).isAir()&&LimboProtection.allowed(level,ground,owner)&&level.setBlock(ground,Blocks.LIGHT.defaultBlockState(),3))t.lights.add(ground.asLong());
    }
    public static void kill(ServerLevel level,ColossalTrees.Tree t){
        ServerPlayer bereft=level.getServer().getPlayerList().getPlayer(t.owner);if(bereft!=null){var had=bereft.getEffect(net.minecraft.world.effect.MobEffects.HEALTH_BOOST);if(had!=null&&had.isInfiniteDuration())bereft.removeEffect(net.minecraft.world.effect.MobEffects.HEALTH_BOOST);}
        darken(level,t);t.illuminate=false;t.lighting=false;
        AncestralFruitClusters.clear(level,t);
        t.dead=true;t.redirect=false;t.life=0;t.seedLife=0;ColossalTrees.get(level).setDirty();}
    private static void decay(ServerLevel level,ColossalTrees data,ColossalTrees.Tree t,int budget){
        int bottom=Math.min(t.floor(),t.base.getY()-64)-8,width=t.reach()*2+49,depth=t.floor()+t.height-bottom,total=width*width*depth,used=0,checks=0;
        while(t.decayCursor<total&&used<budget&&checks++<16000&&!late(checks)){
            int n=t.decayCursor++;BlockPos pos=new BlockPos(t.base.getX()+n%width-width/2,bottom+n/(width*width),t.base.getZ()+n/width%width-width/2);
            if(!level.hasChunkAt(pos)){t.decayCursor--;break;}
            if(AncestralLandData.get(level).protectedAt(pos))continue;
            var other=data.at(pos);if(other!=null&&!other.owner.equals(t.owner))continue;
            if(AncestralBlocks.ancestral(level.getBlockState(pos))){LimboProtection.internal(()->put(level,pos,Blocks.AIR.defaultBlockState()));used++;}
        }
        if(t.decayCursor>=total){data.trees.remove(t);data.setDirty();}
    }
}
