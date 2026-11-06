package io.github.miguellopesdel.rangi.germination;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.damagesource.DamageSource;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Encounter proxy for bosses that exclusively select players; damage reaches the living tree. */
public final class AncestralDecoy extends ServerPlayer {
    private static final Map<UUID,AncestralDecoy> ACTIVE=new HashMap<>();
    private final AncestralEntity body;
    private long expires;
    private AncestralDecoy(AncestralEntity body){
        super(((ServerLevel)body.level()).getServer(),(ServerLevel)body.level(),new GameProfile(UUID.nameUUIDFromBytes(("rangi:ancestral-proxy/"+body.getUUID()).getBytes(StandardCharsets.UTF_8)),"AncestralRoot"));
        this.body=body;new Silent(server,this);setSilent(true);setNoGravity(true);noPhysics=true;
    }
    public static AncestralDecoy touch(AncestralEntity body){
        AncestralDecoy proxy=ACTIVE.get(body.getUUID());
        if(proxy==null||proxy.isRemoved()){
            proxy=new AncestralDecoy(body);proxy.follow();((ServerLevel)body.level()).addFreshEntity(proxy);ACTIVE.put(body.getUUID(),proxy);
        }
        proxy.expires=body.level().getGameTime()+60;return proxy;
    }
    private void follow(){absMoveTo(body.getX(),body.getY(),body.getZ(),body.getYRot(),body.getXRot());if(isAddedToWorld())serverLevel().getChunkSource().move(this);}
    @Override public void tick(){
        if(body.isRemoved()||!body.isAlive()||body.level()!=level()||level().getGameTime()>expires){ACTIVE.remove(body.getUUID());discard();return;}
        follow();
    }
    @Override public boolean hurt(DamageSource source,float amount){
        if(source.getEntity() instanceof AncestralEntity||body.invulnerableTime>0)return false;
        return body.hurt(source,amount);
    }
    public static void clear(){for(var proxy:java.util.List.copyOf(ACTIVE.values()))proxy.discard();ACTIVE.clear();}
    @Override public void remove(net.minecraft.world.entity.Entity.RemovalReason reason){if(body!=null)ACTIVE.remove(body.getUUID(),this);super.remove(reason);}
    @Override public boolean isPickable(){return false;}
    @Override public void die(DamageSource source){discard();}
    @Override public boolean broadcastToPlayer(ServerPlayer player){return false;}
    private static final class Silent extends ServerGamePacketListenerImpl {
        Silent(MinecraftServer server,ServerPlayer player){super(server,new Connection(PacketFlow.SERVERBOUND),player);}
        @Override public void send(Packet<?> packet){}
        @Override public void send(Packet<?> packet,PacketSendListener listener){}
    }
}
