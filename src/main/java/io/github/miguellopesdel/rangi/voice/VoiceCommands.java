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
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new VoiceResultPacket(id, key, detail, scope));
    }
    public static void handle(ServerPlayer p, VoiceCommandPacket packet) {
        long now = System.nanoTime();
        if (packet.action() == VoiceCommandPacket.CANCEL) {
            SESSIONS.cancel(p.getUUID(), packet.recording());
            return;
        }
        if (packet.action() == VoiceCommandPacket.BEGIN) {
            if (!p.isAlive() || p.isSpectator() || RangiPowers.grantedMask(p) == 0) return;
            var selected = RangiPowers.selected(p);
            SESSIONS.begin(p.getUUID(), packet.recording(), now, new Session(packet.recording(), p, p.level(), selected,
                    AbilityVariants.current(p, selected), Uproot.voiceContext(p), Grasp.voiceContext(p),
                    Uproot.selectable(p), Grasp.holding(p), Legion.active(p)));
            return;
        }
        if (packet.action() != VoiceCommandPacket.FINISH) return;
        Session s = SESSIONS.take(p.getUUID(), packet.recording(), now, v -> v.current(p));
        if (s == null) { reply(p, packet.recording(), "rangi.voice.stale", "", -1); return; }
        var options = VoiceOptions.catalog(RangiPowers.grantedMask(p), s.selectable, Uproot.holding(p), s.grasp, s.legion);
        var result = VoiceInterpreter.resolve(packet.text(), options, packet.allowExecution());
        if (!result.accepted()) { reply(p, s.id, result.error(), "", -1); return; }
        var intent = result.intent(); var o = intent.option();
        if (o.ability() >= 0 && !RangiPowers.can(p, RangiAbility.byId(o.ability()))) return;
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
            case INVENTORY -> done = false; // (opened on the player's own side)
        }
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
