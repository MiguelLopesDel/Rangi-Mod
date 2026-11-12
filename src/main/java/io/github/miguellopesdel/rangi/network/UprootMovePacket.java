package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Where a torn-up piece is this tick and how it is turned and sized; how hard the ground shook (0
 * not at all); while it is only held, what is to be done with it (else -1); how far it has got
 * (the server's stage); how grown its hands are; and whether they have let go of it.
 */
public record UprootMovePacket(int owner, Vec3 pos, float yaw, float pitch, float roll, float scale, float kick, int fate,
                               int stage, float grow, boolean released) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(owner);
        buf.writeDouble(pos.x);
        buf.writeDouble(pos.y);
        buf.writeDouble(pos.z);
        buf.writeFloat(yaw);
        buf.writeFloat(pitch);
        buf.writeFloat(roll);
        buf.writeFloat(scale);
        buf.writeFloat(kick);
        buf.writeVarInt(fate + 1);
        buf.writeVarInt(stage);
        buf.writeFloat(grow);
        buf.writeBoolean(released);
    }

    public static UprootMovePacket decode(FriendlyByteBuf buf) {
        return new UprootMovePacket(buf.readVarInt(), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readVarInt() - 1,
                buf.readVarInt(), buf.readFloat(), buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientUproot.move(this));
    }
}
