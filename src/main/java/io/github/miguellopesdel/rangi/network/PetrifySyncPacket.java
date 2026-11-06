package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> client: the stone seeds on a body (x, y, z, radius per seed; empty = flesh again). */
public record PetrifySyncPacket(int entityId, float[] seeds) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeVarInt(seeds.length);
        for (float f : seeds) {
            buf.writeFloat(f);
        }
    }

    public static PetrifySyncPacket decode(FriendlyByteBuf buf) {
        int id = buf.readVarInt();
        int n = Math.min(buf.readVarInt(), 64);
        float[] seeds = new float[n];
        for (int i = 0; i < n; i++) {
            seeds[i] = buf.readFloat();
        }
        return new PetrifySyncPacket(id, seeds);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientPetrify.sync(this));
    }
}
