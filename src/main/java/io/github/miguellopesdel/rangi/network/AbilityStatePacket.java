package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.client.ClientAbilityState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> client: selected ability, modes and heart bond counts (for the HUD and the wheel). */
public record AbilityStatePacket(int selected, int granted, int eyeMode, int heartMode, int launchMode, int bearers, int ownedBearers, int petrifyMode, int lawRule, int[] modes,
                                 boolean timeFlight) {
    public AbilityStatePacket(int selected, int granted, int eyeMode, int heartMode, int launchMode, int bearers, int ownedBearers, int petrifyMode, int lawRule, int[] modes) {
        this(selected, granted, eyeMode, heartMode, launchMode, bearers, ownedBearers, petrifyMode, lawRule, modes, false);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(selected);
        buf.writeVarInt(granted);
        buf.writeVarInt(eyeMode);
        buf.writeVarInt(heartMode);
        buf.writeVarInt(launchMode);
        buf.writeVarInt(bearers);
        buf.writeVarInt(ownedBearers);
        buf.writeVarInt(petrifyMode);
        buf.writeVarInt(lawRule);
        buf.writeVarIntArray(modes);
        buf.writeBoolean(timeFlight);
    }

    public static AbilityStatePacket decode(FriendlyByteBuf buf) {
        return new AbilityStatePacket(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarIntArray(64), buf.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientAbilityState.update(this));
    }
}
