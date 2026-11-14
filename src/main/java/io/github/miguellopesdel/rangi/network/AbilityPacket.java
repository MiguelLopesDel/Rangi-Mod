package io.github.miguellopesdel.rangi.network;

import io.github.miguellopesdel.rangi.ability.CosmicEyeAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.heart.Hearts;
import io.github.miguellopesdel.rangi.launch.Launch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client -> server: a Rangi ability keybind was pressed. */
public record AbilityPacket(Action action) {
    public enum Action {
        /** Uses the ability selected on the wheel. */
        USE_ABILITY,
        /** Switches the mode of the selected ability. */
        CYCLE_MODE,
        /** R: fire the eye (Cosmic Eye) / let the carried object fall (Launch). */
        SECONDARY,
        /** V let go (abilities that act while V is held: Launch's frozen air). */
        RELEASE_USE
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeEnum(action);
    }

    public static AbilityPacket decode(FriendlyByteBuf buf) {
        return new AbilityPacket(buf.readEnum(Action.class));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !RangiPowers.can(player, RangiPowers.selected(player))) {
            return; // not an ability this player holds
        }
        switch (action) {
            case USE_ABILITY -> use(player);
            case CYCLE_MODE -> {
                io.github.miguellopesdel.rangi.ability.AbilityGroup.cycle(player);
                Hearts.sendState(player);
            }
            case RELEASE_USE -> {
                io.github.miguellopesdel.rangi.arms.Grasp.release(player);
                if (RangiPowers.selected(player) == RangiAbility.LAUNCH) {
                    io.github.miguellopesdel.rangi.launch.AirCuts.release(player);
                }
            }
            case SECONDARY -> {
                // (as with the use: nothing done from the dead or from a spectator)
                if (!player.isAlive() || player.isSpectator()) return;
                switch (RangiPowers.selected(player)) {
                    case LAUNCH -> Launch.release(player);
                    case DIVISION -> io.github.miguellopesdel.rangi.authority.Division.secondary(player);
                    case GERMINATION -> io.github.miguellopesdel.rangi.germination.HyperGermination.secondary(player);
                    case LIMBO -> io.github.miguellopesdel.rangi.limbo.LimboPowers.secondary(player);
                    case HEART -> io.github.miguellopesdel.rangi.heart.Rebirth.request(player);
                    case PRISON -> io.github.miguellopesdel.rangi.authority.Prisons.releaseAll(player);
                    case PASSAGE -> io.github.miguellopesdel.rangi.authority.Passages.close(player);
                    case BLACK_HOLE -> io.github.miguellopesdel.rangi.authority.BlackHoles.collapse(player, true);
                    case HIERARCHY -> io.github.miguellopesdel.rangi.authority.Hierarchy.clear(player);
                    case PERSISTENCE -> io.github.miguellopesdel.rangi.authority.Persistence.release(player);
                    case REVELATION -> io.github.miguellopesdel.rangi.revelation.Revelation.secondary(player);
                    case FIRMAMENT -> io.github.miguellopesdel.rangi.firmament.Firmament.secondary(player);
                    case ARMS -> io.github.miguellopesdel.rangi.arms.ManifestArms.secondary(player);
                    default -> CosmicEyeAbility.fire(player);
                }
            }
        }
    }
    /** Shared dispatch for keyboard and validated voice requests. */
    public static void use(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || !RangiPowers.can(player, RangiPowers.selected(player))) return;
        switch (RangiPowers.selected(player)) {
            case COSMIC_EYE -> CosmicEyeAbility.toggle(player);
            case HEART -> Hearts.use(player);
            case LAUNCH -> Launch.use(player);
            case LIMBO -> io.github.miguellopesdel.rangi.limbo.LimboPowers.use(player);
            case PETRIFY -> { } // the ray is held, see PetrifyFirePacket
            case POCKET -> io.github.miguellopesdel.rangi.pocket.PocketPowers.use(player);
            case LAW -> io.github.miguellopesdel.rangi.law.Laws.toggle(player);
            case PRISON -> io.github.miguellopesdel.rangi.authority.Prisons.use(player);
            case WEIGHT -> io.github.miguellopesdel.rangi.authority.Weight.use(player);
            case PATH -> io.github.miguellopesdel.rangi.authority.ImpossiblePath.toggle(player);
            case PASSAGE -> io.github.miguellopesdel.rangi.authority.Passages.use(player);
            case SUPREMACY -> io.github.miguellopesdel.rangi.authority.Supremacy.use(player);
            case SENTENCE -> io.github.miguellopesdel.rangi.authority.Sentences.use(player);
            case EXCLUSION -> io.github.miguellopesdel.rangi.authority.Exclusion.use(player);
            case BLACK_HOLE -> io.github.miguellopesdel.rangi.authority.BlackHoles.use(player);
            case DIVISION -> io.github.miguellopesdel.rangi.authority.Division.use(player);
            case HIERARCHY -> io.github.miguellopesdel.rangi.authority.Hierarchy.use(player);
            case APPROACH -> io.github.miguellopesdel.rangi.authority.Approach.use(player);
            case GERMINATION -> io.github.miguellopesdel.rangi.authority.Germination.use(player);
            case PERSISTENCE -> io.github.miguellopesdel.rangi.authority.Persistence.use(player);
            case REVELATION -> io.github.miguellopesdel.rangi.revelation.Revelation.use(player);
            case FIRMAMENT -> io.github.miguellopesdel.rangi.firmament.Firmament.use(player);
            case ARMS -> io.github.miguellopesdel.rangi.arms.ManifestArms.use(player);
        }
    }

}
