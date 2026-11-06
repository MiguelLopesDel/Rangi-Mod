package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.ability.AbilityVariants;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.heart.Hearts;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client -> server: picked a variant of the selected ability on the variant wheel. */
public record SelectVariantPacket(int ability, int variant) {
    /** Variants from here on, for the arms, are the legion's orders (picked on its own wheel). */
    public static final int LEGION_ORDERS = 100;

    public SelectVariantPacket(int variant) { this(-1, variant); }
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(ability);
        buf.writeVarInt(variant);
    }

    public static SelectVariantPacket decode(FriendlyByteBuf buf) {
        return new SelectVariantPacket(buf.readVarInt(), buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !RangiPowers.can(player, RangiPowers.selected(player))) {
            return;
        }
        int target = ability == -1 ? RangiPowers.selected(player).ordinal() : ability;
        // the hand's wheel: what to do with what it holds, past the legion's orders
        if (target == io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS.ordinal() && variant >= 200) {
            if (RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS)) {
                io.github.miguellopesdel.rangi.arms.Grasp.choose(player, variant - 200);
            }
            return;
        }
        // the legion's wheel: its orders come past every technique's number
        if (target == io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS.ordinal() && variant >= LEGION_ORDERS) {
            if (RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS)) {
                io.github.miguellopesdel.rangi.arms.Legion.bid(player, variant - LEGION_ORDERS);
            }
            return;
        }
        if (!io.github.miguellopesdel.rangi.ability.AbilityGroup.select(player, target, variant)) return;
        Hearts.sendState(player);
    }
}
