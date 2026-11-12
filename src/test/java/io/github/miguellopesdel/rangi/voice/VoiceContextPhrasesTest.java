package io.github.miguellopesdel.rangi.voice;

import io.github.miguellopesdel.rangi.ability.*;
import io.github.miguellopesdel.rangi.arms.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VoiceContextPhrasesTest {
    private static final int ARMS = 1 << RangiAbility.ARMS.ordinal();
    private static void target(String phrase, boolean piece, boolean mob, VoiceInterpreter.Kind kind, int mode) {
        var result = VoiceInterpreter.resolve(phrase, VoiceOptions.catalog(ARMS, piece, mob, false), true);
        assertTrue(result.accepted(), phrase + ": " + result.error());
        assertEquals(kind, result.intent().option().kind(), phrase);
        assertEquals(mode, result.intent().option().value(), phrase);
        assertFalse(result.intent().execute(), phrase);
    }
    @Test void shortMiningCommandsSelectTheOwnedTechnique() {
        for (String phrase : new String[]{"garimpo", "modo garimpo", "garimpar", "buscar minérios", "modo mineração"})
            target(phrase, false, false, VoiceInterpreter.Kind.ABILITY, 6);
    }
    @Test void sameVerbRoutesToTheHeldTarget() {
        for (String phrase : new String[]{"jogar", "lançar", "arremessar"}) {
            target(phrase, true, false, VoiceInterpreter.Kind.UPROOT_FATE, Uproot.Fate.HURL.ordinal());
            target(phrase, false, true, VoiceInterpreter.Kind.GRASP_FATE, Grasp.Fate.HURL.ordinal());
            assertFalse(VoiceInterpreter.resolve(phrase, VoiceOptions.catalog(ARMS, false, false, false), true).accepted());
            assertEquals("rangi.voice.ambiguous", VoiceInterpreter.resolve(phrase, VoiceOptions.catalog(ARMS, true, true, false), true).error());
        }
    }
    @Test void explicitTargetResolvesConcurrentPieceAndCreature() {
        target("jogar a peça", true, true, VoiceInterpreter.Kind.UPROOT_FATE, Uproot.Fate.HURL.ordinal());
        target("jogar o inimigo", true, true, VoiceInterpreter.Kind.GRASP_FATE, Grasp.Fate.HURL.ordinal());
        target("devolver ao lugar original", true, false, VoiceInterpreter.Kind.UPROOT_FATE, Uproot.Fate.RETURN.ordinal());
    }
    @Test void tableCannotBypassOwnershipNegationOrExecutionPreference() {
        var options = VoiceOptions.catalog(ARMS, true, false, false);
        assertTrue(VoiceInterpreter.resolve("garimpo", options, false).accepted());
        assertFalse(VoiceInterpreter.resolve("não garimpo", options, true).accepted());
        assertFalse(VoiceInterpreter.resolve("talvez garimpo", options, true).accepted());
        assertFalse(VoiceInterpreter.resolve("jogar agora", options, false).accepted());
        assertFalse(VoiceInterpreter.resolve("garimpo", VoiceOptions.catalog(0, true, true, true), true).accepted());
    }
    @Test void contextPhrasesAreReservedInTheAcousticGrammar() {
        int all = (1 << RangiAbility.values().length) - 1;
        var grammar = VoiceOptions.grammar(VoiceOptions.catalog(all, true, true, true));
        for (String phrase : new String[]{"garimpo", "modo garimpo", "jogar peca", "jogar inimigo", "devolver ao lugar original"})
            assertTrue(grammar.phrases().contains(VoiceInterpreter.normalize(phrase)), phrase);
    }
}
