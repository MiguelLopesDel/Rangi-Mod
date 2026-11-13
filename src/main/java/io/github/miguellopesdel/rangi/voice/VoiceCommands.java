package io.github.miguellopesdel.rangi.voice;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.*;
import io.github.miguellopesdel.rangi.arms.*;
import io.github.miguellopesdel.rangi.heart.Hearts;
import io.github.miguellopesdel.rangi.network.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import java.util.*;

/** The server owns interpretation, grants, target identity and command expiry. */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class VoiceCommands {
    private record Session(long id, ServerPlayer player, Object level, RangiAbility selected,
                           int mode, Object piece, Object victim, boolean selectable, boolean grasp, boolean legion) {
        boolean current(ServerPlayer p) {
            return player == p && level == p.level() && p.isAlive() && !p.isSpectator()
                    && selected == RangiPowers.selected(p) && mode == AbilityVariants.current(p, selected)
                    && piece == Uproot.voiceContext(p) && victim == Grasp.voiceContext(p)
                    && selectable == Uproot.selectable(p) && grasp == Grasp.holding(p) && legion == Legion.active(p);
        }
    }
    private static final VoiceRecordings<Session> SESSIONS = new VoiceRecordings<>();
    private static void reply(ServerPlayer p, long id, String key, String detail, int scope) {
        VoiceDiagnostics.event("server", id, "result", "actor", p.getId(), "outcome", key, "detail", detail, "scope", scope);
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new VoiceResultPacket(id, key, detail, scope));
    }
    public static void handle(ServerPlayer p, VoiceCommandPacket packet) {
        try { process(p, packet); }
        catch (RuntimeException e) { VoiceDiagnostics.exception("server", packet.recording(), "dispatch", e); throw e; }
    }
    private static void process(ServerPlayer p, VoiceCommandPacket packet) {
        VoiceDiagnostics.event("server", packet.recording(), "packet_received", "actor", p.getId(), "action", packet.action(),
                "text", packet.text(), "allowExecution", packet.allowExecution());
        long now = System.nanoTime();
        if (packet.action() == VoiceCommandPacket.CANCEL) {
            SESSIONS.cancel(p.getUUID(), packet.recording());
            return;
        }
        if (packet.action() == VoiceCommandPacket.BEGIN) {
            if (!p.isAlive() || p.isSpectator() || RangiPowers.grantedMask(p) == 0) {
                VoiceDiagnostics.event("server", packet.recording(), "rejected", "reason", !p.isAlive() ? "player_dead" : p.isSpectator() ? "spectator" : "no_granted_abilities");
                return;
            }
            var selected = RangiPowers.selected(p);
            boolean accepted = SESSIONS.begin(p.getUUID(), packet.recording(), now, new Session(packet.recording(), p, p.level(), selected,
                    AbilityVariants.current(p, selected), Uproot.voiceContext(p), Grasp.voiceContext(p),
                    Uproot.selectable(p), Grasp.holding(p), Legion.active(p)));
            VoiceDiagnostics.event("server", packet.recording(), "recording_ticket", "accepted", accepted,
                    "reason", accepted ? "" : "rate_limited", "selectedAbility", selected.name(),
                    "selectedVariant", AbilityVariants.current(p, selected), "grants", RangiPowers.grantedMask(p),
                    "uproot", Uproot.selectable(p), "grasp", Grasp.holding(p), "legion", Legion.active(p));
            return;
        }
        if (packet.action() != VoiceCommandPacket.FINISH) return;
        String rejection = VoiceDiagnostics.enabled() ? SESSIONS.rejectionReason(p.getUUID(), packet.recording(), now, v -> v.current(p)) : "";
        Session s = SESSIONS.take(p.getUUID(), packet.recording(), now, v -> v.current(p));
        if (s == null) { VoiceDiagnostics.event("server", packet.recording(), "rejected", "reason", rejection,
                "currentAbility", RangiPowers.selected(p).name(), "currentVariant", AbilityVariants.current(p, RangiPowers.selected(p)),
                "uproot", Uproot.selectable(p), "grasp", Grasp.holding(p), "legion", Legion.active(p),
                "alive", p.isAlive(), "spectator", p.isSpectator()); reply(p, packet.recording(), "rangi.voice.stale", "", -1); return; }
        var options = VoiceOptions.catalog(RangiPowers.grantedMask(p), s.selectable, Uproot.holding(p), s.grasp, s.legion);
        var result = VoiceInterpreter.resolve(packet.text(), options, packet.allowExecution());
        VoiceDiagnostics.interpretation("server", packet.recording(), "authoritative", packet.text(), result);
        if (!result.accepted()) { reply(p, s.id, result.error(), "", -1); return; }
        var intent = result.intent(); var o = intent.option();
        if (o.ability() >= 0 && !RangiPowers.can(p, RangiAbility.byId(o.ability()))) {
            VoiceDiagnostics.event("server", s.id, "rejected", "reason", "ability_permission_denied", "ability", o.ability()); return;
        }
        if (intent.turn() != VoiceInterpreter.Switch.NONE) {
            boolean off = intent.turn() == VoiceInterpreter.Switch.OFF;
            boolean turned = off ? turnOff(p, o) : turnOn(p, o);
            Hearts.sendState(p);
            VoiceDiagnostics.event("server", s.id, off ? "turned_off" : "turned_on", "label", o.label(), "done", turned);
            reply(p, s.id, turned ? off ? "rangi.voice.turned_off" : "rangi.voice.turned_on" : "rangi.voice.unavailable", o.label(), -1);
            return;
        }
        boolean done = true; int scope = -1;
        switch (o.kind()) {
            case CANCEL -> { reply(p, s.id, "rangi.voice.cancelled", "", -1); return; }
            case HELP -> {
                String help = String.join(", ", options.stream().sorted(Comparator.comparingInt(candidate -> candidate.kind() != VoiceInterpreter.Kind.ABILITY ? 0 : candidate.ability() == s.selected.ordinal() ? 1 : 2)).map(VoiceInterpreter.Option::label).distinct().toList());
                reply(p, s.id, "rangi.voice.help", help.substring(0, Math.min(500, help.length())), -1); return;
            }
            case ABILITY -> {
                int mode = o.value() < 0 ? AbilityVariants.current(p, RangiAbility.byId(o.ability())) : o.value();
                done = select(p, o.ability(), mode);
                if (done && intent.execute()) done = use(p);
            }
            case UPROOT_FATE -> {
                done = s.selectable && (!intent.execute() || Uproot.holding(p)) && select(p, RangiAbility.ARMS.ordinal(), 7) && Uproot.selectFate(p, o.value());
                if (done && intent.execute()) Uproot.choose(p, o.value());
            }
            case GRASP_FATE -> {
                done = s.grasp && select(p, RangiAbility.ARMS.ordinal(), 4) && Grasp.selectFate(p, o.value());
                if (done && intent.execute()) Grasp.choose(p, o.value());
            }
            case SCOPE -> {
                done = !s.selectable && !s.grasp && select(p, RangiAbility.ARMS.ordinal(), 7);
                if (done) { Uproot.chooseScope(p, o.value()); scope = o.value(); if (intent.execute()) done = use(p); }
            }
            case NEARER -> { done = Uproot.holding(p) && RangiPowers.can(p, RangiAbility.ARMS); if (done) Uproot.reach(p, 1 / 1.15F); }
            case FARTHER -> { done = Uproot.holding(p) && RangiPowers.can(p, RangiAbility.ARMS); if (done) Uproot.reach(p, 1.15F); }
            case TURN -> { done = Uproot.holding(p) && RangiPowers.can(p, RangiAbility.ARMS); if (done) Uproot.turn(p); }
            case ORDER -> {
                done = select(p, RangiAbility.ARMS.ordinal(), ManifestArms.LEGION) && Legion.selectVoiceOrder(p, o.value());
                if (done && intent.execute()) {
                    if (Legion.active(p)) Legion.executeVoiceOrder(p); else done = use(p);
                }
            }
            case USE -> { done = intent.execute() && RangiPowers.can(p, s.selected); if (done) done = use(p); }
            case STOP -> done = stop(p);
            // (with the bag's power, the bag; otherwise one's own inventory, opened on one's own side)
            case INVENTORY -> done = RangiPowers.can(p, RangiAbility.POCKET)
                    && select(p, RangiAbility.POCKET.ordinal(), AbilityVariants.current(p, RangiAbility.POCKET)) && use(p);
        }
        VoiceDiagnostics.event("server", s.id, "dispatch_result", "succeeded", done, "kind", o.kind().name(),
                "ability", o.ability(), "variant", o.value(), "label", o.label(), "execute", intent.execute(),
                "reason", done ? "" : "action_unavailable");
        Hearts.sendState(p);
        boolean selectedOnly = !intent.execute() && switch (o.kind()) {
            case ABILITY, UPROOT_FATE, GRASP_FATE, SCOPE, ORDER -> true;
            default -> false;
        };
        String feedback = selectedOnly ? switch (o.kind()) {
            case ORDER -> Legion.active(p) ? "rangi.voice.order_selected" : "rangi.voice.order_prepared";
            case UPROOT_FATE -> Uproot.holding(p) ? "rangi.voice.fate_selected" : "rangi.voice.fate_prepared";
            case GRASP_FATE -> "rangi.voice.fate_selected";
            default -> "rangi.voice.selected";
        } : intent.execute() ? "rangi.voice.executed" : "rangi.voice.applied";
        reply(p, s.id, done ? feedback : "rangi.voice.unavailable", o.label(), scope);
    }
    /**
     * "Stop", as what the arms are about just now has it: a standing legion stands still; a dig stops; lifting
     * hands set their rider down. False if they are about none of these.
     */
    private static boolean stop(ServerPlayer p) {
        if (!RangiPowers.can(p, RangiAbility.ARMS)) return false;
        if (Legion.active(p)) {
            Legion.bid(p, Legion.Behavior.STILL.ordinal());
            return true;
        }
        if (Excavate.digging(p)) {
            Excavate.use(p);
            return true;
        }
        if (Lift.active(p)) {
            Lift.stop(p);
            return true;
        }
        return false;
    }

    /** The arms' technique (by the option said), or -1 for the arms as a whole, or -2 if it is not of the arms. */
    private static int armsMode(VoiceInterpreter.Option o) {
        if (o.kind() == VoiceInterpreter.Kind.ORDER) return ManifestArms.LEGION;
        return o.ability() == RangiAbility.ARMS.ordinal() ? o.value() : -2;
    }

    private static boolean dome(int order) {
        return order == Legion.Behavior.BARRIER.ordinal() || order == Legion.Behavior.CLOSED.ordinal();
    }

    private static boolean legionMode(int mode) {
        return mode == ManifestArms.LEGION || mode == ManifestArms.REARGUARD || mode == ManifestArms.BEATDOWN;
    }

    /** Said to be turned off: whatever of the arms that is, put away or stopped (already off: so be it). */
    private static boolean turnOff(ServerPlayer p, VoiceInterpreter.Option o) {
        int mode = armsMode(o);
        if (mode == -2 || !RangiPowers.can(p, RangiAbility.ARMS)) return false;
        if (mode == -1) {
            ManifestArms.dismiss(p);
            if (Excavate.digging(p)) Excavate.use(p);
            return true;
        }
        // an order said to be off ("tirar a cúpula", "desativar escudo"): the legion leaves it and keeps watch instead,
        // still risen; the dome, open or shut, is one thing to take down whichever was named
        if (o.kind() == VoiceInterpreter.Kind.ORDER) {
            int now = Legion.order(p);
            if (now >= 0 && (now == o.value() || dome(now) && dome(o.value()))) Legion.bid(p, Legion.Behavior.GUARD.ordinal());
            return true;
        }
        if (legionMode(mode)) {
            Legion.dismiss(p);
            return true;
        }
        switch (mode) {
            case ManifestArms.PARRY -> { if (Parry.on(p)) Parry.toggle(p); }
            case 5 -> Lift.stop(p);
            case ManifestArms.EXCAVATE -> { if (Excavate.digging(p)) Excavate.use(p); }
            case 4 -> Grasp.dismiss(p);
            case 6 -> Prospect.dismiss(p);
            case 7 -> Uproot.dismiss(p);
            default -> { return false; }
        }
        return true;
    }

    /** Said to be turned on: chosen and carried out, unless it is on already (turning on never turns it off). */
    private static boolean turnOn(ServerPlayer p, VoiceInterpreter.Option o) {
        int mode = armsMode(o);
        if (mode == ManifestArms.PARRY) {
            if (!Parry.on(p)) Parry.toggle(p);
            return true;
        }
        if (legionMode(mode) && Legion.active(p) && o.kind() == VoiceInterpreter.Kind.ABILITY) return true;
        if (mode == 5 && Lift.active(p)) return true;
        if (o.kind() == VoiceInterpreter.Kind.ORDER) {
            if (!select(p, RangiAbility.ARMS.ordinal(), ManifestArms.LEGION) || !Legion.selectVoiceOrder(p, o.value())) return false;
            if (Legion.active(p)) {
                Legion.executeVoiceOrder(p);
                return true;
            }
            return use(p);
        }
        int ability = o.ability(), chosen = o.value() < 0 ? AbilityVariants.current(p, RangiAbility.byId(ability)) : o.value();
        return select(p, ability, chosen) && use(p);
    }

    private static boolean select(ServerPlayer p, int ability, int mode) {
        if (!AbilityGroup.validChoice(RangiPowers.grantedMask(p), ability, mode)) return false;
        if (ability == RangiAbility.ARMS.ordinal()) {
            // B changes held-object fates, so cycling B cannot select an arms technique safely.
            RangiPowers.select(p, RangiAbility.ARMS);
            RangiPowers.setMode(p, RangiAbility.ARMS, mode);
            return true;
        }
        return AbilityGroup.select(p, ability, mode);
    }
    private static boolean use(ServerPlayer p) {
        if (RangiPowers.selected(p) == RangiAbility.PETRIFY) {
            if (RangiPowers.petrifyMode(p).held()) return false;
            io.github.miguellopesdel.rangi.petrify.Petrify.setFiring(p, true);
            io.github.miguellopesdel.rangi.petrify.Petrify.setFiring(p, false);
            return true;
        }
        // Reuse the key's complete dispatch instead of a second implementation of every power.
        AbilityPacket.use(p);
        if (RangiPowers.selected(p) == RangiAbility.LAUNCH) io.github.miguellopesdel.rangi.launch.AirCuts.release(p);
        return true;
    }
    private static int sweepTicks;
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
        if (event.phase == net.minecraftforge.event.TickEvent.Phase.END && ++sweepTicks % 20 == 0) SESSIONS.expire(System.nanoTime());
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        SESSIONS.remove(e.getEntity().getUUID());
    }
    @SubscribeEvent public static void stop(ServerStoppingEvent e) { SESSIONS.clear(); }
    private VoiceCommands() { }
}
