package io.github.miguellopesdel.rangi.network;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
public record AncestralActionPacket(UUID tree,int action,int value){
    public void encode(FriendlyByteBuf buf){buf.writeUUID(tree);buf.writeVarInt(action);buf.writeVarInt(value);}
    public static AncestralActionPacket decode(FriendlyByteBuf buf){return new AncestralActionPacket(buf.readUUID(),buf.readVarInt(),buf.readVarInt());}
    public void handle(Supplier<NetworkEvent.Context> ctx){var p=ctx.get().getSender();if(p!=null)io.github.miguellopesdel.rangi.germination.AncestralManagement.action(p,tree,action,value);}
}
