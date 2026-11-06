package io.github.miguellopesdel.rangi.limbo;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.registry.ModWorldgen;
import net.minecraft.Util;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.zip.InflaterInputStream;
import java.util.zip.GZIPInputStream;

/** Named entities remain discoverable even while their chunks are unloaded. */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class LimboAtlas {
    private static MinecraftServer indexedServer;
    private static final Set<UUID> removed = new HashSet<>();
    private static boolean indexing;
    private LimboAtlas() { }
    public static boolean indexing() { return indexing; }
    public static void reset() { indexedServer=null;removed.clear();indexing=false; }
    public static void tick(MinecraftServer server) {
        if(indexedServer!=server)start(server);
        if(server.getTickCount()%20!=0)return;
        ServerLevel level=server.getLevel(ModWorldgen.LIMBO);if(level==null)return;
        LimboRealmData data=LimboRealmData.get(server);
        for(Entity entity:level.getAllEntities())remember(data,entity);
        // Online players who left the dimension must never remain as stale Limbo targets.
        for(var player:server.getPlayerList().getPlayers())if(!Limbo.isLimbo(player.level())&&data.atlas.remove(player.getUUID())!=null)data.setDirty();
    }
    static void remember(LimboRealmData data,Entity entity) {
        if(entity.isRemoved())return;
        if(!(entity instanceof Player)&&!entity.hasCustomName()){if(data.atlas.remove(entity.getUUID())!=null)data.setDirty();return;}
        var record=new LimboRealmData.Named(entity.getUUID(),entity.getName().getString(),entity.getX(),entity.getY(),entity.getZ(),entity instanceof Player);
        if(!record.equals(data.atlas.put(record.id(),record)))data.setDirty();
        removed.remove(record.id());
    }
    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if(!(event.getLevel() instanceof ServerLevel level)||!Limbo.isLimbo(level))return;
        Entity entity=event.getEntity();var reason=entity.getRemovalReason();
        if(reason!=null&&(reason.shouldDestroy()||reason==Entity.RemovalReason.CHANGED_DIMENSION)) {
            removed.add(entity.getUUID());if(LimboRealmData.get(level.getServer()).atlas.remove(entity.getUUID())!=null)LimboRealmData.get(level.getServer()).setDirty();
        }
    }
    private static void start(MinecraftServer server) {
        indexedServer=server;indexing=true;removed.clear();
        Path folder=server.getWorldPath(LevelResource.ROOT).resolve("dimensions/rangi/limbo/entities");
        CompletableFuture.supplyAsync(()->scan(folder),Util.ioPool()).thenAccept(records->server.execute(()->{
            if(indexedServer!=server)return;
            LimboRealmData data=LimboRealmData.get(server);ServerLevel level=server.getLevel(ModWorldgen.LIMBO);
            for(var record:records)if(!removed.contains(record.id())&&!data.atlas.containsKey(record.id())&&(level==null||level.getEntity(record.id())==null))data.atlas.put(record.id(),record);
            data.setDirty();indexing=false;
        }));
    }
    private static List<LimboRealmData.Named> scan(Path folder) {
        List<LimboRealmData.Named> result=new ArrayList<>();if(!Files.isDirectory(folder))return result;
        try(var paths=Files.list(folder)) {
            for(Path path:paths.filter(p->p.getFileName().toString().endsWith(".mca")).toList()) {
                // Read-only access: never instantiate RegionFile, whose constructor opens a writer.
                try(RandomAccessFile file=new RandomAccessFile(path.toFile(),"r")) {
                    if(file.length()<8192)continue;byte[] header=new byte[4096];file.readFully(header);
                    for(int i=0;i<1024;i++) {
                        int off=((header[i*4]&255)<<16)|((header[i*4+1]&255)<<8)|(header[i*4+2]&255);if(off<2)continue;
                        long position=off*4096L;if(position+5>file.length())continue;file.seek(position);int length=file.readInt();int compression=file.readUnsignedByte();
                        if(length<1||length>16*1024*1024||position+4+length>file.length())continue;
                        byte[] raw=new byte[length-1];file.readFully(raw);InputStream input=new ByteArrayInputStream(raw);
                        if(compression==2)input=new InflaterInputStream(input);else if(compression==1)input=new GZIPInputStream(input);else if(compression!=3)continue;
                        try(DataInputStream in=new DataInputStream(input)) {
                            CompoundTag t=NbtIo.read(in);if(t!=null)for(Tag v:t.getList("Entities",Tag.TAG_COMPOUND))readEntity((CompoundTag)v,result);
                        } catch(IOException|RuntimeException ignored) { /* A live save can replace a chunk during this read; loaded entities are indexed separately. */ }
                    }
                }
            }
        }catch(IOException e){Rangi.LOGGER.warn("Could not finish the Limbo entity atlas scan",e);}
        return result;
    }
    private static void readEntity(CompoundTag t,List<LimboRealmData.Named> out) {
        if(t.hasUUID("UUID")&&t.contains("CustomName",Tag.TAG_STRING)) {
            Component name=Component.Serializer.fromJson(t.getString("CustomName"));ListTag pos=t.getList("Pos",Tag.TAG_DOUBLE);
            if(name!=null&&pos.size()==3)out.add(new LimboRealmData.Named(t.getUUID("UUID"),name.getString(),pos.getDouble(0),pos.getDouble(1),pos.getDouble(2),false));
        }
        for(Tag passenger:t.getList("Passengers",Tag.TAG_COMPOUND))readEntity((CompoundTag)passenger,out);
    }
}
