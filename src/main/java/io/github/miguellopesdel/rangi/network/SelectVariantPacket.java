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
    /** The arms' postures, turned on or off (legion, parrying, lifting: see PostureWheelScreen). */
    public static final int POSTURES = 700;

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
        // building: in what shape (800 on)
        if (target == io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS.ordinal() && variant >= 800) {
            if (RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS))
                io.github.miguellopesdel.rangi.arms.Build.choose(player, variant - 800);
            return;
        }
        // the arms' postures, whatever is chosen (700 on)
        if (target == io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS.ordinal() && variant >= POSTURES) {
            if (RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS)) {
                switch (variant - POSTURES) {
                    case 0 -> io.github.miguellopesdel.rangi.arms.Legion.toggle(player);
                    case 1 -> io.github.miguellopesdel.rangi.arms.Parry.toggle(player);
                    case 2 -> io.github.miguellopesdel.rangi.arms.Lift.toggle(player);
                    case 3 -> io.github.miguellopesdel.rangi.arms.Postures.toggle(player, io.github.miguellopesdel.rangi.arms.Postures.SHIELD);
                    case 4 -> io.github.miguellopesdel.rangi.arms.Postures.toggle(player, io.github.miguellopesdel.rangi.arms.Postures.MAGNET);
                    case 5 -> io.github.miguellopesdel.rangi.arms.Postures.toggle(player, io.github.miguellopesdel.rangi.arms.Postures.PLATFORM);
                    case 10, 11, 12 -> io.github.miguellopesdel.rangi.arms.Gestures.play(player, variant - POSTURES - 10);
                    default -> { }
                }
            }
            return;
        }
        // digging: in what shape (600 on)
        if (target == io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS.ordinal() && variant >= 600) {
            if (RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS))
                io.github.miguellopesdel.rangi.arms.Excavate.choose(player, variant - 600);
            return;
        }
        // tearing up the world: how much is taken (500 on), and what is done with what is held (400 on)
        if (target == io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS.ordinal() && variant >= 400) {
            if (RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS)) {
                if (variant >= 500) io.github.miguellopesdel.rangi.arms.Uproot.chooseScope(player, variant - 500);
                else io.github.miguellopesdel.rangi.arms.Uproot.choose(player, variant - 400);
            }
            return;
        }
        // the prospecting hand's wheel: what to go after, past the hand's
        if (target == io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS.ordinal() && variant >= 300) {
            if (RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS)) {
                io.github.miguellopesdel.rangi.arms.Prospect.choose(player, variant - 300);
            }
            return;
        }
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
