package io.github.miguellopesdel.rangi.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> caster: where the Revelation guide points (an empty label clears it). */
public record RevelationGuidePacket(ResourceLocation dimension, Vec3 pos, Component label, boolean exact) {
    public static RevelationGuidePacket clear() {
        return new RevelationGuidePacket(new ResourceLocation("overworld"), Vec3.ZERO, Component.empty(), false);
    }

    public boolean clears() {
        return label.getString().isEmpty();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeResourceLocation(dimension);
        buf.writeDouble(pos.x);
        buf.writeDouble(pos.y);
        buf.writeDouble(pos.z);
        buf.writeComponent(label);
        buf.writeBoolean(exact);
    }

    public static RevelationGuidePacket decode(FriendlyByteBuf buf) {
        return new RevelationGuidePacket(buf.readResourceLocation(), new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                buf.readComponent(), buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> io.github.miguellopesdel.rangi.client.ClientRevelation.guide(this));
    }
}
