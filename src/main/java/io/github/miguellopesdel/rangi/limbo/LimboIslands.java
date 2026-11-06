package io.github.miguellopesdel.rangi.limbo;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import io.github.miguellopesdel.rangi.registry.ModWorldgen;

/** Adds islands to already-generated empty chunks, incrementally and without replacing builds. */
public final class LimboIslands {
    private static LevelChunk pending;
    private static int column, scan;
    private LimboIslands() { }
    public static void reset() { pending=null;column=0;scan=0; }
    public static void tick(MinecraftServer server) {
        ServerLevel level=server.getLevel(ModWorldgen.LIMBO);if(level==null||level.players().isEmpty())return;
        LimboRealmData data = LimboRealmData.get(server);
        if(pending!=null) {
            if(pending.getLevel()!=level){pending=null;return;}
            int baseX=pending.getPos().getMinBlockX(),baseZ=pending.getPos().getMinBlockZ();
            for(int n=0;n<8&&column<256;n++,column++) {
                int x=baseX+(column&15),z=baseZ+(column>>4);
                LimboArchitecture.column(x,z,LimboData.origins(),(y,state)->{
                    BlockPos p=new BlockPos(x,y,z);
                    if(y>=level.getMinBuildHeight()&&y<level.getMaxBuildHeight()&&level.getBlockState(p).isAir()
                            &&LimboProtection.allowed(level,p,null)) level.setBlock(p,state,2|16);
                });
            }
            data.islandChunks.put(pending.getPos().toLong(), column);data.setDirty();
            if(column==256){pending=null;}
            return;
        }
        // Scan only already-loaded chunks. Never generate terrain merely to fill the horizon.
        for(var player:level.players())for(int n=0;n<4;n++) {
            int k=Math.floorMod(scan++,33*33),cx=player.chunkPosition().x+k%33-16,cz=player.chunkPosition().z+k/33-16;
            LevelChunk chunk=level.getChunkSource().getChunkNow(cx,cz);if(chunk==null||data.islandChunks.getOrDefault(chunk.getPos().toLong(), -1)==256)continue;
            if(!data.islandChunks.containsKey(chunk.getPos().toLong())) {
                boolean empty=true;for(var section:chunk.getSections())if(!section.hasOnlyAir()){empty=false;break;}
                if(!empty){data.islandChunks.put(chunk.getPos().toLong(),256);data.setDirty();continue;}
            }
            pending=chunk;column=data.islandChunks.getOrDefault(chunk.getPos().toLong(),0);data.islandChunks.put(chunk.getPos().toLong(),column);data.setDirty();return;
        }
    }
    public static void prepareAt(ServerLevel level, BlockPos destination) {
        LevelChunk chunk = level.getChunk(destination.getX() >> 4, destination.getZ() >> 4);
        for (var section : chunk.getSections()) if (!section.hasOnlyAir()) return;
        for (int x = chunk.getPos().getMinBlockX(); x <= chunk.getPos().getMaxBlockX(); x++)
            for (int z = chunk.getPos().getMinBlockZ(); z <= chunk.getPos().getMaxBlockZ(); z++) {
                final int bx = x, bz = z;
                LimboArchitecture.column(x, z, LimboData.origins(), (y, state) -> {
                    BlockPos p = new BlockPos(bx, y, bz);
                    if (y >= level.getMinBuildHeight() && y < level.getMaxBuildHeight() && LimboProtection.allowed(level, p, null)) level.setBlock(p, state, 2|16);
                });
            }
        LimboRealmData data = LimboRealmData.get(level.getServer());data.islandChunks.put(chunk.getPos().toLong(),256);data.setDirty();
    }

    /** Populate the destination island's loaded footprint before the owner arrives. */
    public static BlockPos destination(ServerLevel level,int index) {
        long[] home=LimboData.get(level.getServer()).home();BlockPos anchor=LimboArchitecture.islandAnchor(home,index);
        int top=LimboArchitecture.top(anchor.getX(),anchor.getZ(),LimboData.origins());
        return new BlockPos(anchor.getX(),top==Integer.MIN_VALUE?anchor.getY()+8:top+2,anchor.getZ());
    }
}
