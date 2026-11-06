package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server -> client: pocket entries. Amounts are varlongs (up to 2^63 - 1); the prototype is a
 * stack of 1, the only size vanilla's item encoding (a byte) can carry faithfully.
 * reset = this batch starts a fresh index; count 0 = the kind is gone.
 */
public record PocketEntriesPacket(boolean reset, List<Line> lines) {
    public record Line(int id, long count, ItemStack proto) {
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBoolean(reset);
        buf.writeVarInt(lines.size());
        for (Line line : lines) {
            buf.writeVarInt(line.id());
            buf.writeVarLong(line.count());
            buf.writeItem(line.proto());
        }
    }

    public static PocketEntriesPacket decode(FriendlyByteBuf buf) {
        boolean reset = buf.readBoolean();
        int n = buf.readVarInt();
        List<Line> lines = new ArrayList<>(Math.min(n, 4096));
        for (int i = 0; i < n; i++) {
            lines.add(new Line(buf.readVarInt(), buf.readVarLong(), buf.readItem()));
        }
        return new PocketEntriesPacket(reset, lines);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientPocket.accept(this));
    }
}
