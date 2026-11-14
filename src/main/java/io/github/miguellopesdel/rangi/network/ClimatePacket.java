package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.impact.Climate;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

/** To a client: the dust of great strikes over the world it is in (where, how much energy, the tick each struck). */
public record ClimatePacket(double[] x, double[] z, double[] energy, long[] start) {
    public static ClimatePacket of(List<Climate.Spot> spots) {
        int n = spots.size();
        double[] x = new double[n], z = new double[n], e = new double[n];
        long[] s = new long[n];
        for (int i = 0; i < n; i++) {
            x[i] = spots.get(i).x();
            z[i] = spots.get(i).z();
            e[i] = spots.get(i).energy();
            s[i] = spots.get(i).start();
        }
        return new ClimatePacket(x, z, e, s);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(x.length);
        for (int i = 0; i < x.length; i++) {
            buf.writeDouble(x[i]);
            buf.writeDouble(z[i]);
            buf.writeDouble(energy[i]);
            buf.writeLong(start[i]);
        }
    }

    public static ClimatePacket decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 4096);
        double[] x = new double[n], z = new double[n], e = new double[n];
        long[] s = new long[n];
        for (int i = 0; i < n; i++) {
            x[i] = buf.readDouble();
            z[i] = buf.readDouble();
            e[i] = buf.readDouble();
            s[i] = buf.readLong();
        }
        return new ClimatePacket(x, z, e, s);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientClimate.accept(this));
    }
}
