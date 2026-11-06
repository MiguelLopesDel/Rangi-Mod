package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.arms.Legion;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Where a legion's arms are now (or that it is gone): what it is bid to do, how far grown, and
 * for each arm where its pool and its hand are (about the legion's middle) and how its hand is.
 */
public record LegionPacket(int owner, boolean present, int behavior, float grow, Vec3 anchor, float[] arms, int[] captives) {
    public static LegionPacket of(int owner, Object host, float grow) {
        Vec3 anchor = Legion.anchorOf(host);
        return new LegionPacket(owner, true, Legion.behaviorOf(host), grow, anchor, Legion.snapshot(host, anchor), Legion.captives(host));
    }

    public static LegionPacket gone(int owner) {
        return new LegionPacket(owner, false, 0, 0, Vec3.ZERO, new float[0], new int[0]);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(owner);
        buf.writeBoolean(present);
        if (!present) return;
        buf.writeVarInt(behavior);
        buf.writeFloat(grow);
        buf.writeDouble(anchor.x);
        buf.writeDouble(anchor.y);
        buf.writeDouble(anchor.z);
        buf.writeVarInt(arms.length);
        for (float f : arms) buf.writeFloat(f);
        buf.writeVarIntArray(captives);
    }

    public static LegionPacket decode(FriendlyByteBuf buf) {
        int owner = buf.readVarInt();
        if (!buf.readBoolean()) return gone(owner);
        int behavior = buf.readVarInt();
        float grow = buf.readFloat();
        Vec3 anchor = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
        int n = Math.min(buf.readVarInt(), 4096);
        float[] arms = new float[n];
        for (int i = 0; i < n; i++) arms[i] = buf.readFloat();
        return new LegionPacket(owner, true, behavior, grow, anchor, arms, buf.readVarIntArray(Legion.COUNT));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientLegion.accept(this));
    }
}
