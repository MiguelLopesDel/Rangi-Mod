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

    @Test
    void stoppingTimeIsStillTheTimePowerAndARefusalIsNotAStop() {
        var r = VoiceInterpreter.resolve("parar o tempo", ALL, true);
        assertTrue(r.accepted(), r.error());
        assertEquals(VoiceInterpreter.Kind.ABILITY, r.intent().option().kind());
        assertEquals(RangiAbility.LAUNCH.ordinal(), r.intent().option().ability());
        assertFalse(VoiceInterpreter.resolve("não parar", ALL, true).accepted());
    }
}
