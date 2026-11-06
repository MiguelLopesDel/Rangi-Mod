package io.github.miguellopesdel.rangi.network;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;
public record AncestralStatePacket(CompoundTag data,boolean open){
    public void encode(FriendlyByteBuf buf){buf.writeNbt(data);buf.writeBoolean(open);}
    public static AncestralStatePacket decode(FriendlyByteBuf buf){CompoundTag tag=buf.readNbt();return new AncestralStatePacket(tag==null?new CompoundTag():tag,buf.readBoolean());}
    public void handle(Supplier<NetworkEvent.Context> ctx){DistExecutor.unsafeRunWhenOn(Dist.CLIENT,()->()->io.github.miguellopesdel.rangi.client.AncestralClientState.receive(data,open));}
}
