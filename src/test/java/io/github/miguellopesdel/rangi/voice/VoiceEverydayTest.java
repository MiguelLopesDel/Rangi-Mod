package io.github.miguellopesdel.rangi.voice;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VoiceEverydayTest {
    private static final java.util.List<VoiceInterpreter.Option> ALL = VoiceOptions.catalog((1 << RangiAbility.values().length) - 1, false, false, true);

    @ParameterizedTest @ValueSource(strings = {"abrir mochila", "abre a mochila", "abre a mochiça", "mochila", "abre o inventário", "abrir a bolsa"})
    void theInventoryOpensBySpeech(String phrase) {
        var r = VoiceInterpreter.resolve(phrase, ALL, true);
        assertTrue(r.accepted(), phrase + ": " + r.error());
        assertEquals(VoiceInterpreter.Kind.INVENTORY, r.intent().option().kind(), phrase);
    }

    @ParameterizedTest @ValueSource(strings = {"parar", "pare", "parem", "chega"})
    void stoppingIsStopping(String phrase) {
        var r = VoiceInterpreter.resolve(phrase, ALL, true);
        assertTrue(r.accepted(), phrase + ": " + r.error());
        assertEquals(VoiceInterpreter.Kind.STOP, r.intent().option().kind(), phrase);
    }

    @ParameterizedTest @ValueSource(strings = {"desligar o aparar", "desativar aparar", "desabilitar o aparar", "desliga a legião", "desativar os braços"})
    void turningOffIsHeardAsTurningOff(String phrase) {
        var r = VoiceInterpreter.resolve(phrase, ALL, false);
        assertTrue(r.accepted(), phrase + ": " + r.error());
        assertEquals(VoiceInterpreter.Switch.OFF, r.intent().turn(), phrase);
        assertEquals(RangiAbility.ARMS.ordinal(), r.intent().option().ability(), phrase);
    }

    private static final int BARRIER = io.github.miguellopesdel.rangi.arms.Legion.Behavior.BARRIER.ordinal();
    private static final int CLOSED = io.github.miguellopesdel.rangi.arms.Legion.Behavior.CLOSED.ordinal();

    @ParameterizedTest @ValueSource(strings = {"tirar cúpula", "tirar a cúpula", "desabilitar cúpula", "desativar escudo",
            "desativar proteção", "desligar a cúpula", "abaixar o escudo", "remover a barreira"})
    void theDomeIsTakenDownBySpeech(String phrase) {
        var r = VoiceInterpreter.resolve(phrase, ALL, false);
        assertTrue(r.accepted(), phrase + ": " + r.error());
        assertEquals(VoiceInterpreter.Switch.OFF, r.intent().turn(), phrase);
        assertEquals(VoiceInterpreter.Kind.ORDER, r.intent().option().kind(), phrase);
        int order = r.intent().option().value();
        assertTrue(order == BARRIER || order == CLOSED, phrase + " -> " + r.intent().option().label());
    }

    @ParameterizedTest @ValueSource(strings = {"cúpula total", "cúpula fechada", "proteção total", "escudo total"})
    void theWholeDomeIsTheShutOne(String phrase) {
        var r = VoiceInterpreter.resolve(phrase, ALL, true);
        assertTrue(r.accepted(), phrase + ": " + r.error());
        assertEquals(VoiceInterpreter.Kind.ORDER, r.intent().option().kind(), phrase);
        assertEquals(CLOSED, r.intent().option().value(), phrase);
        assertEquals(VoiceInterpreter.Switch.NONE, r.intent().turn(), phrase);
    }

    @ParameterizedTest @ValueSource(strings = {"cúpula", "escudo", "proteção"})
    void theDomeIsTheOpenOne(String phrase) {
        var r = VoiceInterpreter.resolve(phrase, ALL, true);
        assertTrue(r.accepted(), phrase + ": " + r.error());
        assertEquals(BARRIER, r.intent().option().value(), phrase);
    }

    @Test
    void turningOnCarriesOutOnlyWhereThatIsAllowedAndARefusalIsRefused() {
        var on = VoiceInterpreter.resolve("ligar o aparar", ALL, true);
        assertEquals(VoiceInterpreter.Switch.ON, on.intent().turn());
        var only = VoiceInterpreter.resolve("ligar o aparar", ALL, false);
        assertTrue(only.accepted());
        assertEquals(VoiceInterpreter.Switch.NONE, only.intent().turn());
        assertFalse(only.intent().execute());
        assertFalse(VoiceInterpreter.resolve("não desligar o aparar", ALL, true).accepted());
    }

    @Test
    void pickingABlockIsTearingUpOne() {
        var r = VoiceInterpreter.resolve("pegar bloco", VoiceOptions.catalog((1 << RangiAbility.values().length) - 1, false, false, false), true);
        assertTrue(r.accepted(), r.error());
        assertEquals(VoiceInterpreter.Kind.SCOPE, r.intent().option().kind());
        assertEquals(0, r.intent().option().value());
    }

    @Test
    void stoppingTimeIsStillTheTimePowerAndARefusalIsNotAStop() {
        var r = VoiceInterpreter.resolve("parar o tempo", ALL, true);
        assertTrue(r.accepted(), r.error());
        assertEquals(VoiceInterpreter.Kind.ABILITY, r.intent().option().kind());
        assertEquals(RangiAbility.LAUNCH.ordinal(), r.intent().option().ability());
        assertFalse(VoiceInterpreter.resolve("não parar", ALL, true).accepted());
    }
}
