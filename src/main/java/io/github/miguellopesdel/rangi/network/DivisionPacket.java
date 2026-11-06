package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.UUID;
import java.util.function.Supplier;

/** The UUID prevents an old tracking entry from dividing a different entity that reused its ID. */
public record DivisionPacket(int entityId,UUID uuid,boolean on,int elapsed,int remaining) {
    public void encode(FriendlyByteBuf buf){buf.writeVarInt(entityId);buf.writeUUID(uuid);buf.writeBoolean(on);buf.writeVarInt(elapsed);buf.writeVarInt(remaining);}
    public static DivisionPacket decode(FriendlyByteBuf buf){return new DivisionPacket(buf.readVarInt(),buf.readUUID(),buf.readBoolean(),buf.readVarInt(),buf.readVarInt());}
    public void handle(Supplier<NetworkEvent.Context> ctx){DistExecutor.unsafeRunWhenOn(Dist.CLIENT,()->()->io.github.miguellopesdel.rangi.client.ClientBodyDivision.update(this));}
}
