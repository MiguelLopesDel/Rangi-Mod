package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

/** Server -> caster: what the server knows about one search entry (shown in the side panel). */
public record RevelationInfoPacket(int kind, ResourceLocation id, List<Component> lines) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(kind);
        buf.writeResourceLocation(id);
        buf.writeCollection(lines, FriendlyByteBuf::writeComponent);
    }

    public static RevelationInfoPacket decode(FriendlyByteBuf buf) {
        return new RevelationInfoPacket(buf.readVarInt(), buf.readResourceLocation(), buf.readList(FriendlyByteBuf::readComponent));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientRevelation.info(this));
    }
}
