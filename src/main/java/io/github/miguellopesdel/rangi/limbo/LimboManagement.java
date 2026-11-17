package io.github.miguellopesdel.rangi.limbo;

import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.network.PacketDistributor;

import java.io.IOException;
import java.util.*;

/** Command-free management entry point. No client-supplied permission or file path is trusted. */
public final class LimboManagement {
    private static final Map<UUID,Long> LAST=new HashMap<>();
    private LimboManagement() { }
    public static void message(ServerPlayer player,String text){player.displayClientMessage(Component.literal(text),false);}
    public static void reset(){LAST.clear();LimboBlueprints.reset();LimboAtlas.reset();LimboIslands.reset();LimboRealmData.clear();}
    public static void handle(ServerPlayer player,LimboActionPacket request) {
        if(!Limbo.isLimbo(player.level())||!RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.LIMBO))return;
        long tick=player.server.getTickCount();Long last=LAST.put(player.getUUID(),tick);if(last!=null&&tick-last<2)return;
        LimboRealmData data=LimboRealmData.get(player.server);
        if(!data.claim(player)){message(player,"Este Limbo pertence a "+data.ownerName+". Só o dono pode gerenciá-lo.");return;}
        try {
            switch(request.action()) {
                case OPEN,REFRESH -> {send(player,request.text(),request.page(),request.action()==LimboActionPacket.Action.OPEN);return;}
                case TELEPORT -> teleport(player,request.a().getX()+.5,request.a().getY(),request.a().getZ()+.5);
                case ENTITY -> {
                    UUID id=UUID.fromString(request.id());var entry=data.atlas.get(id);var entity=player.serverLevel().getEntity(id);
                    if(entity!=null&&!entity.isRemoved()&&(entity.hasCustomName()||entity instanceof ServerPlayer)){LimboAtlas.remember(data,entity);entry=data.atlas.get(id);}
                    if(entry==null)throw new IllegalArgumentException("Essa entidade não está mais no atlas.");
                    var online=player.server.getPlayerList().getPlayer(id);
                    if(online!=null&&!Limbo.isLimbo(online.level()))throw new IllegalArgumentException("Esse jogador saiu do Limbo.");
                    teleport(player,entry.x(),entry.y(),entry.z());
                }
                case ISLAND -> {
                    BlockPos at=LimboIslands.destination(player.serverLevel(),request.page());
                    LimboIslands.prepareAt(player.serverLevel(),at);
                    teleport(player,at.getX()+.5,at.getY(),at.getZ()+.5);
                }
                case HOME -> Limbo.goHome(player,player.serverLevel());
                case CORNER_A -> {data.cornerA=pointed(player);data.setDirty();}
                case CORNER_B -> {data.cornerB=pointed(player);data.setDirty();}
                case CAPTURE -> {data.cornerA=request.a();data.cornerB=request.b();data.setDirty();LimboBlueprints.capture(player,request.text(),request.a(),request.b(),request.flag(),false);}
                case CAPTURE_MAIN -> {
                    var main=data.main();if(main==null)throw new IllegalArgumentException("Defina a região principal primeiro.");
                    LimboBlueprints.capture(player,request.text().isBlank()?"Base principal":request.text(),main.min(),main.max(),true,data.original.isEmpty());
                }
                case REBUILD_MAIN -> {
                    if(data.original.isEmpty())throw new IllegalArgumentException("Salve primeiro uma versão da base principal para registrar seu estado original.");
                    LimboBlueprints.restore(player,data.original,BlockPos.ZERO);
                }
                case RESTORE,PASTE -> LimboBlueprints.restore(player,request.id(),request.a());
                case PROTECT -> {
                    if(LimboBlueprints.busy())throw new IllegalArgumentException("Aguarde a operação atual.");
                    if(data.regions.size()>=16)throw new IllegalArgumentException("Limite de 16 regiões protegidas.");
                    BlockPos a=LimboBlueprints.min(request.a(),request.b()),b=LimboBlueprints.max(request.a(),request.b());LimboBlueprints.validate(player.serverLevel(),a,b);
                    data.regions.add(new LimboRealmData.Region(UUID.randomUUID().toString(),request.text().isBlank()?"Minha construção":request.text(),a,b,false,false));data.setDirty();
                }
                case DEFINE_MAIN -> {
                    if(LimboBlueprints.busy())throw new IllegalArgumentException("Aguarde a operação atual.");
                    BlockPos a=LimboBlueprints.min(request.a(),request.b()),b=LimboBlueprints.max(request.a(),request.b());LimboBlueprints.validate(player.serverLevel(),a,b);
                    data.regions.removeIf(r->r.id().equals("main"));data.regions.add(0,new LimboRealmData.Region("main","Base principal",a,b,false,false));data.original="";data.setDirty();
                }
                case PERMISSIONS -> data.permissions(request.id(),request.flag(),request.other());
                case DELETE -> {
                    if(LimboBlueprints.busy())throw new IllegalArgumentException("Aguarde a operação atual.");
                    if(request.flag()) {
                        var entry=data.blueprint(request.id());if(entry!=null){
                            // Remove from the catalog only after the world-local files are gone.
                            var path=LimboBlueprints.folder(player.server,entry.id());
                            if(java.nio.file.Files.isDirectory(path))try(var files=java.nio.file.Files.walk(path)){
                                for(var file:files.sorted(Comparator.reverseOrder()).toList())java.nio.file.Files.delete(file);
                            }
                            data.blueprints.remove(entry);if(data.original.equals(entry.id()))data.original="";data.setDirty();
                        }
                    }else if(!request.id().equals("main")){data.regions.removeIf(r->r.id().equals(request.id()));data.setDirty();}
                }
                case CANCEL -> LimboBlueprints.cancel(player);
            }
        }catch(IOException|IllegalArgumentException e){message(player,Objects.toString(e.getMessage(),"Não foi possível concluir a operação."));}
        send(player,"",0,false);
    }
    public static BlockPos pointed(ServerPlayer player) {
        var eye=player.getEyePosition();var hit=io.github.miguellopesdel.rangi.ability.Targeting.clip(player.level(), new ClipContext(eye,eye.add(player.getLookAngle().scale(128)),ClipContext.Block.OUTLINE,ClipContext.Fluid.ANY,player));
        return hit.getType()==HitResult.Type.MISS?player.blockPosition():hit.getBlockPos();
    }
    public static void teleport(ServerPlayer player,double x,double y,double z) {
        ServerLevel level=player.serverLevel();BlockPos pos=BlockPos.containing(x,y,z);
        if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||y<level.getMinBuildHeight()+2||y>level.getMaxBuildHeight()-3||!level.getWorldBorder().isWithinBounds(pos))
            throw new IllegalArgumentException("Destino fora dos limites do Limbo.");
        if (LimboBlueprints.locked(pos)) throw new IllegalArgumentException("Aguarde a operação nesta área antes de se teleportar para dentro dela.");
        // Find headroom locally; never excavate a platform or destroy somebody's construction.
        BlockPos safe=null;
        for(int dy=0;dy<=16;dy++) {
            BlockPos p=pos.above(dy);if(p.getY()>=level.getMaxBuildHeight()-2)break;
            if(level.getBlockState(p).getCollisionShape(level,p).isEmpty()&&level.getBlockState(p.above()).getCollisionShape(level,p.above()).isEmpty()){safe=p;break;}
        }
        if(safe==null)throw new IllegalArgumentException("Destino obstruído: escolha uma posição com espaço para o jogador.");
        player.fallDistance=0;Limbo.teleport(player,level,safe.getX()+.5,safe.getY(),safe.getZ()+.5,player.getYRot(),player.getXRot());
    }
    public static void send(ServerPlayer player,String filter,int page,boolean open) {
        LimboRealmData d=LimboRealmData.get(player.server);if(!d.isOwner(player.getUUID())||!Limbo.isLimbo(player.level()))return;
        CompoundTag t=new CompoundTag();t.putString("owner",d.ownerName);t.putString("progress",LimboBlueprints.progress());t.putBoolean("busy",LimboBlueprints.busy());t.putBoolean("indexing",LimboAtlas.indexing());t.putBoolean("original",!d.original.isEmpty());
        t.putLong("position",player.blockPosition().asLong());
        t.putLong("a",(d.cornerA==null?player.blockPosition():d.cornerA).asLong());t.putLong("b",(d.cornerB==null?player.blockPosition():d.cornerB).asLong());
        ListTag saves=new ListTag();d.blueprints.forEach(b->saves.add(b.tag()));t.put("saves",saves);
        ListTag regions=new ListTag();d.regions.forEach(r->regions.add(r.tag()));t.put("regions",regions);
        String query=filter.toLowerCase(Locale.ROOT);var entities=d.atlas.values().stream().filter(n->n.name().toLowerCase(Locale.ROOT).contains(query)).sorted(Comparator.comparing(LimboRealmData.Named::name).thenComparing(n->n.id().toString())).toList();
        int pages=Math.max(1,(entities.size()+7)/8);page=Math.max(0,Math.min(page,pages-1));t.putInt("page",page);t.putInt("pages",pages);t.putInt("total",entities.size());t.putString("filter",filter);
        ListTag list=new ListTag();for(int i=page*8;i<Math.min(entities.size(),page*8+8);i++) {
            var entry=entities.get(i);CompoundTag n=entry.tag();n.putBoolean("loaded",player.serverLevel().getEntity(entry.id())!=null);list.add(n);
        }t.put("entities",list);
        ListTag islands=new ListTag();for(int i=0;i<8;i++){var at=LimboIslands.destination(player.serverLevel(),i);CompoundTag n=new CompoundTag();n.putInt("index",i);n.putLong("pos",at.asLong());islands.add(n);}t.put("islands",islands);
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(()->player),new LimboStatePacket(t,open));
    }
}
