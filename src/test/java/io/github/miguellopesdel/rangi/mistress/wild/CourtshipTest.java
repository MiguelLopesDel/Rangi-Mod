package io.github.miguellopesdel.rangi.mistress.wild;

import io.github.miguellopesdel.rangi.mistress.mind.AmayaPrompt;
import io.github.miguellopesdel.rangi.mistress.mind.Family;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourtshipTest {
    private static Judgement said(Judgement.Kind kind, int intensity) {
        return new Judgement("", kind, intensity, Judgement.Gesture.NONE, false);
    }

    private static Regard met(long now) {
        Regard r = new Regard();
        r.meetings = 1;
        Courtship.meet(r, now);
        return r;
    }

    @Test
    void theModelsAnswerIsReadEvenWhenItIsUntidy() {
        Judgement j = Judgement.parse("```json\n{\"say\":\"Hm.\",\"kind\":\"Flattery\",\"intensity\":7,\"gesture\":\"scorn\",\"leave\":true}\n```");
        assertEquals("Hm.", j.say());
        assertEquals(Judgement.Kind.FLATTERY, j.kind());
        assertEquals(3, j.intensity(), "intensity is kept within 1 to 3");
        assertEquals(Judgement.Gesture.SCORN, j.gesture());
        assertTrue(j.leave());
        Judgement plain = Judgement.parse("Só palavras, sem JSON.");
        assertEquals("Só palavras, sem JSON.", plain.say());
        assertEquals(Judgement.Kind.NEUTRAL, plain.kind());
        assertEquals(Judgement.Kind.NEUTRAL, Judgement.parse("{\"say\":\"x\",\"kind\":\"bribery\"}").kind());
    }

    @Test
    void noMeetingAndNoDayCanWinHer() {
        Regard r = met(0);
        Courtship.Meeting m = new Courtship.Meeting();
        for (int i = 0; i < 30; i++) Courtship.judge(r, said(Judgement.Kind.KINDNESS, 3), m, 10 + i);
        assertTrue(r.feeling <= Courtship.PER_MEETING + 1e-9, "one meeting: " + r.feeling);
        Courtship.meet(r, 100);
        Courtship.Meeting second = new Courtship.Meeting();
        for (Judgement.Kind k : List.of(Judgement.Kind.SINCERE, Judgement.Kind.HUMOR, Judgement.Kind.COURAGE, Judgement.Kind.CURIOSITY)) {
            Courtship.judge(r, said(k, 3), second, 110);
        }
        assertTrue(r.feeling <= Courtship.PER_DAY + 1e-9, "one day: " + r.feeling);
        Courtship.meet(r, Courtship.DAY + 5);
        Courtship.judge(r, said(Judgement.Kind.SINCERE, 3), new Courtship.Meeting(), Courtship.DAY + 6);
        assertTrue(r.feeling > Courtship.PER_DAY - 1e-9, "a new day allows more");
        assertEquals(2, r.days);
    }

    @Test
    void theSameKindnessTwiceIsWorthLess() {
        Regard r = met(0);
        Courtship.Meeting m = new Courtship.Meeting();
        Courtship.judge(r, said(Judgement.Kind.HUMOR, 2), m, 1);
        double first = r.feeling;
        Courtship.judge(r, said(Judgement.Kind.HUMOR, 2), m, 2);
        assertEquals(first / 2, r.feeling - first, 1e-9);
    }

    @Test
    void beggingForHerPowerGratesMoreEachTimeUntilSheDrivesThemOut() {
        Regard r = met(0);
        Courtship.Meeting m = new Courtship.Meeting();
        Courtship.Outcome outcome = Courtship.Outcome.NONE;
        int asks = 0;
        while (outcome != Courtship.Outcome.EXPEL && outcome != Courtship.Outcome.ATTACK && asks < 20) {
            outcome = Courtship.judge(r, said(Judgement.Kind.DEMAND, 2), m, asks++);
        }
        assertEquals(Courtship.Outcome.EXPEL, outcome, "begging gets them sent away, never attacked");
        assertTrue(asks <= 5, "asked " + asks + " times");
        assertTrue(r.feeling < 0 && r.respect < 0);
    }

    @Test
    void aSeriousThreatTurnsHerAtOnceAndIrritationFadesWithTime() {
        Regard r = met(0);
        assertEquals(Courtship.Outcome.ATTACK, Courtship.judge(r, said(Judgement.Kind.THREAT, 3), new Courtship.Meeting(), 1));
        Regard calm = met(0);
        Courtship.judge(calm, said(Judgement.Kind.INSULT, 3), new Courtship.Meeting(), 0);
        assertEquals(36, calm.irritation, 1e-9);
        Courtship.meet(calm, Courtship.MINUTE * 40);
        assertEquals(0, calm.irritation, 1e-9);
    }

    @Test
    void aTrialComesWithRespectAndTheBondNeedsEverything() {
        Regard r = met(0);
        r.feeling = 45;
        r.respect = 25;
        assertTrue(Courtship.trialDue(r));
        r.trial = Courtship.chooseTrial(new SplittableRandom(1));
        assertNotNull(Courtship.describe(r.trial));
        assertFalse(Courtship.trialDue(r));
        r.feeling = 85;
        r.respect = 50;
        r.days = Courtship.BOND_DAYS;
        assertFalse(Courtship.bondReady(r), "the trial is not met");
        r.trialMet = true;
        assertTrue(Courtship.bondReady(r));
        r.irritation = 30;
        assertFalse(Courtship.bondReady(r), "not while she is irritated");
        r.irritation = 0;
        r.days = Courtship.BOND_DAYS - 1;
        assertFalse(Courtship.bondReady(r), "not before enough days");
        r.days = Courtship.BOND_DAYS;
        assertEquals(Courtship.Outcome.BOND, Courtship.judge(r, said(Judgement.Kind.NEUTRAL, 1), new Courtship.Meeting(), 5));
    }

    @Test
    void everyTrialCanBeChosenAndToldInWords() {
        SplittableRandom random = new SplittableRandom(9);
        java.util.Set<String> kinds = new java.util.HashSet<>();
        for (int i = 0; i < 200; i++) {
            String t = Courtship.chooseTrial(random);
            kinds.add(t.startsWith("flower:") ? "flower" : t);
            assertFalse(Courtship.describe(t).equals(t), t);
        }
        assertEquals(java.util.Set.of("flower", "rain_night", "great_foe"), kinds);
    }

    @Test
    void resettingConversationClearsSavedDialogueForTheNextMeeting() {
        Regard memory = new Regard();
        memory.remember("Dev", "What happened here?");
        memory.updatePending("{\"pending_ids\":[1]}");
        memory.creativeKillUnmentioned = true;
        memory.creativeKills = 1;
        memory.resetConversation();
        Regard restored = Regard.load(memory.save());
        assertTrue(restored.lastWords.isEmpty());
        assertNull(restored.recall(1));
        assertTrue(restored.unfinished().isEmpty());
        assertFalse(restored.creativeKillUnmentioned);
        assertEquals(1, restored.creativeKills);
    }

    @Test
    void openQuestionsKeepTheirSourceAfterTheRecentWindowRollsOver() {
        Regard memory = new Regard();
        String question = memory.remember("Dev", "Can I return the missing book?");
        memory.remember("Game event", "Rain began.");
        memory.updatePending("{\"pending_ids\":[1,2,999]}");
        for (int i = 0; i < AmayaWild.WORDS_KEPT + 10; i++) memory.remember("Amaya", "Later.");
        Regard loaded = Regard.load(memory.save());
        assertFalse(loaded.lastWords.contains(question));
        assertEquals(question, loaded.recall(1));
        assertEquals(question, loaded.unfinished());
        loaded.updatePending("{\"pending_ids\":[]}");
        assertTrue(loaded.unfinished().isEmpty());
    }

    @Test
    void conversationMemoryKeepsItsMessageSequenceAcrossSaves() {
        var old = new net.minecraft.nbt.CompoundTag();
        var words = new net.minecraft.nbt.ListTag();
        words.add(net.minecraft.nbt.StringTag.valueOf("Bob: oi"));
        old.put("LastWords", words);
        Regard regard = Regard.load(old);
        assertEquals(List.of("#1 Bob: oi"), regard.lastWords);
        assertEquals("#2 Amaya: Você voltou.", regard.remember("Amaya", "Você voltou."));
        regard.returns = 3;
        regard.deathsInMeetings = 2;
        regard.killsByAmaya = 1;
        regard.creativeKills = 1;
        regard.creativeKillUnmentioned = true;

        Regard reloaded = Regard.load(regard.save());
        assertEquals(regard.lastWords, reloaded.lastWords);
        assertEquals("#3 Bob: sim", reloaded.remember("Bob", "sim"));
        assertEquals(3, reloaded.returns);
        assertEquals(2, reloaded.deathsInMeetings);
        assertEquals(1, reloaded.killsByAmaya);
        assertEquals(1, reloaded.creativeKills);
        assertTrue(reloaded.creativeKillUnmentioned);
    }

    @Test
    void theStrangersPromptCarriesTheStateAndTheAnswerFormatForEveryFamily() {
        var now = new AmayaPrompt.Context("Bob", "-", "night", "rain", "overworld, shadow vale", "unhurt", "none", "nothing", List.of(), "pt_br");
        var e = new AmayaPrompt.Encounter("Bob", "curious: they are odd", "wary", 3, 2, List.of("Bob: oi", "Amaya: Hm."),
                "you know of 2 other people in this world; 1 of them have met you", "Ask them, in your words, to bring you a cornflower.", 2, 3, 2, 1, true);
        for (Family f : List.of(Family.CLAUDE, Family.GEMINI, Family.OPENAI, Family.LOCAL)) {
            String p = AmayaPrompt.stranger(f, now, e, false);
            assertTrue(p.contains("curious: they are odd") && p.contains("wary") && p.contains("cornflower"), f.name());
            assertTrue(p.contains("\"say\"") && p.contains("flattery"), f + " states the answer format");
            assertTrue(p.contains("Recorded returns to your vale: 2") && p.contains("kills by your hand: 2"), f.name());
            assertTrue(p.contains("Place: overworld, shadow vale") && p.contains("Danger near the player: none"), f.name());
            assertTrue(p.contains("Bob: oi"), f + " remembers the last words");
            assertFalse(p.contains("%s"), f.name());
        }
        assertTrue(AmayaPrompt.stranger(Family.GEMINI, now, e, true).startsWith("You are playing a character"));
        for (Family f : List.of(Family.CLAUDE, Family.GEMINI, Family.OPENAI, Family.LOCAL)) {
            assertTrue(AmayaPrompt.stranger(f, now, e, false).contains("Portuguese (Brazil)"), f + " names her language");
        }
    }

    @Test
    void oneHarmlessBlowIsToleratedButBlowsAddUpToBeingSentAway() {
        Regard r = met(0);
        Courtship.Meeting m = new Courtship.Meeting();
        assertEquals(Courtship.Outcome.NONE, Courtship.struck(r, m, 0));
        assertEquals(5, r.irritation, 1e-9);
        assertEquals(-1, r.feeling, 1e-9);
        assertEquals(null, Courtship.struck(r, m, Courtship.STRIKE_GAP - 1), "a flurry counts once");
        Courtship.Outcome outcome = Courtship.Outcome.NONE;
        int blows = 1;
        for (long t = 100; outcome != Courtship.Outcome.EXPEL && outcome != Courtship.Outcome.ATTACK; t += 100) {
            outcome = Courtship.struck(r, m, t);
            blows++;
        }
        assertEquals(Courtship.Outcome.EXPEL, outcome, "blows get them sent away before she turns on them");
        assertEquals(5, blows, "irritation fades a little between blows, so it takes the fifth");
        assertTrue(r.feeling < -10 && r.respect < 0);
    }

    @Test
    void blowsInAnotherMeetingStartTolerantAgain() {
        Regard r = met(0);
        Courtship.struck(r, new Courtship.Meeting(), 0);
        Courtship.struck(r, new Courtship.Meeting(), Courtship.MINUTE * 30);
        assertEquals(5, r.irritation, 1e-9, "the first blow's irritation faded; the next meeting's first blow is mild again");
    }

    @Test
    void oneSheDroveOutWhoComesBackWhileKeptOutIsATrespasser() {
        Regard r = met(0);
        assertFalse(Courtship.trespassing(r, 0), "never driven out");
        r.expulsions = 1;
        r.expelledAt = 0;
        r.banishedUntil = Courtship.DAY;
        assertTrue(Courtship.trespassing(r, 100));
        assertFalse(Courtship.trespassing(r, Courtship.DAY), "the ban is over");
        r.lastKilled = 200;
        assertFalse(Courtship.trespassing(r, 300), "left be a little after she killed them");
        assertTrue(Courtship.trespassing(r, 200 + Courtship.SPARED_AFTER_KILLING));
    }

    @Test
    void oneSheHatesAndDroveOutBeforeIsFacedEvenAfterTheBan() {
        Regard r = met(0);
        r.feeling = -80;
        assertFalse(Courtship.confronts(r, Courtship.DAY * 3), "hated but never driven out: driven out first");
        r.expulsions = 1;
        assertTrue(Courtship.confronts(r, Courtship.DAY * 3));
    }

    @Test
    void withoutAModelTheChanceSheKillsGrowsWithEachExpulsionAndHerDislike() {
        Regard r = met(0);
        r.expulsions = 1;
        double once = Courtship.killChance(r);
        r.expulsions = 3;
        double thrice = Courtship.killChance(r);
        r.feeling = -100;
        r.irritation = 80;
        double hated = Courtship.killChance(r);
        assertTrue(once < thrice && thrice < hated, once + " " + thrice + " " + hated);
        assertTrue(once >= .1 && hated <= .95);
    }

    @Test
    void theModelsChoiceAndTheConfrontationAreReadAndTold() {
        Judgement j = Judgement.parse("{\"say\":\"Eu avisei.\",\"kind\":\"neutral\",\"action\":\"kill\"}");
        assertEquals(Judgement.Action.KILL, j.action());
        assertEquals(Judgement.Action.NONE, Judgement.parse("{\"say\":\"x\",\"action\":\"forgive\"}").action());
        assertEquals(Judgement.Action.NONE, Judgement.parse("{\"say\":\"x\"}").action());
        Regard r = met(0);
        r.expulsions = 2;
        r.expelledAt = 0;
        String told = Courtship.confrontation(r, "Bob", true);
        assertTrue(told.contains("told them to stay away") && told.contains("action kill"), told);
        assertTrue(told.contains("lean towards killing"));
        assertTrue(Courtship.confrontation(r, "Bob", false).contains("lean towards sparing"));
        Regard striker = met(0);
        assertTrue(Courtship.confrontation(striker, "Bob", true).startsWith("Bob has been striking at you"),
                "a confrontation begun by blows, with no expulsion before");
    }

    @Test
    void aGreetingIsNeverSentAwayForOldIrritation() {
        Regard r = met(0);
        r.irritation = 75;
        r.irritatedAt = 1;
        assertEquals(Courtship.Outcome.COLD, Courtship.judge(r, said(Judgement.Kind.NEUTRAL, 1), new Courtship.Meeting(), 1),
                "a plain hello from one she is still cross with is answered coldly, not with expulsion");
        assertEquals(Courtship.Outcome.EXPEL, Courtship.judge(r, said(Judgement.Kind.DEMAND, 1), new Courtship.Meeting(), 1),
                "but anything that grates sends them away");
    }

    @Test
    void repeatedGameEventsAreCountedNotRepeated() {
        Regard r = new Regard();
        r.remember("Bob", "hi");
        r.remember(Regard.EVENT, "The player returned to the vale.");
        r.remember(Regard.EVENT, "You met the player again in the vale.");
        r.remember(Regard.EVENT, "The player returned to the vale.");
        String folded = r.remember(Regard.EVENT, "You met the player again in the vale.");
        assertEquals(3, r.lastWords.size());
        assertTrue(folded.endsWith("again in the vale. (x2)"), folded);
        assertEquals(folded, r.recall(3));
        r.remember("Bob", "still here");
        r.remember(Regard.EVENT, "The player returned to the vale.");
        assertEquals(5, r.lastWords.size(), "after words are said, the event is new again");
    }

    @Test
    void aMeetingUnderWayOutlivesARestart() {
        Regard r = met(0);
        r.confronting = true;
        r.hunting = true;
        Regard back = Regard.load(r.save());
        assertTrue(back.confronting && back.hunting);
        assertFalse(back.leansToKill);
    }

    @Test
    void herAnswerCarriesWhatHerBodyDoes() {
        Judgement j = Judgement.parse("{\"say\": \"Vem.\", \"kind\": \"neutral\", \"gesture\": \"look away\", \"face\": \"smirk\","
                + " \"move\": \"lead\", \"lead_to\": \"water\", \"stay\": true, \"promise\": \"next rainy night\"}");
        assertEquals(Judgement.Gesture.LOOK_AWAY, j.gesture());
        assertEquals(Judgement.Face.SMIRK, j.face());
        assertEquals(Judgement.Move.LEAD, j.move());
        assertEquals("water", j.leadTo());
        assertTrue(j.stay());
        assertEquals("next rainy night", j.promise());
        assertEquals(Judgement.Move.NONE, Judgement.parse("{\"say\": \"Hm.\", \"move\": \"fly\"}").move(), "an unknown move is none");
    }

    @Test
    void sheKnowsPlacesByTheirWordsInEitherTongue() {
        assertNotNull(Conduct.blockKind("the lake"));
        assertNotNull(Conduct.blockKind("flores"));
        assertNotNull(Conduct.blockKind("arvore"));
        assertNull(Conduct.blockKind("the moon"));
    }

    @Test
    void aPromiseIsKeptAcrossSaves() {
        Regard r = met(0);
        r.promise = "bring a flower";
        r.promisedAt = 42;
        Regard back = Regard.load(r.save());
        assertEquals("bring a flower", back.promise);
        assertEquals(42, back.promisedAt);
    }

    @Test
    void herAbilitiesAreListedAndNamedLoosely() {
        assertEquals(Powers.Ability.SHUT, Powers.Ability.of("shut dome"));
        assertEquals(Powers.Ability.STRIKE, Powers.Ability.of(" Strike "));
        assertNull(Powers.Ability.of("fireball"));
        String list = Powers.catalogue(null);
        for (Powers.Ability a : Powers.Ability.values()) assertTrue(list.contains("- " + a.name().toLowerCase(java.util.Locale.ROOT) + ":"), a.name());
        assertTrue(list.contains("Your arms now: resting"));
        Judgement j = Judgement.parse("{\"say\": \"Fique atras de mim.\", \"ability\": \"shield\", \"ability_target\": \"\"}");
        assertEquals("shield", j.ability());
    }

    @Test
    void sheSoftensAsSheGrowsFond() {
        assertEquals("", Warmth.toward(-10));
        assertTrue(Warmth.toward(5).startsWith("Reserved"));
        assertTrue(Warmth.toward(70).contains("hurts"));
        assertTrue(Warmth.toward(95).startsWith("Tender"));
        assertEquals("", Warmth.grief(10));
        assertTrue(Warmth.grief(70).contains("hurts"));
        assertEquals(1, Warmth.patience(-20));
        assertTrue(Warmth.patience(90) < .5);
    }
}
