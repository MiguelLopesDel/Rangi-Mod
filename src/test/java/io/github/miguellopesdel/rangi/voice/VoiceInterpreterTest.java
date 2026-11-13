package io.github.miguellopesdel.rangi.voice;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.miguellopesdel.rangi.voice.VoiceInterpreter.Kind.*;

class VoiceInterpreterTest {
    private static VoiceInterpreter.Option option(VoiceInterpreter.Kind k, int value, String... aliases) {
        return new VoiceInterpreter.Option(k, 22, value, aliases[0], List.of(aliases));
    }
    private static final List<VoiceInterpreter.Option> OPTIONS = List.of(
            option(ABILITY, -1, "bracos", "sombras"), option(ABILITY, 7, "arrancar", "arrancar os blocos", "arrancar blocos"),
            option(UPROOT_FATE, 1, "arremessar"), option(UPROOT_FATE, 4, "devolver"), option(UPROOT_FATE, 3, "cravar no chao"));
    @ParameterizedTest @ValueSource(strings = {"Usar sombras modo arrancar", "usar braços para arrancar os blocos", "Arrancar blocos!"})
    void naturalSelectionDoesNotExecute(String phrase) {
        var r = VoiceInterpreter.resolve(phrase, OPTIONS, true);
        assertTrue(r.accepted(), r.error()); assertEquals(7, r.intent().option().value()); assertFalse(r.intent().execute());
    }
    @Test void finalImperativeMayExecute() {
        var r = VoiceInterpreter.resolve("arremessar agora", OPTIONS, true);
        assertTrue(r.accepted()); assertTrue(r.intent().execute()); assertEquals(UPROOT_FATE, r.intent().option().kind());
    }
    @Test void plainFateOnlySelects() { assertFalse(VoiceInterpreter.resolve("modo arremessar", OPTIONS, true).intent().execute()); }
    @ParameterizedTest @ValueSource(strings = {"não arremessar agora", "nunca arremessar", "se eu arremessar agora", "talvez devolver", "quando arremessar", "sem arremessar"})
    void rejectsNegationAndConditionalSpeech(String phrase) { assertFalse(VoiceInterpreter.resolve(phrase, OPTIONS, true).accepted()); }
    @Test void executionCanBeDisabled() {
        assertEquals("rangi.voice.execution_disabled", VoiceInterpreter.resolve("arremessar agora", OPTIONS, false).error());
        assertTrue(VoiceInterpreter.resolve("modo arremessar", OPTIONS, false).accepted());
    }
    @ParameterizedTest @ValueSource(strings = {"arremessar ou devolver agora", "devolver e cravar no chão", "arremessar e cravar no chão agora"})
    void incompatibleFatesAreNotChosenByLongestName(String text) { assertEquals("rangi.voice.ambiguous", VoiceInterpreter.resolve(text, OPTIONS, true).error()); }
    @Test void noUnownedAbilityInVocabulary() { assertFalse(VoiceInterpreter.resolve("buraco negro", OPTIONS, true).accepted()); }
    @Test void unknownAndOversizedInput() {
        assertFalse(VoiceInterpreter.resolve("bom dia", OPTIONS, true).accepted());
        assertFalse(VoiceInterpreter.resolve("arremessar " + "x".repeat(256), OPTIONS, true).accepted());
    }
    @Test void cancelAlwaysCancelsEvenWithOtherWords() {
        assertEquals(CANCEL, VoiceInterpreter.resolve("cancelar arremessar agora", OPTIONS, true).intent().option().kind());
    }
    @Test void helpIsNotExecution() { assertEquals(HELP, VoiceInterpreter.resolve("o que posso fazer", OPTIONS, true).intent().option().kind()); }
    @Test void aCorruptedActionCannotFallBackToAnUnrelatedNoun() {
        assertFalse(VoiceInterpreter.resolve("ero agarra criatura", List.of(option(ABILITY, 4, "criatura")), true).accepted());
        assertFalse(VoiceInterpreter.resolve("sila arremessar agora", OPTIONS, true).accepted());
        assertFalse(VoiceInterpreter.resolve("bom dia arremessar agora", OPTIONS, true).accepted());
    }
    @ParameterizedTest @ValueSource(strings = {"usar sombras modo arranca", "usar sombra modo arrancá", "arranca os bloco", "selecionar arrancar blocu"})
    void aWordMisheardByALetterOrTwoIsStillTheCommand(String phrase) {
        var r = VoiceInterpreter.resolve(phrase, OPTIONS, true);
        assertTrue(r.accepted(), phrase + ": " + r.error()); assertEquals(7, r.intent().option().value());
    }
    @Test void refusalsFillersAndStrangersAreNeverMadeIntoCommands() {
        // (said, a refusal stays one; a filler is not turned into a command word; a word unlike any stays strange)
        assertFalse(VoiceInterpreter.resolve("nao arremessa agora", OPTIONS, true).accepted());
        assertEquals("queria usar sombras", VoiceInterpreter.correct("queria usar sombras", OPTIONS));
        assertFalse(VoiceInterpreter.resolve("pizza arremessar", OPTIONS, true).accepted());
    }
    @Test void sameAliasForDifferentAbilitiesIsAmbiguous() {
        var r = VoiceInterpreter.resolve("dividir", List.of(option(ABILITY, 0, "dividir"),
                new VoiceInterpreter.Option(ABILITY, 1, 0, "dividir", List.of("dividir"))), true);
        assertEquals("rangi.voice.ambiguous", r.error());
    }
}
