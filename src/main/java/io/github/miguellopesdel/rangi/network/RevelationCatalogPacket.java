package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

/** Server -> caster: opens the Revelation search, with what only the server knows. */
public record RevelationCatalogPacket(int kind, List<ResourceLocation> structures, List<ResourceLocation> naturalMobs,
                                      List<ResourceLocation> droppedItems, List<ResourceLocation> players, List<String> playerNames) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(kind);
        buf.writeCollection(structures, FriendlyByteBuf::writeResourceLocation);
        buf.writeCollection(naturalMobs, FriendlyByteBuf::writeResourceLocation);
        buf.writeCollection(droppedItems, FriendlyByteBuf::writeResourceLocation);
        buf.writeCollection(players, FriendlyByteBuf::writeResourceLocation);
        buf.writeCollection(playerNames, FriendlyByteBuf::writeUtf);
    }

    public static RevelationCatalogPacket decode(FriendlyByteBuf buf) {
        return new RevelationCatalogPacket(buf.readVarInt(), buf.readList(FriendlyByteBuf::readResourceLocation),
                buf.readList(FriendlyByteBuf::readResourceLocation), buf.readList(FriendlyByteBuf::readResourceLocation),
                buf.readList(FriendlyByteBuf::readResourceLocation), buf.readList(FriendlyByteBuf::readUtf));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientRevelation.open(this));
    }
}
