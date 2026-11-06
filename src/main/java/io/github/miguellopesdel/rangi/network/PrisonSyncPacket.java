package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Server -> owner: the boxes of their prisons (only the owner ever sees them). */
public record PrisonSyncPacket(List<AABB> boxes) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(boxes.size());
        for (AABB b : boxes) {
            buf.writeDouble(b.minX); buf.writeDouble(b.minY); buf.writeDouble(b.minZ);
            buf.writeDouble(b.maxX); buf.writeDouble(b.maxY); buf.writeDouble(b.maxZ);
        }
    }

    public static PrisonSyncPacket decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 4096);
        List<AABB> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new AABB(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble()));
        }
        return new PrisonSyncPacket(list);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientAuthorities.prisons(this));
    }
}
