package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.authority.Passages;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Server -> client: every passage mouth in the player's dimension (everyone sees them). */
public record PassageSyncPacket(List<Passages.End> ends) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(ends.size());
        for (Passages.End e : ends) {
            buf.writeResourceKey(e.dimension());
            buf.writeDouble(e.centre().x);
            buf.writeDouble(e.centre().y);
            buf.writeDouble(e.centre().z);
            buf.writeEnum(e.face());
        }
    }

    public static PassageSyncPacket decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 8192);
        List<Passages.End> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new Passages.End(buf.readResourceKey(Registries.DIMENSION),
                    new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), buf.readEnum(Direction.class)));
        }
        return new PassageSyncPacket(list);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientAuthorities.passages(this));
    }
}
