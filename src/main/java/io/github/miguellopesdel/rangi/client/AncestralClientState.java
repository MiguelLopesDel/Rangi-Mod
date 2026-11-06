package io.github.miguellopesdel.rangi.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import java.util.*;

public final class AncestralClientState {
    private static final List<CompoundTag> territories=new ArrayList<>();
    private static final Set<Long> placed=new HashSet<>();
    private static String dimension="";
    private static Object world;
    public static boolean owns(BlockPos pos,UUID owner){
        var level=Minecraft.getInstance().level;
        if(level==null||world!=level||!dimension.equals(level.dimension().location().toString()))return false;
        if(placed.contains(pos.asLong()))return true;
        for(CompoundTag t:territories){
            if(!t.getUUID("owner").equals(owner))continue;BlockPos base=BlockPos.of(t.getLong("base"));
            if(pos.equals(BlockPos.of(t.getLong("seed"))))return true;
            if(Math.abs(base.getX()-pos.getX())<=t.getInt("radius")&&Math.abs(base.getZ()-pos.getZ())<=t.getInt("radius")&&pos.getY()>=base.getY()-64&&pos.getY()<=base.getY()+t.getInt("height"))return true;
        }return false;
    }
    public static double hardness(BlockPos pos){
        var level=Minecraft.getInstance().level;
        if(level==null||world!=level||!dimension.equals(level.dimension().location().toString()))return 1;
        CompoundTag best=null;double distance=Double.MAX_VALUE;
        for(CompoundTag t:territories){BlockPos base=BlockPos.of(t.getLong("base"));
            if(t.getBoolean("dead")||Math.abs(base.getX()-pos.getX())>t.getInt("radius")||Math.abs(base.getZ()-pos.getZ())>t.getInt("radius"))continue;
            double d=base.distSqr(pos);if(d<distance){distance=d;best=t;}
        }
        if(best==null)return 1;
        double armor=Math.max(1,best.getDouble("armor"));long[] sections=best.getLongArray("scarSections");int[] hits=best.getIntArray("scarHits");
        long section=net.minecraft.core.SectionPos.asLong(pos);for(int i=0;i<Math.min(sections.length,hits.length);i++)if(sections[i]==section)armor+=hits[i]*.25;
        return Math.min(4,armor);
    }
    /** Whether a point lies under (or within) any living ancestral tree's territory. */
    public static boolean underTree(BlockPos pos){
        var level=Minecraft.getInstance().level;
        if(level==null||world!=level||!dimension.equals(level.dimension().location().toString()))return false;
        for(CompoundTag t:territories){
            if(t.getBoolean("dead"))continue;BlockPos base=BlockPos.of(t.getLong("base"));int r=t.getInt("radius")-24;
            if(Math.abs(base.getX()-pos.getX())<=r&&Math.abs(base.getZ()-pos.getZ())<=r)return true;
        }return false;
    }
    /** The seeds of this player's own trees in the current world (only an owner may find a seed). */
    public static List<BlockPos> ownSeeds(UUID owner){
        var level=Minecraft.getInstance().level;List<BlockPos> out=new ArrayList<>();
        if(level==null||world!=level||!dimension.equals(level.dimension().location().toString()))return out;
        for(CompoundTag t:territories)if(t.getUUID("owner").equals(owner)&&!t.getBoolean("dead"))out.add(BlockPos.of(t.getLong("seed")));
        return out;
    }
    public static void receive(CompoundTag tag,boolean open){
        if(tag.contains("ownership")){world=Minecraft.getInstance().level;territories.clear();for(Tag t:tag.getList("ownership",10))territories.add(((CompoundTag)t).copy());placed.clear();for(long p:tag.getLongArray("placed"))placed.add(p);dimension=tag.getString("dimension");}
        if(open)Minecraft.getInstance().setScreen(new AncestralTreeScreen(tag));
        else if(tag.hasUUID("id")&&Minecraft.getInstance().screen instanceof AncestralTreeScreen screen)screen.receive(tag);
    }
}
