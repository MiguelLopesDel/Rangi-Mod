package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.client.LimboManagementScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

public record LimboStatePacket(CompoundTag state,boolean open) {
    public void encode(FriendlyByteBuf buf){buf.writeNbt(state);buf.writeBoolean(open);}
    public static LimboStatePacket decode(FriendlyByteBuf buf){CompoundTag state=buf.readNbt();return new LimboStatePacket(state==null?new CompoundTag():state,buf.readBoolean());}
    public void handle(Supplier<NetworkEvent.Context> context){DistExecutor.unsafeRunWhenOn(Dist.CLIENT,()->()->LimboManagementScreen.receive(state,open));}
}
