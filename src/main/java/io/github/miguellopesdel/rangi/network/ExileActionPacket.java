package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.limbo.LimboExiles;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/** Client -> server: something asked of the exile screen. */
public record ExileActionPacket(Action action, UUID id) {
    public enum Action { REFRESH, VISIT, BRING, BRING_ALL }

    private static final UUID NONE = new UUID(0, 0);

    public static ExileActionPacket of(Action action) {
        return new ExileActionPacket(action, NONE);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeEnum(action);
        buf.writeUUID(id);
    }

    public static ExileActionPacket decode(FriendlyByteBuf buf) {
        return new ExileActionPacket(buf.readEnum(Action.class), buf.readUUID());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !RangiPowers.can(player, RangiAbility.LIMBO)) return;
        // (the list may be looked at from anywhere; going and bringing only by one alive and in play)
        if (action != Action.REFRESH && (!player.isAlive() || player.isSpectator())) return;
        switch (action) {
            case REFRESH -> LimboExiles.sendList(player);
            case VISIT -> LimboExiles.visit(player, id);
            case BRING -> {
                LimboExiles.bring(player, id);
                LimboExiles.sendList(player);
            }
            case BRING_ALL -> io.github.miguellopesdel.rangi.limbo.LimboPowers.secondaryBringAll(player);
        }
    }
}
