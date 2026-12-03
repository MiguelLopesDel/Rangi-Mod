package io.github.miguellopesdel.rangi.mistress.wild;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.arms.ArmLoot;
import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import io.github.miguellopesdel.rangi.mistress.Mistress;
import io.github.miguellopesdel.rangi.mistress.mind.AgyDialogue;
import io.github.miguellopesdel.rangi.mistress.mind.AmayaMind;
import io.github.miguellopesdel.rangi.mistress.mind.AmayaPrompt;
import io.github.miguellopesdel.rangi.mistress.mind.Conversation;
import io.github.miguellopesdel.rangi.mistress.mind.MindConfig;
import io.github.miguellopesdel.rangi.mistress.mind.Provider;
import io.github.miguellopesdel.rangi.mistress.mind.Senses;
import io.github.miguellopesdel.rangi.mistress.mind.Sight;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Amaya out in her vale, before she has chosen anyone: the draw that brings her (see {@link Draw}), the meeting
 * itself, and how it ends. With a language model configured she talks, and each thing said is judged by the model and
 * weighed by {@link Courtship}; without one she keeps to a few fixed lines and simply watches. Never while someone has
 * called her, and never again once she has chosen someone: then only their call brings her.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class AmayaWild {
    /** How far from the player she comes out (blocks), and how many places are tried. */
    static final double NEAREST = 10, FARTHEST = 16;
    static final int TRIES = 16;
    /** How near the player must be for her to hear them. */
    static final double HEARING = 24;
    /** Beyond this, or out of her vale, for {@link #LOST_FOR} ticks, the player has left her. */
    static final double LOSE = 48;
    static final int LOST_FOR = 400;
    /** How long she lets them be far from her, inside her vale, before she is at their side again (ticks). */
    static final int CATCH_UP = 100;
    /** Silence after which she has had enough, and the longest a meeting lasts (ticks). */
    static final int SILENCE = 1200, LONGEST = 18000;
    /** How often she may keep a meeting going, and by how much each time (ticks). */
    static final int STAYS = 3, STAY = 3600;
    /** After a meeting she does not come to that player again for this long; after driving them out, for a game day; after turning on them, three. */
    /** How long a promise is still brought up if she never marks it kept (three game days). */
    static final long PROMISE_LASTS = 3 * 24000L;
    static final long AFTER_MEETING = 6000, AFTER_EXPULSION = 24000, AFTER_ATTACK = 72000;
    /** How long they must stand with her in the night rain for that trial (ticks), and within how far. */
    static final int RAIN_TRIAL = 1200;
    static final double RAIN_NEAR = 8;
    /** How much more she leans towards killing one who strikes her while she weighs their fate. */
    static final double STRUCK_LEAN = .35;
    /** Lines of dialogue and game events she keeps (a few hundred thousand tokens at most: the model holds far more). */
    static final int WORDS_KEPT = 3000;
    /** Ticks between looks at the meeting under way. */
    static final int PACE = 20;

    /** The meeting under way (there is only one Amaya, so only one meeting). */
    private static final class Meeting {
        final Courtship.Meeting tally = new Courtship.Meeting();
        Conversation talk = new Conversation();
        long since, lastHeard, lostSince = Long.MIN_VALUE;
        /** She will not let them go (see Powers KEEP): set back inside her vale when they try, and no silence ends it. */
        boolean keeping;
        /** Where they last stood inside her vale (for setting them back), and when she last told them so. */
        Vec3 lastInside;
        long keptAt = Long.MIN_VALUE;
        /** The fight under way (a wave of foes): when it began, when anything last happened in it, and what fell. */
        long waveStart = Long.MIN_VALUE, waveLast = Long.MIN_VALUE;
        int waveKills;
        java.util.Map<String, Integer> waveFallen;
        /** How often she asked them to stay, and whether she already spoke up after a silence. */
        int stays;
        long extended;
        boolean nudged;
        /** When the player last said something to her, and when she had seen them before this meeting (MIN_VALUE: never or unknown). */
        long lastSpoke = Long.MIN_VALUE, previousMet = Long.MIN_VALUE;
        int rainTicks;
        long chatRevision;
        /** The next answer is to something the game said for the player (their arrival, a gift): not judged again. */
        boolean unjudged;
        /** She has chosen them: the next answer is her telling them, then the arms are theirs. */
        boolean bonding;
        /** She faces one she drove out who came back: each answer may kill them or drive them out again. */
        boolean confronting;
        /** Which way she leans tonight in that confrontation (drawn once, from how they wronged her). */
        boolean leansToKill;
        /** She has set out to kill them and her blow did not; she keeps striking while they stay near. */
        boolean hunting;
        List<String> previousWords;

        Meeting(Regard regard) {
            previousWords = List.copyOf(regard.lastWords);
        }
        /** Blows from others in her vale, each striker their own tally (made when first needed). */
        java.util.Map<UUID, Courtship.Meeting> strikers;

        Courtship.Meeting striker(UUID id) {
            if (strikers == null) strikers = new java.util.HashMap<>();
            return strikers.computeIfAbsent(id, k -> new Courtship.Meeting());
        }
    }

    private static Meeting meeting;

    private AmayaWild() {
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        // game time, which the world keeps: her waits outlive a restart (the server's tick count does not)
        long now = server.overworld().getGameTime();
        Mistress m = Mistress.get(server);
        ArmsMistress her = m.wild() ? Mistress.wildBody(server) : null;
        if (her != null) {
            // what she was asked to do with her body; otherwise she watches the one she came to
            ServerPlayer with = m.wildFor() == null ? null : server.getPlayerList().getPlayer(m.wildFor());
            boolean[] looking = {false};
            if (with != null && meeting != null) {
                String done = Conduct.drive(her, with, now, looking);
                Regard regard = m.regards.get(with.getUUID());
                if (done != null && regard != null) note(regard, meeting, done, now);
            }
            Vec3 glance = her.glancing();
            if (glance != null) {
                // something caught her eye (destruction, say): she looks at it a moment
                her.getLookControl().setLookAt(glance.x, glance.y, glance.z, 30, 30);
                looking[0] = true;
            }
            if (!looking[0]) look(server, her, m.wildFor());
        }
        if (m.wild()) ask(server, m, now);
        if (now % PACE != 0) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Regard regard = m.regards.get(player.getUUID());
            if (regard == null || regard.meetings == 0) continue;
            boolean inside = inHerLands(player);
            if (regard.valePositionKnown && inside == regard.inVale) continue;
            if (regard.valePositionKnown && inside) {
                regard.returns++;
                note(regard, m.wild() && player.getUUID().equals(m.wildFor()) ? meeting : null,
                        "The player returned to the vale.", now);
            }
            regard.inVale = inside;
            regard.valePositionKnown = true;
            m.setDirty();
        }
        if (m.wild()) keep(server, m, now);
        else if (!m.owns() && m.bondedTo() == null && !trespass(server, now) && now % Draw.EVERY == 0) draw(server, now, false, null);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        meeting = null;
        TOLD.clear();
    }

    /** Whether this player stands in her vale, in the overworld. */
    static boolean inHerLands(ServerPlayer p) {
        // (by her lands' outline, not the biome under their feet: a cave or a pond opened inside them is still hers)
        return p.isAlive() && !p.isSpectator() && p.level() == p.server.overworld()
                && AmayaBiome.inside(p.serverLevel(), p.getX(), p.getZ());
    }

    // ------------------------------------------------------------------ the draw

    /** The draw: who stands in her vale, and whether she comes to one of them. {@code force} skips the chance. */
    static boolean draw(MinecraftServer server, long now, boolean force, ServerPlayer only) {
        ServerLevel overworld = server.overworld();
        Mistress m = Mistress.get(server);
        List<Draw.Candidate> candidates = new ArrayList<>();
        for (ServerPlayer p : overworld.players()) {
            if ((only == null || p == only) && Mistress.person(p) && inHerLands(p)) candidates.add(new Draw.Candidate(p.getUUID(), m.regards.get(p.getUUID())));
        }
        if (candidates.isEmpty()) return false;
        Draw.Pick pick = force ? forced(candidates)
                : Draw.draw(candidates, now, overworld.isNight(), overworld.isRaining(), ThreadLocalRandom.current());
        if (pick == null) return false;
        ServerPlayer player = server.getPlayerList().getPlayer(pick.player());
        return player != null && appear(server, player, pick.kind(), now);
    }

    /** One she drove out stands in her vale while she still keeps them out: she comes at once, no draw. */
    private static boolean trespass(MinecraftServer server, long now) {
        Mistress m = Mistress.get(server);
        for (ServerPlayer p : server.overworld().players()) {
            Regard r = m.regards.get(p.getUUID());
            if (r != null && Mistress.person(p) && Courtship.trespassing(r, now) && inHerLands(p) && appear(server, p, Draw.Kind.CONFRONT, now)) return true;
        }
        return false;
    }

    /** She comes out before this player, for this kind of meeting. */
    private static boolean appear(MinecraftServer server, ServerPlayer player, Draw.Kind kind, long now) {
        ServerLevel overworld = server.overworld();
        Mistress m = Mistress.get(server);
        double[] spot = spot(overworld, player);
        if (spot == null) return false;
        float yaw = (float) (Mth.atan2(player.getZ() - spot[2], player.getX() - spot[0]) * Mth.RAD_TO_DEG) - 90;
        ArmsMistress her = Mistress.manifest(overworld, spot[0], spot[1], spot[2], yaw, player.getUUID());
        if (her == null) return false;
        Regard regard = m.regards.computeIfAbsent(player.getUUID(), id -> new Regard());
        boolean first = regard.meetings == 0;
        long previousMet = regard.lastMet;
        regard.meetings++;
        regard.lastMet = now;
        Courtship.meet(regard, now);
        regard.confronting = regard.leansToKill = regard.hunting = false;
        m.setDirty();
        regard.inVale = true;
        regard.valePositionKnown = true;
        meeting = new Meeting(regard);
        meeting.since = now;
        meeting.lastHeard = now;
        meeting.previousMet = first ? Long.MIN_VALUE : previousMet;
        Conduct.reset(her);
        note(regard, kind != Draw.Kind.HOSTILE && MindConfig.settings() != null ? meeting : null, first ? "You met the player for the first time in the vale."
                : "You met the player again in the vale.", now);
        if (kind == Draw.Kind.HOSTILE) {
            say(her, player, Component.translatable("rangi.amaya.wild.expel"));
            expel(server, player, regard, now, AFTER_EXPULSION, true);
        } else if (kind == Draw.Kind.CONFRONT) {
            if (MindConfig.settings() != null) {
                // the model decides what becomes of them, swayed by what the state below tells it
                meeting.confronting = regard.confronting = true;
                meeting.leansToKill = regard.leansToKill = ThreadLocalRandom.current().nextDouble() < Courtship.killChance(regard);
                meeting.unjudged = true;
            } else if (ThreadLocalRandom.current().nextDouble() < Courtship.killChance(regard)) {
                say(her, player, Component.translatable("rangi.amaya.wild.kill"));
                kill(server, player, regard, her, now);
            } else {
                say(her, player, Component.translatable("rangi.amaya.wild.expel"));
                expel(server, player, regard, now, AFTER_EXPULSION, true);
            }
        } else if (MindConfig.settings() != null) {
            // she speaks first, through the model; the arrival itself is not something to judge
            meeting.unjudged = true;
            // one she is fond of she greets: a small bow and a smile
            if (regard.feeling >= 40) {
                her.react(ArmsMistress.REACT_BOW);
                her.face(ArmsMistress.FACE_SMILE, 100);
            }
        } else {
            say(her, player, Component.translatable(first ? "rangi.amaya.wild.first" : "rangi.amaya.wild.again"));
        }
        return true;
    }

    /** A forced draw (an operator's test) is even and ignores her waits, as the first meeting would be. */
    private static Draw.Pick forced(List<Draw.Candidate> candidates) {
        Draw.Candidate c = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
        Regard r = c.regard();
        return new Draw.Pick(c.player(), r == null || !r.hated() ? Draw.Kind.MEETING
                : r.expulsions > 0 ? Draw.Kind.CONFRONT : Draw.Kind.HOSTILE);
    }

    /** Somewhere on firm ground near the player, inside her vale, out of water; null if nowhere fits. */
    static double[] spot(ServerLevel level, ServerPlayer player) {
        var random = ThreadLocalRandom.current();
        for (int i = 0; i < TRIES; i++) {
            double angle = random.nextDouble(Math.PI * 2), distance = NEAREST + random.nextDouble(FARTHEST - NEAREST);
            int x = Mth.floor(player.getX() + Math.cos(angle) * distance), z = Mth.floor(player.getZ() + Math.sin(angle) * distance);
            if (!AmayaBiome.inside(level, x + .5, z + .5)) continue;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            var feet = new net.minecraft.core.BlockPos(x, y, z);
            if (!level.getFluidState(feet).isEmpty() || !level.getFluidState(feet.below()).isEmpty()) continue;
            if (!level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), net.minecraft.core.Direction.UP)) continue;
            if (Math.abs(y - player.getY()) > 8) continue;
            return new double[]{x + .5, y, z + .5};
        }
        return null;
    }

    // ------------------------------------------------------------------ the meeting

    /** The player she came to said something near her; true when it was hers to hear (so no one else answers it). */
    public static boolean hear(ServerPlayer player, String text) {
        MinecraftServer server = player.server;
        Mistress m = Mistress.get(server);
        if (!m.wild() || meeting == null || !player.getUUID().equals(m.wildFor())) return false;
        ArmsMistress her = Mistress.wildBody(server);
        if (her == null || her.level() != player.level() || her.distanceToSqr(player) > HEARING * HEARING) return false;
        long now = server.overworld().getGameTime();
        Regard regard = m.regards.get(player.getUUID());
        meeting.talk.hear(regard.remember(player.getGameProfile().getName(), text), now);
        meeting.lastSpoke = now;
        meeting.nudged = false;
        meeting.unjudged = false;
        meeting.chatRevision++;
        meeting.lastHeard = now;
        m.setDirty();
        return true;
    }

    /** A question to the model, when one is due. */
    private static void ask(MinecraftServer server, Mistress m, long now) {
        Meeting mt = meeting;
        if (mt == null || !mt.talk.due()) return;
        Provider.Settings settings = MindConfig.settings();
        ServerPlayer player = m.wildFor() == null ? null : server.getPlayerList().getPlayer(m.wildFor());
        if (settings == null || player == null) return;
        Regard regard = m.regards.computeIfAbsent(player.getUUID(), id -> new Regard());
        // what she saw them do since her last line goes with what they said
        for (String seen : Sight.take(player.getUUID())) note(regard, mt, seen, now);
        if (!mt.talk.ask(now)) return;
        AmayaPrompt.Context context = AmayaMind.context(server, player);
        AmayaPrompt.Encounter encounter = encounter(server, m, player, regard, mt, now);
        var reply = settings.kind() == Provider.Kind.AGY
                ? AgyDialogue.reply(settings, server, player, mt.talk,
                        "Mode: vale. You are meeting a visitor in your vale.\n" + AmayaPrompt.encounterState(context, encounter, false), mt.previousWords)
                : Provider.reply(settings, AmayaPrompt.stranger(settings.family(), context, encounter, false), mt.talk.history(), true);
        boolean unjudged = mt.unjudged, bonding = mt.bonding;
        mt.unjudged = false;
        boolean creativeKillUnmentioned = regard.creativeKillUnmentioned;
        long chatRevision = mt.chatRevision;
        reply.whenComplete((raw, error) -> server.execute(() -> {
            if (meeting != mt) return; // the meeting ended meanwhile
            mt.talk.answered(null, server.overworld().getGameTime());
            if (chatRevision != mt.chatRevision) return; // answer the newer player message with the next request
            if (error != null) Rangi.LOGGER.warn("Amaya could not answer in her vale through {}: {}", settings,
                    error.getCause() != null ? error.getCause().getMessage() : error.getMessage());
            Judgement j = error == null ? Judgement.parse(raw) : null;
            String line = j == null ? null : Conversation.speech(j.say());
            if (line != null && say(Mistress.wildBody(server), player, Component.literal(line))) {
                if (settings.kind() == Provider.Kind.AGY)
                    AgyDialogue.markShown(server, player, regard.lastWords.get(regard.lastWords.size() - 1));
                if (creativeKillUnmentioned) regard.creativeKillUnmentioned = false;
            }
            if (j != null && settings.kind() == Provider.Kind.AGY) regard.updatePending(raw);
            if (j != null) answered(server, player.getUUID(), regard, mt, j, unjudged, bonding);
        }));
    }

    /** Her answer: spoken, judged, and what follows from it done. */
    private static void answered(MinecraftServer server, UUID playerId, Regard regard, Meeting mt, Judgement j,
                                 boolean unjudged, boolean bonding) {
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        ArmsMistress her = Mistress.wildBody(server);
        Mistress m = Mistress.get(server);
        long now = server.overworld().getGameTime();
        if (player == null || her == null) return;
        // (if-chains, not enum switches: a switch's synthetic map class breaks a hotswap into the running game)
        if (mt.hunting) {
            // set on killing them, her body is her arms': a gesture at most
            if (j.gesture() == Judgement.Gesture.BOW) her.react(ArmsMistress.REACT_BOW);
            else if (j.gesture() == Judgement.Gesture.SCORN) her.react(ArmsMistress.REACT_SCORN);
            else if (j.gesture() == Judgement.Gesture.COVER) her.react(ArmsMistress.REACT_COVER);
        } else {
            String missed = Conduct.order(her, player, j, now);
            if (missed != null) Sight.tell(playerId, missed);
            if (!j.ability().isBlank() && !j.ability().equalsIgnoreCase("none")) {
                String used = ability(server, player, j.ability(), j.abilityTarget());
                Rangi.LOGGER.info("Amaya uses {} on \"{}\" -> {}", j.ability(), j.abilityTarget(), used);
                Sight.tell(playerId, used);
            }
            if (j.stay() && !j.leave() && mt.stays < STAYS) {
                // she wants them to stay: the meeting runs on, and a silence does not end it yet
                mt.stays++;
                mt.lastHeard = now;
                mt.extended += STAY;
            }
            if (j.promiseKept()) regard.promise = null;
            if (!j.promise().isBlank()) {
                String promise = j.promise().strip();
                regard.promise = promise.length() > 300 ? promise.substring(0, 300) : promise;
                regard.promisedAt = now;
            }
        }
        m.setDirty();
        if (bonding) {
            bond(server, player, her);
            return;
        }
        if (mt.hunting) return; // she is already set on killing them: her words go with her blows
        if (mt.confronting && j.action() == Judgement.Action.KILL) {
            kill(server, player, regard, her, now);
            return;
        }
        if (mt.confronting && j.action() == Judgement.Action.EXPEL) {
            expel(server, player, regard, now, AFTER_EXPULSION, true);
            return;
        }
        Courtship.Outcome outcome = unjudged ? Courtship.Outcome.NONE : Courtship.judge(regard, j, mt.tally, now);
        if (!unjudged) Rangi.LOGGER.info("Amaya judged {}'s words: {} x{} -> feeling {}, respect {}, irritation {} ({})",
                player.getGameProfile().getName(), j.kind(), j.intensity(), Math.round(regard.feeling), Math.round(regard.respect),
                Math.round(regard.irritation), outcome);
        // her own words may send them away, once she is cross enough that it is not on a whim
        if (outcome == Courtship.Outcome.NONE || outcome == Courtship.Outcome.COLD) {
            if (j.action() == Judgement.Action.EXPEL && regard.irritation >= Courtship.COLD) outcome = Courtship.Outcome.EXPEL;
        }
        if (outcome == Courtship.Outcome.ATTACK) {
            expel(server, player, regard, now, AFTER_ATTACK, true);
        } else if (outcome == Courtship.Outcome.EXPEL) {
            expel(server, player, regard, now, AFTER_EXPULSION, true);
        } else if (outcome == Courtship.Outcome.BOND) {
            // she has chosen them: one more answer, in which she tells them, and the arms are theirs
            mt.bonding = true;
            note(regard, mt, "The player waits for your decision.", now);
        } else if (j.leave()) {
            end(server, m, player, now, null);
        }
    }

    /** Where the player stands with her, for the prompt, and the trial she sets when it is due. */
    private static AmayaPrompt.Encounter encounter(MinecraftServer server, Mistress m, ServerPlayer player, Regard r, Meeting mt, long now) {
        String instruction = "";
        if (mt.hunting) {
            instruction = "Your arms are beating " + player.getGameProfile().getName() + " down to kill them. You keep at it; "
                    + "you do not drive them out now. If they speak, answer their actual words. For combat alone, a terse observation is enough. Set action to kill.";
        } else if (mt.confronting) {
            instruction = Courtship.confrontation(r, player.getGameProfile().getName(), mt.leansToKill);
        } else if (mt.bonding) {
            instruction = "You have decided: you choose " + player.getGameProfile().getName() + ". Tell them, in your own way and "
                    + "briefly, that you will walk beside them and lend them your arms. Set leave to false.";
        } else if (Courtship.trialDue(r)) {
            r.trial = Courtship.chooseTrial(ThreadLocalRandom.current());
            r.trialSince = now;
            m.setDirty();
            instruction = "You have come to respect them enough to test them. Ask them, in your words, " + Courtship.describe(r.trial)
                    + ". Do not explain why, and do not promise anything in return.";
        } else if (r.trial != null && !r.trialMet) {
            instruction = "You once asked them " + Courtship.describe(r.trial) + "; it is not done yet.";
        } else if (r.trial != null) {
            instruction = "They did what you asked of them: " + Courtship.describe(r.trial) + ".";
        }
        ArmsMistress her = Mistress.wildBody(server);
        if (her != null && her.level() == player.level()) {
            instruction += "\nThe player is " + Math.round(her.distanceTo(player)) + " blocks from you"
                    + (her.hasLineOfSight(player) ? " and in sight." : " and out of sight.");
        }
        instruction += "\n" + pace(mt, now);
        String fighting = wave(mt, now);
        if (!fighting.isEmpty()) instruction += "\n" + fighting;
        String warmth = mt.hunting || mt.confronting ? "" : Warmth.toward(r.feeling);
        if (!warmth.isEmpty()) instruction += "\nHow you are with them now: " + warmth;
        var arms = her == null ? null : her.bidden();
        if (arms != null) instruction += "\nYour arms are still at work (" + arms.name().toLowerCase(java.util.Locale.ROOT)
                + "); they keep at it until you release them.";
        String lately = lately(m, player.getGameProfile().getName(), now);
        if (!lately.isEmpty()) instruction += "\nLately in your vale, with others (oldest first):" + lately;
        if (r.promise != null && now - r.promisedAt > PROMISE_LASTS) r.promise = null;
        if (r.promise != null) instruction += "\nWhat you asked of them or agreed with them before (" + Senses.ago(now - r.promisedAt)
                + "): " + r.promise + ". Notice whether they keep it. Once they have kept it, or it no longer stands, set promise_kept "
                + "to true and stop bringing it up.";
        return new AmayaPrompt.Encounter(player.getGameProfile().getName(), Courtship.standing(r), Courtship.mood(r),
                r.meetings, r.days, mt.previousWords, others(server, m, player.getUUID()), instruction,
                r.returns, r.deathsInMeetings, r.killsByAmaya, r.creativeKills, r.creativeKillUnmentioned);
    }

    /** What happened in her vale lately with anyone but this player, within three days. */
    static String lately(Mistress m, String self, long now) {
        StringBuilder s = new StringBuilder();
        for (Mistress.News n : m.news) {
            if (now - n.at() > 3 * 24000 || n.what().contains(" " + self + " ") || n.what().startsWith(self + " ")
                    || n.what().endsWith(" " + self + ".")) continue;
            s.append("\n- ").append(Senses.ago(now - n.at())).append(": ").append(n.what());
        }
        return s.toString();
    }

    /** How the meeting has gone in time: how long it lasts, how long the player has been quiet, when she saw them last. */
    static String pace(Meeting mt, long now) {
        String s = "This meeting began " + Senses.ago(now - mt.since)
                + (mt.lastSpoke == Long.MIN_VALUE ? "; the player has not said a word yet" : "; the player last spoke " + Senses.ago(now - mt.lastSpoke));
        if (mt.previousMet != Long.MIN_VALUE) s += "; before this, you last saw them " + Senses.ago(now - mt.previousMet);
        return s + ".";
    }

    /** What she knows of the world's other people: every player who ever came (their saved data), and those she met. */
    static String others(MinecraftServer server, Mistress m, UUID self) {
        int known = 0;
        try (var files = java.nio.file.Files.list(server.getWorldPath(LevelResource.PLAYER_DATA_DIR))) {
            known = (int) files.filter(f -> f.getFileName().toString().endsWith(".dat")).count();
        } catch (Exception ignored) {
            // no saved players yet
        }
        known = Math.max(known, server.getPlayerList().getPlayerCount());
        int met = 0, disliked = 0, liked = 0;
        for (var e : m.regards.entrySet()) {
            if (e.getKey().equals(self) || e.getValue().meetings == 0) continue;
            met++;
            if (e.getValue().feeling < 0) disliked++;
            else if (e.getValue().feeling >= 40) liked++;
        }
        int strangers = Math.max(0, known - 1);
        if (strangers == 0) return "as far as you know, they are the only person in this world";
        return "you know of " + strangers + " other " + (strangers == 1 ? "person" : "people") + " in this world; " + met
                + " of them have met you" + (disliked > 0 ? ", " + disliked + " you dislike" : "") + (liked > 0 ? ", " + liked + " you think well of" : "");
    }

    /** The meeting under way: she goes when the player leaves her, falls silent too long, or logs out. */
    private static void keep(MinecraftServer server, Mistress m, long now) {
        if (meeting == null) { // (a meeting carried over a restart)
            Regard regard = m.regards.get(m.wildFor());
            if (regard == null) {
                end(server, m, null, now, null);
                return;
            }
            meeting = new Meeting(regard);
            meeting.since = now;
            meeting.lastHeard = now;
            meeting.confronting = regard.confronting;
            meeting.leansToKill = regard.leansToKill;
            meeting.hunting = regard.hunting;
        }
        Meeting mt = meeting;
        ServerPlayer player = m.wildFor() == null ? null : server.getPlayerList().getPlayer(m.wildFor());
        ArmsMistress her = Mistress.wildBody(server);
        if (player == null || her == null) {
            Rangi.LOGGER.info("Amaya's meeting ended: {}", player == null ? "the player left the game" : "her body is gone or unloaded");
            end(server, m, player, now, null);
            return;
        }
        boolean inside = inHerLands(player);
        if (inside) {
            mt.lastInside = player.position();
        } else if (mt.keeping && mt.lastInside != null && player.level() == server.overworld()) {
            // she will not let them go: her shadows set them back inside, unharmed
            player.teleportTo(mt.lastInside.x, mt.lastInside.y, mt.lastInside.z);
            player.displayClientMessage(Component.translatable("rangi.amaya.wild.kept"), true);
            server.overworld().sendParticles(net.minecraft.core.particles.ParticleTypes.SQUID_INK, player.getX(), player.getY() + 1, player.getZ(), 30, .4, .8, .4, .02);
            inside = true;
            if (mt.keptAt == Long.MIN_VALUE || now - mt.keptAt > 200) {
                mt.keptAt = now;
                Regard kept = m.regards.computeIfAbsent(player.getUUID(), id -> new Regard());
                note(kept, mt, "The player tried to leave your vale; your shadows set them back inside.", now);
            }
        }
        boolean near = player.level() == her.level() && player.distanceToSqr(her) <= LOSE * LOSE && inside;
        if (near) {
            mt.lostSince = Long.MIN_VALUE;
        } else if (mt.lostSince == Long.MIN_VALUE) {
            mt.lostSince = now;
        } else if (inside && player.level() == her.level() && now - mt.lostSince >= CATCH_UP) {
            // still in her vale, only far from her (swept off, or they ran): she is at their side again
            double[] at = spot(server.overworld(), player);
            if (at != null) {
                her.getNavigation().stop();
                her.teleportTo(at[0], at[1], at[2]);
                mt.lostSince = Long.MIN_VALUE;
                Regard regard = m.regards.computeIfAbsent(player.getUUID(), id -> new Regard());
                note(regard, null, "You were far from the player and came back to their side.", now);
            }
        } else if (now - mt.lostSince >= LOST_FOR) {
            Rangi.LOGGER.info("Amaya's meeting ended: the player stayed {} for {} ticks", inside ? Math.round(player.distanceTo(her)) + " blocks from her" : "out of her vale", now - mt.lostSince);
            end(server, m, player, now, null);
            return;
        }
        Regard regard = m.regards.computeIfAbsent(player.getUUID(), id -> new Regard());
        if ("rain_night".equals(regard.trial) && !regard.trialMet && near && player.distanceToSqr(her) <= RAIN_NEAR * RAIN_NEAR
                && server.overworld().isRaining() && server.overworld().isNight()) {
            mt.rainTicks += PACE;
            if (mt.rainTicks >= RAIN_TRIAL) {
                regard.trialMet = true;
                m.setDirty();
            }
        }
        // set on killing them: her arms stay on them (said again each time, for her body may have been reloaded)
        if (mt.hunting) her.huntDown(player);
        // the wave goes on while her arms are bidden to fight; a long quiet ends it, and she knows how it went
        if (her.bidden() != null && her.bidden() != io.github.miguellopesdel.rangi.arms.Legion.Behavior.BARRIER
                && her.bidden() != io.github.miguellopesdel.rangi.arms.Legion.Behavior.CLOSED) fight(mt, now);
        if (mt.waveStart != Long.MIN_VALUE && now - mt.waveLast > WAVE_QUIET) {
            Sight.tell(player.getUUID(), "The fight is over: it lasted " + span(mt.waveLast - mt.waveStart)
                    + ", and your arms killed " + mt.waveKills + ".");
            mt.waveStart = Long.MIN_VALUE;
        }
        boolean talking = MindConfig.settings() != null;
        // something she saw them do that she would remark on unasked (a flower picked, a beast killed)
        if (talking && Sight.notable(player.getUUID()) && !mt.talk.due() && !mt.talk.waiting()) {
            for (String seen : Sight.take(player.getUUID())) note(regard, mt, seen, now);
        }
        boolean silent = talking && !mt.hunting && !mt.keeping && !mt.talk.waiting() && !mt.talk.due() && now - mt.lastHeard >= SILENCE;
        if (silent && !mt.nudged) {
            // a first long silence: she may break it herself, or go
            mt.nudged = true;
            mt.lastHeard = now;
            note(regard, mt, "The player has been quiet for a while.", now);
            return;
        }
        if (silent || !mt.keeping && now - mt.since >= (talking ? LONGEST + mt.extended : 3600)) {
            Rangi.LOGGER.info("Amaya's meeting ended: {}", silent ? "a long silence" : "it ran its full length");
            end(server, m, player, now, "rangi.amaya.wild.leave");
        }
    }

    private static void end(MinecraftServer server, Mistress m, ServerPlayer player, long now, String line) {
        UUID id = m.wildFor();
        ArmsMistress her = Mistress.wildBody(server);
        if (line != null && her != null && player != null) say(her, player, Component.translatable(line));
        if (id != null) {
            Regard regard = m.regards.computeIfAbsent(id, k -> new Regard());
            regard.notBefore = Math.max(regard.notBefore, now + AFTER_MEETING);
            m.setDirty();
        }
        Mistress.vanish(server);
        meeting = null;
    }

    /**
     * Someone she will not have here is put out of her vale, beyond the edge on their side, and kept out a while.
     * When it is the one she came to, the meeting ends with it; another striker is simply put out.
     */
    private static void expel(MinecraftServer server, ServerPlayer player, Regard regard, long now, long banned, boolean endMeeting) {
        ServerLevel overworld = server.overworld();
        AmayaLands.Site site = AmayaLands.siteNear(AmayaBiome.sites(overworld), player.getX(), player.getZ());
        double dx = player.getX() - site.x(), dz = player.getZ() - site.z(), d = Math.max(1, Math.hypot(dx, dz));
        double out = AmayaLands.RADIUS * (1 + AmayaLands.ROUGHNESS) + 40;
        int x = Mth.floor(site.x() + dx / d * out), z = Mth.floor(site.z() + dz / d * out);
        int y = overworld.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        player.teleportTo(overworld, x + .5, y, z + .5, player.getYRot(), player.getXRot());
        player.displayClientMessage(Component.translatable(banned >= AFTER_ATTACK ? "rangi.amaya.wild.cast_out" : "rangi.amaya.wild.expelled"), true);
        regard.notBefore = now + banned;
        regard.banishedUntil = now + banned;
        regard.expelledAt = now;
        regard.inVale = false;
        regard.valePositionKnown = true;
        note(regard, null, "You drove the player out of the vale.", now);
        Mistress.get(server).hear("You drove " + player.getGameProfile().getName() + " out of your vale.", now);
        regard.expulsions++;
        Mistress.get(server).setDirty();
        if (!endMeeting) return;
        Mistress.vanish(server);
        meeting = null;
    }

    /**
     * A player struck at her in her vale (from her own hurt: no blow harms her). It counts against them, more with
     * each blow (see {@link Courtship#struck}); the one she came to hears what she makes of it, and enough blows get
     * anyone put out of her vale.
     */
    public static void struck(ArmsMistress her, net.minecraft.world.entity.player.Player striker) {
        if (!(striker instanceof ServerPlayer player)) return;
        MinecraftServer server = player.server;
        Mistress m = Mistress.get(server);
        if (!m.wild() || meeting == null || her != Mistress.wildBody(server)) return;
        long now = server.overworld().getGameTime();
        Regard regard = m.regards.computeIfAbsent(player.getUUID(), id -> new Regard());
        boolean hers = player.getUUID().equals(m.wildFor());
        Courtship.Meeting tally = hers ? meeting.tally : meeting.striker(player.getUUID());
        Courtship.Outcome outcome = Courtship.struck(regard, tally, now);
        if (outcome == null) return; // (the same flurry)
        m.setDirty();
        String name = player.getGameProfile().getName();
        // the one she came to, striking her while she weighs their fate, or striking her past her limit, is faced:
        // what becomes of them is hers to decide (and a blow makes her lean hard towards killing them)
        boolean faced = hers && (meeting.confronting || outcome == Courtship.Outcome.ATTACK);
        if (faced) {
            meeting.confronting = regard.confronting = true;
            meeting.leansToKill = regard.leansToKill = ThreadLocalRandom.current().nextDouble() < Math.min(.95, Courtship.killChance(regard) + STRUCK_LEAN);
            if (meeting.leansToKill && !meeting.hunting) {
                // set on killing them: she strikes at once; the model, if any, only speaks as she does
                if (MindConfig.settings() == null) say(her, player, Component.translatable("rangi.amaya.wild.kill"));
                kill(server, player, regard, her, now);
                return;
            }
            if (MindConfig.settings() == null) {
                say(her, player, Component.translatable("rangi.amaya.wild.enough"));
                expel(server, player, regard, now, AFTER_ATTACK, true);
                return;
            }
        } else if (outcome == Courtship.Outcome.EXPEL || outcome == Courtship.Outcome.ATTACK) {
            say(her, player, Component.translatable("rangi.amaya.wild.enough"));
            expel(server, player, regard, now, outcome == Courtship.Outcome.ATTACK ? AFTER_ATTACK : AFTER_EXPULSION, hers);
            return;
        }
        if (!hers) return;
        meeting.lastHeard = now;
        note(regard, MindConfig.settings() != null ? meeting : null,
                name + " struck you without hurting you (blow " + tally.strikes + " this meeting).", now);
        if (MindConfig.settings() == null && tally.strikes == 1) {
            say(her, player, Component.translatable("rangi.amaya.wild.struck"));
        }
    }

    /**
     * She sets out to kill one she drove out who came back: her arms beat them down (her own attack, see
     * ArmsMistress#huntDown), and keep at it while they stay near. Nothing in the game is spared the attempt, though
     * armour, a totem or creative mode may still keep them alive. Their death (see {@link #felled}) ends the meeting.
     */
    /** Her arms finished what she bade them in her vale: the one she is with sees it, and she speaks if she will. */
    public static void armsDone(ArmsMistress her, String what) {
        MinecraftServer server = her.getServer();
        if (server == null) return;
        Mistress m = Mistress.get(server);
        if (m.wild() && meeting != null && her == Mistress.wildBody(server) && m.wildFor() != null) Sight.tell(m.wildFor(), what, true);
    }

    /** She uses one of her abilities for the one she is with (the model's call); what happened, in words. */
    public static String ability(MinecraftServer server, ServerPlayer player, String name, String target) {
        Mistress m = Mistress.get(server);
        if (!m.wild() || meeting == null || !player.getUUID().equals(m.wildFor())) return "You are not with this player in your vale.";
        if (meeting.hunting) return "Your arms are set on killing them; they do nothing else now.";
        return Powers.use(Mistress.wildBody(server), player, name, target);
    }

    /** She keeps the one she is with in her vale (see Powers KEEP). */
    static void hold() {
        if (meeting != null) meeting.keeping = true;
    }

    /** She lets them go again. */
    static void letGo() {
        if (meeting != null) meeting.keeping = false;
    }

    /** Her abilities and what her arms are doing, for the model. */
    public static String abilities(MinecraftServer server) {
        Mistress m = Mistress.get(server);
        return Powers.catalogue(m.wild() ? Mistress.wildBody(server) : null);
    }

    /** A wave ends after this long with no kill, no blow at her and no bidden fight (ticks). */
    static final int WAVE_QUIET = 600;

    /** Something died in her vale during a meeting: if by her arms, she knows it, and it counts in the wave. */
    static void slain(LivingEntity fallen, net.minecraft.world.damagesource.DamageSource source) {
        MinecraftServer server = fallen.getServer();
        if (server == null) return;
        Mistress m = Mistress.get(server);
        ArmsMistress her = m.wild() ? Mistress.wildBody(server) : null;
        if (her == null || m.wildFor() == null) return;
        boolean hers = source.getEntity() == her || source.getDirectEntity() == her || ArmLoot.struckBy(her, fallen);
        if (!hers) return;
        long now = server.overworld().getGameTime();
        Meeting mt = meeting;
        fight(mt, now);
        mt.waveKills++;
        String kind = io.github.miguellopesdel.rangi.mistress.mind.Foes.kind(fallen);
        if (mt.waveFallen == null) mt.waveFallen = new java.util.LinkedHashMap<>();
        mt.waveFallen.merge(kind, 1, Integer::sum);
        boolean great = io.github.miguellopesdel.rangi.mistress.mind.Foes.great(fallen);
        // each kill is told (counted when the same kind falls again before her next line); a great one at once
        Sight.tell(m.wildFor(), "Your arms killed " + (great ? fallen.getDisplayName().getString() + " (" + kind + ")" : kind), great);
        if (great) m.hear("You killed " + fallen.getDisplayName().getString() + " in your vale.", now);
    }

    /** Something of a fight happened now (a kill, a blow at her, her arms at war): the wave goes on, or begins. */
    static void fight(Meeting mt, long now) {
        if (mt == null) return;
        if (mt.waveStart == Long.MIN_VALUE) {
            mt.waveStart = now;
            mt.waveKills = 0;
            mt.waveFallen = null;
        }
        mt.waveLast = now;
    }

    /** A length of time, in words ("40 s", "3 min 20 s"). */
    static String span(long ticks) {
        long s = Math.max(1, ticks / 20);
        return s < 60 ? s + " s" : s / 60 + " min" + (s % 60 == 0 ? "" : " " + s % 60 + " s");
    }

    /** The wave so far, in words for her ("" when no fight is under way). */
    static String wave(Meeting mt, long now) {
        if (mt.waveStart == Long.MIN_VALUE) return "";
        StringBuilder s = new StringBuilder("A fight is under way: it began ").append(Senses.ago(now - mt.waveStart))
                .append(" (").append(span(now - mt.waveStart)).append(" long)").append("; your arms have killed ").append(mt.waveKills).append(" in it");
        if (mt.waveFallen != null && !mt.waveFallen.isEmpty()) {
            StringBuilder kinds = new StringBuilder();
            for (var e : mt.waveFallen.entrySet()) kinds.append(kinds.length() == 0 ? "" : ", ").append(e.getValue()).append(" ").append(e.getKey());
            s.append(" (").append(kinds).append(")");
        }
        return s.append(".").toString();
    }

    /** Last time each attacker's blows were told (ticks), so a flurry is told once. */
    private static final java.util.Map<UUID, Long> TOLD = new java.util.HashMap<>();
    static final int TELL_AGAIN = 200;

    /**
     * Anything (a creature, another player) attacked her in her vale while she is with someone: the one she is with
     * sees it, and she remembers it for others. The one she is with is told through their own blows (see struck).
     */
    public static void assailed(ArmsMistress her, LivingEntity attacker) {
        MinecraftServer server = her.getServer();
        if (server == null) return;
        Mistress m = Mistress.get(server);
        if (!m.wild() || meeting == null || her != Mistress.wildBody(server) || attacker.getUUID().equals(m.wildFor())) return;
        long now = server.overworld().getGameTime();
        Long last = TOLD.get(attacker.getUUID());
        if (last != null && now - last < TELL_AGAIN) return;
        TOLD.put(attacker.getUUID(), now);
        fight(meeting, now);
        Regard regard = m.regards.get(m.wildFor());
        String who = attacker instanceof ServerPlayer p && Mistress.person(p) ? "another player, " + p.getGameProfile().getName() + ","
                : attacker.getDisplayName().getString().equals(io.github.miguellopesdel.rangi.mistress.mind.Foes.kind(attacker))
                ? attacker.getDisplayName().getString()
                : attacker.getDisplayName().getString() + " (" + io.github.miguellopesdel.rangi.mistress.mind.Foes.kind(attacker) + ")";
        String what = who + " attacked you, " + Math.round(her.distanceTo(attacker)) + " blocks away; it could not hurt you, and your arms answered it.";
        if (regard != null) note(regard, meeting, what, now);
        m.hear(attacker.getDisplayName().getString() + " attacked you in your vale.", now);
    }

    private static void kill(MinecraftServer server, ServerPlayer player, Regard regard, ArmsMistress her, long now) {
        Meeting mt = meeting;
        if (mt == null || mt.hunting) return;
        mt.hunting = regard.hunting = true;
        mt.lastHeard = now;
        her.huntDown(player);
        Rangi.LOGGER.info("Amaya sets her arms on {} to kill them", player.getGameProfile().getName());
        Mistress.get(server).hear("You set your arms on " + player.getGameProfile().getName() + " to kill them.", now);
        if (MindConfig.settings() != null) {
            note(regard, mt, "You sent your arms after the player to kill them.", now);
        } else {
            note(regard, null, "You sent your arms after the player to kill them.", now);
        }
    }

    /** She has chosen them: the arms are theirs, and she leaves her vale for good. */
    private static void bond(MinecraftServer server, ServerPlayer player, ArmsMistress her) {
        if (!RangiPowers.grant(player, RangiAbility.ARMS) && !RangiPowers.can(player, RangiAbility.ARMS)) {
            // someone else bears the arms already: she cannot lend what is lent
            say(her, player, Component.translatable("rangi.amaya.wild.arms_taken"));
            end(server, Mistress.get(server), player, server.overworld().getGameTime(), null);
            return;
        }
        Mistress.bond(server, player.getUUID());
        meeting = null;
        io.github.miguellopesdel.rangi.heart.Hearts.sendState(player); // the wheel (G) learns the arms are theirs
        player.displayClientMessage(Component.translatable("rangi.amaya.bonded"), false);
    }

    // ------------------------------------------------------------------ gifts and trials

    /** Something held out to her in her vale: a flower she takes (her trial's flower meets it); anything else she ignores. */
    @SubscribeEvent
    public static void offered(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof ServerPlayer player)
                || !(event.getTarget() instanceof ArmsMistress her)) return;
        MinecraftServer server = player.server;
        Mistress m = Mistress.get(server);
        if (!m.wild() || meeting == null || her != Mistress.wildBody(server) || !player.getUUID().equals(m.wildFor())) return;
        ItemStack held = event.getItemStack();
        if (held.isEmpty() || !held.is(ItemTags.FLOWERS)) return;
        event.setCanceled(true);
        long now = server.overworld().getGameTime();
        Regard regard = m.regards.computeIfAbsent(player.getUUID(), id -> new Regard());
        String id = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        boolean asked = regard.trial != null && regard.trial.equals("flower:" + id) && !regard.trialMet;
        String name = held.getHoverName().getString();
        if (!player.getAbilities().instabuild) held.shrink(1);
        if (asked) regard.trialMet = true;
        Courtship.judge(regard, new Judgement("", Judgement.Kind.GIFT, asked ? 3 : 1, Judgement.Gesture.NONE, false), meeting.tally, now);
        m.setDirty();
        meeting.lastHeard = now;
        note(regard, MindConfig.settings() != null ? meeting : null,
                player.getGameProfile().getName() + " gave you " + name
                        + (asked ? ", the flower you asked for." : "."), now);
        if (MindConfig.settings() == null) {
            her.react(ArmsMistress.REACT_BOW);
        }
    }

    /**
     * Record deaths during her meeting, end it on her own kill, and notice great foes defeated for her trial.
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void felled(LivingDeathEvent event) {
        LivingEntity fallen = event.getEntity();
        if (fallen.level().isClientSide) return;
        if (!(fallen instanceof ServerPlayer) && meeting != null) slain(fallen, event.getSource());
        if (fallen instanceof ServerPlayer victim && meeting != null) {
            Mistress m = Mistress.get(victim.server);
            if (victim.getUUID().equals(m.wildFor())) {
                long now = victim.server.overworld().getGameTime();
                // (no lambda here: a new one would renumber the command lambdas and break a hotswap into a running game)
                Regard regard = m.regards.get(victim.getUUID());
                if (regard == null) m.regards.put(victim.getUUID(), regard = new Regard());
                regard.deathsInMeetings++;
                regard.inVale = false;
                regard.valePositionKnown = true;
                ArmsMistress her = Mistress.wildBody(victim.server);
                boolean killedByAmaya = her != null && (event.getSource().getEntity() == her
                        || ArmLoot.struckBy(her, victim));
                if (killedByAmaya) {
                    note(regard, null, victim.isCreative() ? "You killed the player while they were in Creative." : "You killed the player.", now);
                } else {
                    // they died before her eyes: she sees how, and it weighs as much as she cared
                    note(regard, meeting, "The player just died before your eyes: " + victim.getCombatTracker().getDeathMessage().getString()
                            + "." + Warmth.grief(regard.feeling), now);
                    ArmsMistress mourner = Mistress.wildBody(victim.server);
                    if (mourner != null && regard.feeling >= 30) mourner.react(ArmsMistress.REACT_COVER);
                }
                m.setDirty();
                if (!killedByAmaya) return;
                regard.killsByAmaya++;
                if (victim.isCreative()) {
                    regard.creativeKills++;
                    regard.creativeKillUnmentioned = true;
                }
                regard.lastKilled = now;
                regard.notBefore = Math.max(regard.notBefore, now + AFTER_MEETING);
                m.setDirty();
                Rangi.LOGGER.info("Amaya killed {}", victim.getGameProfile().getName());
                m.hear("You killed " + victim.getGameProfile().getName() + ".", now);
                Mistress.vanish(victim.server);
                meeting = null;
                return;
            }
        }
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        if (!fallen.getType().is(net.minecraftforge.common.Tags.EntityTypes.BOSSES) && fallen.getMaxHealth() < 150) return;
        Mistress m = Mistress.get(player.server);
        Regard regard = m.regards.get(player.getUUID());
        if (regard != null && "great_foe".equals(regard.trial) && !regard.trialMet) {
            regard.trialMet = true;
            m.setDirty();
        }
    }

    // ------------------------------------------------------------------ small things

    private static void look(MinecraftServer server, ArmsMistress her, UUID at) {
        ServerPlayer player = at == null ? null : server.getPlayerList().getPlayer(at);
        if (player != null && player.level() == her.level()) her.getLookControl().setLookAt(player, 30, 30);
    }

    private static void note(Regard regard, Meeting current, String event, long now) {
        String entry = regard.remember(Regard.EVENT, event);
        if (current == null) return;
        if (!current.talk.due()) current.unjudged = true;
        current.talk.hear("(" + entry + ")", now);
    }

    private static boolean say(ArmsMistress her, ServerPlayer player, Component words) {
        if (her == null || player.hasDisconnected()) return false;
        player.sendSystemMessage(Component.translatable("rangi.mistress.say", her.getDisplayName(), words));
        Mistress m = Mistress.get(player.server);
        Regard regard = m.regards.get(player.getUUID());
        if (regard != null) {
            String line = regard.remember("Amaya", words.getString());
            if (meeting != null && player.getUUID().equals(m.wildFor()))
                meeting.talk.spoken(line, player.server.overworld().getGameTime());
            m.setDirty();
        }
        return true;
    }

    /**
     * Operators' tests: {@code /rangi amaya draw} brings her now to the one who runs it, if they stand in her vale;
     * {@code /rangi amaya regard <player> <feeling>} sets how she feels about someone (−100 to 100).
     */
    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("rangi").then(Commands.literal("amaya")
                .then(Commands.literal("draw").requires(s -> s.hasPermission(2)).executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    MinecraftServer server = ctx.getSource().getServer();
                    Mistress m = Mistress.get(server);
                    if (m.wild() || m.owns() || m.bondedTo() != null || !inHerLands(p)
                            || !draw(server, server.overworld().getGameTime(), true, p)) {
                        ctx.getSource().sendFailure(Component.translatable("rangi.command.amaya_draw_failed"));
                        return 0;
                    }
                    return 1;
                }))
                .then(Commands.literal("regard").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("feeling", IntegerArgumentType.integer(-100, 100)).executes(ctx -> {
                                    ServerPlayer p = EntityArgument.getPlayer(ctx, "player");
                                    Mistress m = Mistress.get(ctx.getSource().getServer());
                                    Regard r = new Regard();
                                    r.feeling = IntegerArgumentType.getInteger(ctx, "feeling");
                                    m.regards.put(p.getUUID(), r);
                                    AmayaMind.resetConversation(p.server, p.getUUID());
                                    if (p.getUUID().equals(m.wildFor())) {
                                        ArmsMistress her = Mistress.wildBody(p.server);
                                        if (her != null) her.huntDown(null);
                                        long now = p.server.overworld().getGameTime();
                                        r.meetings = 1;
                                        r.lastMet = now;
                                        r.valePositionKnown = true;
                                        r.inVale = inHerLands(p);
                                        Courtship.meet(r, now);
                                        meeting = new Meeting(r);
                                        meeting.since = now;
                                        meeting.lastHeard = now;
                                    }
                                    m.setDirty();
                                    ctx.getSource().sendSuccess(() -> Component.translatable("rangi.command.amaya_regard",
                                            p.getDisplayName(), (int) r.feeling), true);
                                    return 1;
                                }))))
                .then(Commands.literal("clearwords").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player()).executes(ctx -> {
                            ServerPlayer p = EntityArgument.getPlayer(ctx, "player");
                            clearWords(p);
                            ctx.getSource().sendSuccess(() -> Component.translatable("rangi.command.amaya_clearwords", p.getDisplayName()), true);
                            return 1;
                        })))
                .then(Commands.literal("forget").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player()).executes(ctx -> {
                            ServerPlayer p = EntityArgument.getPlayer(ctx, "player");
                            forget(p);
                            ctx.getSource().sendSuccess(() -> Component.translatable("rangi.command.amaya_forget", p.getDisplayName()), true);
                            return 1;
                        })))
                .then(Commands.literal("status").requires(s -> s.hasPermission(2))
                        .executes(ctx -> status(ctx.getSource(), ctx.getSource().getPlayer()))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> status(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))));
    }

    /** An operator's look at her: where she is, the meeting under way, and what she makes of this player. */
    static int status(net.minecraft.commands.CommandSourceStack source, ServerPlayer p) {
        MinecraftServer server = source.getServer();
        Mistress m = Mistress.get(server);
        long now = server.overworld().getGameTime();
        List<String> lines = new ArrayList<>();
        lines.add("§5§lAmaya");
        String where = m.bondedTo() != null ? "bonded to " + name(server, m.bondedTo())
                : m.owns() ? "with her owner " + name(server, m.owner())
                : m.wild() ? "in her vale, before " + name(server, m.wildFor()) : "away (not in the world)";
        lines.add("§7state: §f" + where);
        ArmsMistress her = m.wild() ? Mistress.wildBody(server) : Mistress.body(server);
        if (her != null) lines.add("§7body: §f" + Math.round(her.getX()) + " " + Math.round(her.getY()) + " " + Math.round(her.getZ())
                + (p != null && her.level() == p.level() ? " §7(" + Math.round(her.distanceTo(p)) + " blocks from " + p.getGameProfile().getName() + ")" : ""));
        var settings = MindConfig.settings();
        lines.add("§7model: §f" + (settings == null ? "none (fixed lines)" : settings.kind() + " " + settings.model()));
        Meeting mt = meeting;
        if (mt != null) {
            List<String> flags = new ArrayList<>();
            if (mt.confronting) flags.add(mt.leansToKill ? "confronting, leaning to kill" : "confronting");
            if (mt.hunting) flags.add("hunting");
            if (mt.bonding) flags.add("bonding");
            if (mt.stays > 0) flags.add("asked to stay x" + mt.stays);
            if (mt.nudged) flags.add("spoke after silence");
            if (mt.keeping) flags.add("keeping the player in her vale");
            lines.add("§7meeting: §f" + Senses.ago(now - mt.since).replace(" ago", "") + " long, last word "
                    + (mt.lastSpoke == Long.MIN_VALUE ? "none" : Senses.ago(now - mt.lastSpoke))
                    + (mt.talk.waiting() ? ", §ewaiting for the model§f" : "") + (flags.isEmpty() ? "" : ", " + String.join(", ", flags)));
            lines.add("§7body doing: §f" + Conduct.doing());
            var arms = her == null ? null : her.bidden();
            lines.add("§7arms: §f" + (mt.hunting ? "hunting the player" : arms == null ? "resting" : arms.name().toLowerCase(java.util.Locale.ROOT)
                    + (her.ward() != null ? ", keeping " + her.ward().getGameProfile().getName() : "")));
        }
        Regard r = p == null ? null : m.regards.get(p.getUUID());
        if (p != null) {
            if (r == null) {
                lines.add("§7" + p.getGameProfile().getName() + ": §fnever met");
            } else {
                Courtship.fade(r, now);
                lines.add("§7" + p.getGameProfile().getName() + ": §f" + Courtship.standing(r));
                lines.add("§7feeling §f" + Math.round(r.feeling) + "§7  respect §f" + Math.round(r.respect) + "§7  irritation §f"
                        + Math.round(r.irritation) + " §7(" + Courtship.mood(r).split(":")[0] + ")");
                lines.add("§7meetings §f" + r.meetings + "§7 on §f" + r.days + "§7 days, returns §f" + r.returns + "§7, expelled §f"
                        + r.expulsions + "§7, killed §f" + r.killsByAmaya);
                if (r.banishedUntil != Long.MIN_VALUE && now < r.banishedUntil)
                    lines.add("§cbanished §ffor " + (r.banishedUntil - now) / 1200 + " more min");
                if (r.trial != null) lines.add("§7trial: §f" + Courtship.describe(r.trial) + (r.trialMet ? " §a(done)" : " §e(pending)"));
                if (r.promise != null) lines.add("§7promise: §f" + r.promise + " §7(" + Senses.ago(now - r.promisedAt) + ")");
                lines.add("§7memory: §f" + r.lastWords.size() + " lines" + (r.lastWords.isEmpty() ? "" : ", last: " + r.lastWords.get(r.lastWords.size() - 1)));
            }
        }
        if (!m.news.isEmpty()) lines.add("§7vale news: §f" + m.news.size() + ", last: " + m.news.peekLast().what());
        source.sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return 1;
    }

    private static String name(MinecraftServer server, UUID id) {
        if (id == null) return "nobody";
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        return p != null ? p.getGameProfile().getName() : id.toString().substring(0, 8);
    }

    /** She drops what was said with this player and what she asked of them; how she feels about them stays. */
    static void clearWords(ServerPlayer p) {
        Mistress m = Mistress.get(p.server);
        Regard r = m.regards.get(p.getUUID());
        if (r != null) {
            r.resetConversation();
            r.promise = null;
            m.setDirty();
        }
        if (meeting != null && p.getUUID().equals(m.wildFor())) {
            meeting.talk = new Conversation();
            meeting.previousWords = List.of();
        }
        AmayaMind.resetConversation(p.server, p.getUUID());
    }

    /** She forgets this player whole: regard, grudge, ban, words and the model's session; a meeting with them ends. */
    static void forget(ServerPlayer p) {
        MinecraftServer server = p.server;
        Mistress m = Mistress.get(server);
        if (p.getUUID().equals(m.wildFor())) {
            ArmsMistress her = Mistress.wildBody(server);
            if (her != null) her.huntDown(null);
            Mistress.vanish(server);
            meeting = null;
        }
        m.forget(p.getUUID());
        AmayaMind.resetConversation(server, p.getUUID());
    }
}
