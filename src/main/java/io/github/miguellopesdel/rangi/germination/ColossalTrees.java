package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.authority.Germination;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

/** Forest biomass becomes a persistent, hollow, climbable guardian and a source of rare fruit. */
@Mod.EventBusSubscriber(modid=Rangi.MOD_ID)
public final class ColossalTrees extends SavedData {
    static final int FOREST_RADIUS=64, WIDTH=FOREST_RADIUS*2+1, COLUMNS=WIDTH*WIDTH;
    /** An ancestral crown's reach, in trunk radii. */
    static final double CROWN=3.0;
    final List<Tree> trees=new ArrayList<>();
    public static final class Tree {
        final UUID owner;
        final BlockPos base;
        int height, radius;
        int scan, depth, scanTop, cursor, fuel, fruitCycle;
        int apples, fruit, nectar;
        long nextFruit;
        boolean sleeping;
        boolean evolving, growthPaused, terrainEnabled=true, creaturesEnabled=true, regeneration=true, redirect, dead;
        UUID id=UUID.randomUUID(), avatar, seedAvatar, threat;
        BlockPos seed, seedGoal, waveOrigin;
        long biomass, offensive, blocksEaten, entitiesEaten, nextEvolution, nextWave, nextMove, nextGuard;
        double life=500, seedLife=200;
        double development;
        int developmentTicks;
        int entryRise=-1,accessCursor;
        long entryMarkerUntil;
        final java.util.LinkedHashMap<Long,Integer> wounds=new java.util.LinkedHashMap<>();
        long nextBodyRepair;
        int phase, soilCursor, rootCursor, decayCursor, waveCursor, guardians, merges=1;
        final CompoundTag knowledge=new CompoundTag();
        final CompoundTag mind=new CompoundTag();
        final java.util.ArrayDeque<CompoundTag> recovery=new java.util.ArrayDeque<>();
        final java.util.ArrayDeque<CompoundTag> grafts=new java.util.ArrayDeque<>();
        /** The owner's choice to light the tree, and the pass that brings its blocks in line with it. */
        boolean illuminate, lighting, reshaping;
        int lightCursor;
        /** Where an ancestral tree grows from: the depth its seed sank to (its trunk rises from there). */
        int floor=Integer.MIN_VALUE;
        /** Where its giant root is feeding now (a forest, water, plants), how far through, and when it may seek again. Not saved. */
        BlockPos forage;
        int forageCursor;
        long nextForage, forageShown;
        /** Centres of the mega fruit clusters hanging under its crown. */
        final java.util.List<Long> fruitClusters=new java.util.ArrayList<>();
        /** Progress of the slow search for an ancient tree's remains to absorb. */
        long relicCursor;
        public int floor(){return floor==Integer.MIN_VALUE?base.getY():floor;}
        /** Bounding boxes of the creatures inside the tree's volume (refreshed once a second; never saved). */
        java.util.List<AABB> occupants;
        public BlockPos origin(){return new BlockPos(base.getX(),floor(),base.getZ());}
        /** Just outside the trunk by its doorway, at the foot of the tree. */
        public BlockPos door(){return base.offset(0,1,evolving?(int)Math.ceil(radius*1.3)+2:2);}
        /** Light sources the tree set on the ground around it (removed when its light goes off). */
        final java.util.List<Long> lights=new java.util.ArrayList<>();
        Tree(UUID owner,BlockPos base,int height,int radius){this.owner=owner;this.base=base.immutable();this.height=height;this.radius=radius;this.seed=base;this.seedGoal=base;}
        /**
         * Horizontal extent of everything the tree builds. An ancestral tree's radius is its trunk's
         * (80 to 220 blocks across); its crown spreads well beyond that.
         */
        public int reach(){return evolving?(int)Math.ceil(radius*CROWN):radius;}
        int total(){
            if(evolving){int[] s=sections();return s[3]*s[4]*s[5]*4096;}
            int width=reach()*2+1;return width*width*height;
        }
        /**
         * An ancestral tree grows one world-aligned chunk section (16 x 16 x 16) at a time, bottom to
         * top, so each tick touches a section or two and players' clients rebuild only those.
         * Returns {first x, first y, first z, sections across x, up y, across z}.
         */
        int[] sections(){
            int r=reach(),x0=Math.floorDiv(base.getX()-r,16)*16,z0=Math.floorDiv(base.getZ()-r,16)*16,y0=Math.floorDiv(floor(),16)*16;
            int sx=(Math.floorDiv(base.getX()+r,16)*16-x0)/16+1,sz=(Math.floorDiv(base.getZ()+r,16)*16-z0)/16+1,sy=(Math.floorDiv(floor()+height-1,16)*16-y0)/16+1;
            return new int[]{x0,y0,z0,sx,sy,sz};
        }
        /** The world position a growth step stands for, or null where it falls outside the tree's volume. */
        BlockPos step(int cursor,int[] s){
            int section=cursor>>>12,local=cursor&4095,layer=s[3]*s[5];
            int sy=section/layer,rest=section%layer,sx=rest%s[3],sz=rest/s[3];
            int x=s[0]+sx*16+(local&15),z=s[2]+sz*16+(local>>4&15),y=s[1]+sy*16+(local>>8);
            int r=reach();
            if(Math.abs(x-base.getX())>r||Math.abs(z-base.getZ())>r||y<floor()||y>=floor()+height)return null;
            return new BlockPos(x,y,z);
        }
        public boolean mature(){return cursor>=total();}
        public int nutrition(){return fuel;}
        public BlockPos base(){return base;}
    }
    public static ColossalTrees get(ServerLevel level){return level.getDataStorage().computeIfAbsent(ColossalTrees::load,ColossalTrees::new,"rangi_colossal_trees");}
    public static ColossalTrees load(CompoundTag tag){
        ColossalTrees data=new ColossalTrees();
        for(Tag value:tag.getList("trees",Tag.TAG_COMPOUND)){
            CompoundTag t=(CompoundTag)value;Tree tree=new Tree(t.getUUID("owner"),BlockPos.of(t.getLong("base")),t.getInt("height"),t.getInt("radius"));
            tree.scan=t.getInt("scan");tree.depth=t.getInt("depth");tree.scanTop=t.getInt("scanTop");tree.cursor=t.getInt("cursor");tree.fuel=t.getInt("fuel");
            tree.fruitCycle=t.getInt("cycle");tree.apples=t.getInt("apples");tree.fruit=t.getInt("fruit");tree.nectar=t.getInt("nectar");
            tree.nextFruit=t.getLong("next");tree.sleeping=t.getBoolean("sleeping");AncestralEcology.read(tree,t);data.trees.add(tree);
        }return data;
    }
    @Override public CompoundTag save(CompoundTag tag){
        ListTag list=new ListTag();for(Tree tree:trees){CompoundTag t=new CompoundTag();t.putUUID("owner",tree.owner);t.putLong("base",tree.base.asLong());
            t.putInt("tree_format",9);t.putInt("height",tree.height);t.putInt("radius",tree.radius);t.putInt("scan",tree.scan);t.putInt("depth",tree.depth);t.putInt("scanTop",tree.scanTop);t.putInt("cursor",tree.cursor);t.putInt("fuel",tree.fuel);
            t.putInt("cycle",tree.fruitCycle);t.putInt("apples",tree.apples);t.putInt("fruit",tree.fruit);t.putInt("nectar",tree.nectar);t.putLong("next",tree.nextFruit);t.putBoolean("sleeping",tree.sleeping);AncestralEcology.write(tree,t);list.add(t);
        }tag.put("trees",list);return tag;
    }
    public static boolean plant(ServerPlayer owner,BlockPos touched){return AncestralEcology.plant(owner,touched);}
    public Tree byId(UUID id){return trees.stream().filter(t->t.id.equals(id)).findFirst().orElse(null);}
    public Tree at(BlockPos pos){
        Tree best=null;double distance=Double.MAX_VALUE;
        for(Tree t:trees){
            if(t.dead)continue;
            double d=t.base.distSqr(pos);
            if(pos.equals(t.seed))return t;
            for(CompoundTag graft:t.grafts)if(pos.equals(BlockPos.of(graft.getLong("seed"))))return t;
            if(Math.abs(pos.getX()-t.base.getX())<=t.reach()+24&&Math.abs(pos.getZ()-t.base.getZ())<=t.reach()+24
                    &&pos.getY()>=Math.min(Math.min(t.seed.getY()-16,t.base.getY()-45),t.floor()-4)&&pos.getY()<=t.floor()+t.height&&d<distance){best=t;distance=d;}
        }
        return best;
    }
    private static void message(ServerPlayer p,String key){p.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.GREEN),true);}
    public static void harvest(ServerPlayer player,BlockPos near){
        ColossalTrees data=get(player.serverLevel());
        Tree owned=AncestralEcology.owned(player,near);
        if(owned!=null&&owned.evolving){
            if(player.isShiftKeyDown()){owned.growthPaused=!owned.growthPaused;data.setDirty();AncestralManagement.send(player,owned,true);}
            else AncestralManagement.send(player,owned,true);
            return;
        }
        Tree best=null;double distance=128*128;
        for(Tree tree:data.trees)if(tree.owner.equals(player.getUUID())&&tree.base.distSqr(near)<distance){best=tree;distance=tree.base.distSqr(near);}
        if(best==null){message(player,"rangi.message.no_target");return;}
        if(player.isShiftKeyDown()){best.sleeping=!best.sleeping;data.setDirty();message(player,best.sleeping?"rangi.message.germination_tree_sleep":"rangi.message.germination_tree_wake");return;}
        give(player,Items.ENCHANTED_GOLDEN_APPLE,best.apples);give(player,ModFlora.PRIMORDIAL_FRUIT.get(),best.fruit);give(player,ModFlora.WORLD_NECTAR.get(),best.nectar);
        best.apples=best.fruit=best.nectar=0;data.setDirty();
        int progress=(int)(100L*best.cursor/Math.max(1,best.total()));
        player.displayClientMessage(Component.translatable("rangi.message.germination_tree_status",progress,best.fuel),true);
    }
    private static void give(ServerPlayer p,Item item,int count){
        while(count>0){int amount=Math.min(64,count);ItemStack stack=new ItemStack(item,amount);if(!p.getInventory().add(stack))p.drop(stack,false);count-=amount;}
    }
    /** A hollow ridged trunk, buttress roots, rising boughs, broad lobed crown and internal stair. */
    static int shape(Tree t,int x,int y,int z){
        if(t.evolving)return ancestralShape(t,x,y,z);
        double d=Math.sqrt(x*x+z*z),angle=Math.atan2(z,x),h=t.height;
        double scale=t.evolving?t.radius/56.0:1;
        double trunk=Math.max(2,12*scale*Math.pow(1-y/h,.8));
        boolean doorway=y<5&&Math.abs(x)<=2&&z>=0;
        if(doorway&&d<34)return 0;
        if(y==0&&d<=trunk&&!doorway)return 1;
        if(y<h*.94&&d<=trunk&&!(y<h*.45&&d<Math.min(6,trunk-1.5))&&!doorway)return 1;
        if(y<12&&d>trunk&&d<32&&y<10-d*.27&&Math.abs(Math.sin(angle*8))<.13)return 1;
        if(y>h*.38&&y<h*.76){double branch=(y-h*.38)*.5;if(Math.abs(d-branch)<2.6&&Math.abs(Math.sin(angle*10))<.12)return 1;}
        if(y<h*.45&&Math.abs(d-5)<.8){
            double difference=Math.atan2(Math.sin(angle-y*.52),Math.cos(angle-y*.52));if(Math.abs(difference)<.24)return 1;
        }
        // Overlapping lobes give boughs leafy ends instead of a single geometric cone.
        double centralY=(y-h*.80)/(h*.20);
        if(d*d/(t.radius*t.radius*.49)+centralY*centralY<1)return 2;
        if(y>h*.52){
            double crownY=(y-h*.72)/(h*.16);
            if(Math.abs(crownY)<1){
                for(int lobe=0;lobe<7;lobe++){
                    double phase=lobe*Math.PI*2/7;
                    double dx=x-Math.cos(phase)*t.radius*.52,dz=z-Math.sin(phase)*t.radius*.52;
                    if((dx*dx+dz*dz)/(t.radius*t.radius*.23)+crownY*crownY<1)return 2;
                }
            }
        }
        return 0;
    }
    /** What an ancestral tree is made of at a point: nothing, wood, leaves, its owner's hollow way, or the owner-only wood that closes it. */
    static final int NONE=0, WOOD=1, LEAVES=2, HOLLOW=3, PASSAGE=4;
    /** Thick rooted trunk, individual curved boughs, layered foliage and hanging fruit stems. */
    static int ancestralShape(Tree t,int x,int y,int z){return AncestralTreeForm.of(t).sample(x,y,z);}
    static int feedForest(ServerLevel level,Tree t,ServerPlayer owner,int budget){
        int used=0,columns=0;
        while(t.scan<COLUMNS&&used<budget&&columns<128){
            int x=t.scan%WIDTH-FOREST_RADIUS,z=t.scan/WIDTH-FOREST_RADIUS;
            BlockPos column=t.base.offset(x,0,z);
            if(x*x+z*z>FOREST_RADIUS*FOREST_RADIUS||!level.hasChunkAt(column)){t.scan++;t.depth=0;columns++;continue;}
            BlockPos top=level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE,column).below();
            // Only leafy columns feed the tree; bare timber, buildings and containers are untouched.
            if(t.depth==0&&!level.getBlockState(top).is(BlockTags.LEAVES)){t.scan++;columns++;continue;}
            if(t.depth==0)t.scanTop=top.getY();
            while(t.depth<256&&used<budget){
                BlockPos pos=new BlockPos(column.getX(),t.scanTop-t.depth++,column.getZ());BlockState state=level.getBlockState(pos);used++;
                if(pos.getY()<=level.getMinBuildHeight()||state.is(BlockTags.DIRT)||state.is(BlockTags.BASE_STONE_OVERWORLD)||state.is(Blocks.BEDROCK)){t.depth=256;break;}
                if((state.is(BlockTags.LOGS)||state.is(BlockTags.LEAVES))&&!state.hasBlockEntity()&&LimboProtection.allowed(level,pos,owner)){
                    boolean removed;
                    if(owner!=null)LimboProtection.push(owner);
                    try{removed=level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);}finally{if(owner!=null)LimboProtection.pop();}
                    if(removed)t.fuel=Math.min(2_000_000,t.fuel+(state.is(BlockTags.LOGS)?16:2));
                }
            }
            if(t.depth>=256){t.scan++;t.depth=0;columns++;}
        }
        return used;
    }
    private static int grow(ServerLevel level,Tree t,ServerPlayer owner,int budget){
        int placed=0,candidates=0,width=t.radius*2+1,layer=width*width;
        while(t.cursor<t.total()&&placed<budget&&candidates++<16000&&t.fuel>0){
            int cursor=t.cursor,x=cursor%width-t.radius,z=(cursor/width)%width-t.radius,y=cursor/layer;
            BlockPos pos=t.base.offset(x,y,z);
            int shape=shape(t,x,y,z);
            if(shape==0||pos.equals(t.base)){t.cursor++;continue;}
            // Pause at an unloaded column rather than forcing terrain generation or losing growth.
            if(!level.hasChunkAt(pos))break;
            t.cursor++;
            BlockState old=level.getBlockState(pos);
            if(!(old.isAir()||old.canBeReplaced()||old.is(BlockTags.LEAVES))||old.hasBlockEntity()||!LimboProtection.allowed(level,pos,owner))continue;
            boolean success;
            if(owner!=null)LimboProtection.push(owner);
            try{success=level.setBlock(pos,(shape==1?ModFlora.LIVING_WOOD:ModFlora.LIVING_LEAVES).get().defaultBlockState(),2);}finally{if(owner!=null)LimboProtection.pop();}
            if(success){placed++;if((t.cursor&7)==0)t.fuel--;}
        }
        return placed;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void feedOnDeath(LivingDeathEvent event){
        if(!(event.getEntity().level() instanceof ServerLevel level))return;
        LivingEntity victim=event.getEntity();ColossalTrees data=get(level);Tree best=null;double distance=96*96;
        for(Tree tree:data.trees){
            if(tree.evolving)continue;
            if(tree.sleeping||!level.hasChunkAt(tree.base)||!level.getBlockState(tree.base).is(ModFlora.ANCESTRAL_HEART.get()))continue;
            ServerPlayer owner=level.getServer().getPlayerList().getPlayer(tree.owner);
            double d=tree.base.distSqr(victim.blockPosition());
            if(d<distance&&HyperGermination.hostileForDeath(victim,owner)){best=tree;distance=d;}
        }
        if(best!=null){best.fuel=(int)Math.min(2_000_000L,best.fuel+Math.max(100,(long)victim.getMaxHealth()*20));data.setDirty();
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER,victim.getX(),victim.getY()+1,victim.getZ(),40,1,1,1,.1);}
    }
    @SubscribeEvent public static void tick(TickEvent.LevelTickEvent event){
        if(event.phase!=TickEvent.Phase.END||!(event.level instanceof ServerLevel level))return;
        ColossalTrees data=get(level);int budget=900;long now=level.getGameTime();
        if(data.trees.isEmpty())return;
        AncestralEcology.beginTick(level);
        try{tickAll(level,data,budget,now);}finally{AncestralEcology.endTick();}
    }
    private static void tickAll(ServerLevel level,ColossalTrees data,int budget,long now){
        for(Tree tree:List.copyOf(data.trees)){
            if(tree.evolving){AncestralEcology.tick(level,data,tree,Math.max(120,1200/Math.max(1,data.trees.size())));continue;}
            if(!level.hasChunkAt(tree.base))continue;
            if(!level.getBlockState(tree.base).is(ModFlora.ANCESTRAL_HEART.get())){data.trees.remove(tree);data.setDirty();continue;}
            if(tree.sleeping)continue;
            ServerPlayer owner=level.getServer().getPlayerList().getPlayer(tree.owner);
            int share=Math.min(budget,Math.max(1,900/Math.max(1,data.trees.size())));
            int used=0;
            if(tree.scan<COLUMNS&&share>0)used=feedForest(level,tree,owner,share);
            if(tree.scan>=COLUMNS&&!tree.mature()&&share>used)used+=grow(level,tree,owner,share-used);
            budget-=used;
            if(now%20==0){
                int hits=0;
                for(LivingEntity target:level.getEntitiesOfClass(LivingEntity.class,new AABB(tree.base).inflate(96,tree.height,96),e->HyperGermination.hostile(e,owner))){
                    if(hits++>=8)break;
                    target.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN,60,6));
                    target.setDeltaMovement(Vec3.atCenterOf(tree.base).subtract(target.position()).normalize().scale(.8));
                    target.hurt(owner==null?level.damageSources().magic():level.damageSources().indirectMagic(owner,owner),Math.max(80,target.getMaxHealth()*.2F));
                    level.sendParticles(ParticleTypes.CRIT,target.getX(),target.getY()+1,target.getZ(),30,1,1,1,.1);
                }
                if(tree.mature()&&now>=tree.nextFruit&&tree.apples+tree.fruit+tree.nectar<128){
                    int kind=tree.fruitCycle%3,cost=kind==0?128:kind==1?256:512;
                    if(tree.fuel>=cost){tree.fuel-=cost;if(kind==0)tree.apples++;else if(kind==1)tree.fruit++;else tree.nectar++;tree.fruitCycle++;tree.nextFruit=now+100;}
                }
            }
            data.setDirty();
        }
    }
}
