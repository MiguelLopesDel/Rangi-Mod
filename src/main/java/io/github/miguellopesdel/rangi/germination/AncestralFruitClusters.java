package io.github.miguellopesdel.rangi.germination;

import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

/** Incremental, self-repairing fruit decoration; harvestable inventory remains authoritative. */
final class AncestralFruitClusters {
    private static final Map<ColossalTrees.Tree,Work> WORK=new WeakHashMap<>();
    private static final int CHECKS_PER_TICK=768,CHANGES_PER_TICK=192;
    private static final class Work {
        final ArrayDeque<Job> jobs=new ArrayDeque<>();
        List<Long> targets=List.of();
        long nextRepair;
        double scale;
        boolean clearing;
    }
    private static final class Job {
        final BlockPos center;final BlockState state;final double scale;
        final int r,low,high,width;int cursor;boolean missed;
        Job(BlockPos center,BlockState state,double scale){this.center=center;this.state=state;this.scale=scale;
            r=(int)Math.ceil(5*scale);low=(int)Math.floor(-8*scale);high=(int)Math.ceil(3*scale);width=r*2+1;
        }
        boolean finished(){return cursor>=width*width*(high-low+1);}
    }
    static boolean bearing(ServerLevel level,ColossalTrees.Tree tree){
        if(!tree.evolving||tree.dead)return false;
        var form=AncestralTreeForm.of(tree);
        for(var anchor:form.anchors)if(supported(level,tree,anchor))return true;
        return false;
    }
    private static boolean supported(ServerLevel level,ColossalTrees.Tree tree,AncestralTreeForm.Anchor anchor){
        BlockPos support=tree.origin().offset(anchor.support());
        return level.hasChunkAt(support)&&!AncestralLandData.get(level).protectedAt(support)
                &&level.getBlockState(support).is(ModFlora.ANCESTRAL_WOOD.get());
    }
    static void refresh(ServerLevel level,ColossalTrees.Tree tree){
        if(!tree.evolving||tree.dead)return;
        Work work=WORK.computeIfAbsent(tree,t->new Work());var form=AncestralTreeForm.of(tree);
        int stock=tree.apples+tree.fruit+tree.nectar,want=AncestralConsciousness.state(tree)>=2?0:Math.min(AncestralTreeForm.BOUGHS,(stock+3)/4);
        Map<Long,AncestralTreeForm.Anchor> available=new LinkedHashMap<>();
        for(var anchor:form.anchors)if(supported(level,tree,anchor))available.put(tree.origin().offset(anchor.center()).asLong(),anchor);
        List<Long> desired=new ArrayList<>();
        // Existing bunches keep their branch while the other boughs are still growing.
        for(long pos:tree.fruitClusters)if(desired.size()<want&&available.containsKey(pos)&&!desired.contains(pos))desired.add(pos);
        for(long pos:available.keySet())if(desired.size()<want&&!desired.contains(pos))desired.add(pos);
        boolean changed=!desired.equals(work.targets)||work.scale!=form.fruitScale;
        if(!changed&&!work.jobs.isEmpty())return;
        if(!changed&&level.getGameTime()<work.nextRepair)return;
        work.jobs.clear();work.clearing=false;
        for(long old:tree.fruitClusters)if(!desired.contains(old))work.jobs.add(new Job(BlockPos.of(old),null,Math.max(form.fruitScale,work.scale)));
        for(long pos:desired){
            int kind=available.get(pos).index()%3;
            work.jobs.add(new Job(BlockPos.of(pos),ModFlora.ANCESTRAL_FRUIT.get().defaultBlockState().setValue(AncestralBlocks.KIND,kind),form.fruitScale));
        }
        work.targets=List.copyOf(desired);work.scale=form.fruitScale;work.nextRepair=level.getGameTime()+100;
        // Keep obsolete centres saved until their removal finishes, so reloads resume cleanup.
        for(long center:desired)if(!tree.fruitClusters.contains(center)){tree.fruitClusters.add(center);ColossalTrees.get(level).setDirty();}
    }
    static void tick(ServerLevel level,ColossalTrees.Tree tree){
        if(!tree.evolving)return;
        Work work=WORK.get(tree);
        if(work==null||level.getGameTime()%20==0)refresh(level,tree);
        work=WORK.get(tree);if(work!=null)pump(level,tree,work);
    }
    /** Returns true while old fruit still needs clearing, including after a world reload. */
    static boolean clear(ServerLevel level,ColossalTrees.Tree tree){
        Work work=WORK.computeIfAbsent(tree,t->new Work());
        if(!work.clearing){
            work.jobs.clear();double scale=Math.max(work.scale,Math.max(.75,Math.min(2,tree.radius/40.0)));
            for(long center:tree.fruitClusters)work.jobs.add(new Job(BlockPos.of(center),null,scale));
            work.clearing=true;
        }
        pump(level,tree,work);
        if(work.jobs.isEmpty()){
            if(!tree.fruitClusters.isEmpty()){tree.fruitClusters.clear();ColossalTrees.get(level).setDirty();}
            WORK.remove(tree);return false;
        }
        return true;
    }
    private static void pump(ServerLevel level,ColossalTrees.Tree tree,Work work){
        boolean hadJobs=!work.jobs.isEmpty();
        int checks=0,changes=0;var owner=level.getServer().getPlayerList().getPlayer(tree.owner);var land=AncestralLandData.get(level);
        while(!work.jobs.isEmpty()&&checks<CHECKS_PER_TICK&&changes<CHANGES_PER_TICK&&!AncestralEcology.late(checks+1)){
            Job job=work.jobs.peek();
            if(job.finished()){
                work.jobs.poll();
                if(job.missed){job.cursor=0;job.missed=false;work.jobs.add(job);}
                continue;
            }
            int index=job.cursor++,x=index%job.width-job.r,z=index/job.width%job.width-job.r,y=index/(job.width*job.width)+job.low;checks++;
            boolean fruit=AncestralTreeForm.fruitVoxel(x,y,z,job.scale);
            // Clearing also covers the older small cluster model and stale excess voxels.
            BlockPos pos=job.center.offset(x,y,z);
            if(!level.hasChunkAt(pos)){if(job.state==null)job.missed=true;continue;}
            if(!level.isInWorldBounds(pos)||land.protectedAt(pos))continue;
            BlockState old=level.getBlockState(pos);
            if(job.state==null||!fruit){
                if(old.is(ModFlora.ANCESTRAL_FRUIT.get())){
                    LimboProtection.internal(()->AncestralEcology.put(level,pos,Blocks.AIR.defaultBlockState()));changes++;
                }
            }else if(old!=job.state&&(old.isAir()||old.canBeReplaced()||old.is(ModFlora.ANCESTRAL_FRUIT.get()))){
                if(AncestralEcology.write(level,pos,job.state,owner))changes++;
            }
        }
        if(hadJobs&&work.jobs.isEmpty()){
            work.nextRepair=level.getGameTime()+100;
            if(!work.clearing&&tree.fruitClusters.retainAll(work.targets))ColossalTrees.get(level).setDirty();
        }
    }
    private AncestralFruitClusters(){}
}
