package io.github.miguellopesdel.rangi.mistress.wild;

import io.github.miguellopesdel.rangi.arms.Legion;
import io.github.miguellopesdel.rangi.arms.Ranges;
import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import io.github.miguellopesdel.rangi.mistress.Mistress;
import io.github.miguellopesdel.rangi.mistress.mind.Conversation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;

import java.util.Locale;

/**
 * What Amaya can really do with her arms in her vale, for the one she is with, when she chooses to: the list the model
 * reads (see {@link #catalogue}) and the doing of it (see {@link #use}). Each is done by her legion as it truly works,
 * with its limits; what cannot be done is refused with the reason, so she never claims what did not happen.
 */
public final class Powers {
    /** How far her arms reach for a foe she names, about her or the one she keeps (blocks). */
    static final double REACH = 160;

    public enum Ability {
        GUARD("Your arms stand about you and strike any hostile creature (or being in a person's shape) that comes within " + (int) Ranges.GUARD
                + " blocks of you, throwing it back. You also walk with the player so they stay near. Good against a few foes."),
        SHIELD("An open dome of your arms, " + (int) io.github.miguellopesdel.rangi.arms.DomeHands.RADIUS
                + " blocks round you: it stops arrows and other missiles and pushes every creature out, while the player stays "
                + "inside with you. You go to the player first. Good against archers and crowds."),
        SHUT("The shut dome: your arms close tight round you (" + io.github.miguellopesdel.rangi.arms.DomeHands.SHUT
                + " blocks), nothing gets in; the player must be right beside you (you go to them). For grave danger."),
        STRIKE("All your arms fall on one creature (target: its name, or empty for the worst threat to the player) and beat "
                + "it down until it dies; you go after it yourself wherever it goes (up to " + (int) REACH + " blocks), and a foe that heals is beaten all the harder. Very strong: it kills nearly anything. Never on real players; beings in a person's shape are fair game."),
        SWEEP("War: your whole legion splits into crews against every foe within 64 blocks at once, the toughest foes getting "
                + "the most arms; they seize, slam, punch, rake, shake the ground, crush and hurl. Ends when no foe is left. "
                + "Best against many (a horde, a titan with its minions). Beings in a person's shape too; never real players."),
        KEEP("Your shadows close the edge of your vale round the player: if they try to leave, they are set back inside, "
                + "unharmed. The meeting goes on, no silence ends it. Until you release it. For when you do not want them to go."),
        RELEASE("Your arms stop whatever they are doing and go back, and you let the player go if you kept them.");

        final String what;

        Ability(String what) {
            this.what = what;
        }

        static Ability of(String name) {
            try {
                return valueOf(name.strip().toUpperCase(Locale.ROOT).replace(' ', '_').replace("SHUT_DOME", "SHUT"));
            } catch (RuntimeException e) {
                return null;
            }
        }
    }

    private Powers() {
    }

    /** What an ability does, in words (read here, not from the constant, so a change reaches a running game). */
    static String what(Ability a) {
        if (a == Ability.SWEEP) return "War: your whole legion splits into crews against every foe within 64 blocks at once, the toughest foes "
                + "getting the most arms; they seize, slam, punch, rake, shake the ground, crush and hurl. Ends when no foe is left. "
                + "Best against many (a horde, a titan with its minions). Beings in a person's shape too; never real players.";
        return a.what;
    }

    /** Every ability, what it does and its limits, and what her arms are doing right now. */
    public static String catalogue(ArmsMistress her) {
        StringBuilder s = new StringBuilder("Your abilities in your vale (your shadow arms, 180 of them; nothing can hurt you):");
        for (Ability a : Ability.values()) s.append("\n- ").append(a.name().toLowerCase(Locale.ROOT)).append(": ").append(what(a));
        s.append("\n- fly: borne on your own hands you fly, and carry the player in another hand if they are within 8 blocks "
                + "(target \"alone\" leaves them). target: \"up\" (rise and stay aloft), \"player\" (fly to them), \"away\" "
                + "(away from the greatest foe), or a place: \"water\", \"flowers\", \"tree\", \"snow\", \"high\".")
                .append("\n- land: come down where you are and set the player down.");
        s.append("\nEach lasts until you release it (strike and sweep end by themselves when no foe is left).")
                .append("\nThey are yours to use as you choose, for the player or not; no one can make you. Your words should match what you do.");
        Legion.Behavior now = her == null ? null : her.bidden();
        s.append("\nYour arms now: ").append(now == null ? "resting" : now.name().toLowerCase(Locale.ROOT));
        return s.toString();
    }

    /** She uses an ability for the one she is with; what happened, in words for her. */
    public static String use(ArmsMistress her, ServerPlayer player, String name, String target) {
        if (her == null || player == null || her.level() != player.level()) return "Your arms cannot reach: you are not with the player.";
        String n = name == null ? "" : name.strip().toLowerCase(Locale.ROOT);
        if (n.equals("fly") || n.equals("land")) return flight(her, player, n, target == null ? "" : target.strip().toLowerCase(Locale.ROOT));
        Ability a = Ability.of(name);
        if (a == null) return "There is no ability called \"" + name + "\". Read the list again.";
        if (her.owner() != null) return "Your arms are bound to your owner's bidding now.";
        switch (a) {
            case RELEASE -> {
                her.unbid();
                Conduct.reset(her);
                AmayaWild.letGo();
                return "Your arms went back; the player is free to go.";
            }
            case KEEP -> {
                AmayaWild.hold();
                return "Your shadows closed the edge of your vale round " + player.getGameProfile().getName() + ": they cannot leave until you release them.";
            }
            case GUARD -> {
                her.bid(Legion.Behavior.GUARD, player, null, false);
                Conduct.keep(her, Judgement.Move.FOLLOW);
                return "Your arms rose and stand guard; you walk with " + player.getGameProfile().getName() + ".";
            }
            case SHIELD, SHUT -> {
                her.bid(a == Ability.SHUT ? Legion.Behavior.CLOSED : Legion.Behavior.BARRIER, player, null, false);
                Conduct.keep(her, Judgement.Move.FOLLOW);
                double gap = her.distanceTo(player);
                return (a == Ability.SHUT ? "The shut dome closed round you" : "Your dome rose round you") + "; "
                        + (gap < 3 ? player.getGameProfile().getName() + " is inside with you."
                        : "you are going to " + player.getGameProfile().getName() + " (" + Math.round(gap) + " blocks) to take them in.");
            }
            case STRIKE -> {
                LivingEntity foe = foe(her, player, target);
                if (foe == null) return "No such creature in reach" + (target.isBlank() ? " threatens the player." : ": \"" + target + "\".");
                if (foe instanceof Player p && Mistress.person(p)) return "You do not set your arms on a player for someone else.";
                Conduct.reset(her);
                her.bid(Legion.Behavior.BEATDOWN, player, foe, false);
                return "All your arms fell on " + foe.getDisplayName().getString() + " (" + Math.round(her.distanceTo(foe)) + " blocks away).";
            }
            case SWEEP -> {
                Conduct.reset(her);
                her.bid(Legion.Behavior.ATTACK, player, null, true);
                return "Your whole legion went to war against every foe about " + player.getGameProfile().getName() + ".";
            }
        }
        return "Nothing happened.";
    }

    /** She flies (or lands), borne on her hands, with the player in another hand when near. */
    static String flight(ArmsMistress her, ServerPlayer player, String how, String where) {
        if (her.owner() != null) return "Your flight is your owner's to call now.";
        if (how.equals("land")) {
            if (!her.flying()) return "You are already on the ground.";
            her.land();
            return "You are coming down.";
        }
        boolean alone = where.contains("alone") || where.contains("sozinha");
        String w = where.replace("alone", "").replace("sozinha", "").strip();
        net.minecraft.world.phys.Vec3 to;
        boolean stay = false;
        if (w.isEmpty() || w.equals("up") || w.equals("sky") || w.equals("ceu") || w.equals("céu")) {
            to = her.position().add(0, 18, 0);
            stay = true;
        } else if (w.equals("player") || w.equals("to player") || w.equals(Conversation.fold(player.getGameProfile().getName()))) {
            to = player.position();
        } else if (w.equals("away") || w.equals("longe")) {
            LivingEntity foe = foe(her, player, "");
            net.minecraft.world.phys.Vec3 from = foe != null ? foe.position() : player.position();
            net.minecraft.world.phys.Vec3 dir = her.position().subtract(from).multiply(1, 0, 1);
            if (dir.lengthSqr() < 1.0E-4) dir = new net.minecraft.world.phys.Vec3(1, 0, 0);
            to = her.position().add(dir.normalize().scale(48));
            if (!AmayaBiome.inside((net.minecraft.server.level.ServerLevel) her.level(), to.x, to.z)) to = her.position().add(dir.normalize().scale(20));
            to = new net.minecraft.world.phys.Vec3(to.x, her.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    net.minecraft.util.Mth.floor(to.x), net.minecraft.util.Mth.floor(to.z)), to.z);
        } else {
            var found = Conduct.findPlace(her, w);
            if (found.isEmpty()) return "You know of no such place near in your vale to fly to (\"" + where + "\").";
            to = net.minecraft.world.phys.Vec3.atBottomCenterOf(found.get().above());
        }
        Conduct.reset(her);
        boolean took = her.fly(to, stay, alone ? null : player);
        long far = Math.round(her.position().distanceTo(to));
        return "Borne on your hands, you " + (stay ? "rise into the air and stay aloft" : "fly " + far + " blocks")
                + (took ? ", carrying " + player.getGameProfile().getName() + " in another hand." : alone ? ", alone." : ", alone: the player was too far to take.");
    }

    /** The creature she names (nearest whose name has the words), or the worst threat to the player. */
    static LivingEntity foe(ArmsMistress her, ServerPlayer player, String target) {
        String w = Conversation.fold(target == null ? "" : target.strip());
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (LivingEntity mob : her.level().getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(REACH),
                e -> io.github.miguellopesdel.rangi.mistress.mind.Foes.present(e) && e != her && e != player
                        && (e instanceof Mob || e instanceof Player p && !Mistress.person(p) && !p.isSpectator()))) {
            boolean byName = !w.isEmpty() && Conversation.fold(mob.getDisplayName().getString()).contains(w);
            boolean named = byName || !w.isEmpty() && Conversation.fold(io.github.miguellopesdel.rangi.mistress.mind.Foes.kind(mob)).contains(w);
            boolean targeting = mob instanceof Mob m && m.getTarget() == player;
            boolean threat = targeting || !mob.isAlive() || io.github.miguellopesdel.rangi.mistress.mind.Foes.hostile(mob) || mob instanceof Player;
            if (w.isEmpty() ? !threat : !named) continue;
            // a foe at the player first, then the nearest
            // its own name before its kind ("Omegafish" is the boss, not its minions), a boss before the rest, then the nearest
            double score = player.distanceToSqr(mob) * (targeting ? .25 : 1) * (byName ? .0001 : 1)
                    * (io.github.miguellopesdel.rangi.mistress.mind.Foes.boss(mob) ? .01 : 1);
            if (score < bestScore) {
                bestScore = score;
                best = mob;
            }
        }
        return best;
    }
}
