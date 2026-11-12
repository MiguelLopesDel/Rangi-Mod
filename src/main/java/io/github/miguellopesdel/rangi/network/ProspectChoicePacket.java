package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.arms.Prospect;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Client -> server: the blocks chosen for the prospecting arms (in the order chosen), and whether that order is their priority. */
public record ProspectChoicePacket(List<ResourceLocation> blocks, boolean priority) {
    /** More than anyone would choose at once. */
    private static final int MOST = 64;

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(Math.min(blocks.size(), MOST));
        for (int i = 0; i < Math.min(blocks.size(), MOST); i++) buf.writeResourceLocation(blocks.get(i));
        buf.writeBoolean(priority);
    }

    public static ProspectChoicePacket decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), MOST);
        List<ResourceLocation> blocks = new ArrayList<>(n);
        for (int i = 0; i < n; i++) blocks.add(buf.readResourceLocation());
        return new ProspectChoicePacket(blocks, buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null && !blocks.isEmpty()) Prospect.chooseBlocks(player, blocks, priority);
    }
}
