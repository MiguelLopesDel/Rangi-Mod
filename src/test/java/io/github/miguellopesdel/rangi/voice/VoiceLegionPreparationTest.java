package io.github.miguellopesdel.rangi.voice;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.arms.Legion;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class VoiceLegionPreparationTest {
    @Test void huntCanBePreparedBeforeSummoning() {
        var options = VoiceOptions.catalog(1 << RangiAbility.ARMS.ordinal(), false, false, false);
        for(String phrase : new String[]{"caçar", "modo caçar", "cassar", "modo de caça", "legião caçar"}) {
            var r = VoiceInterpreter.resolve(phrase, options, false);
            assertTrue(r.accepted(), phrase + ": " + r.error());
            assertEquals(VoiceInterpreter.Kind.ORDER, r.intent().option().kind());
            assertEquals(Legion.Behavior.ATTACK.ordinal(),r.intent().option().value());
            assertFalse(r.intent().execute());
        }
        var grammar = VoiceOptions.grammar(options);
        assertTrue(grammar.phrases().contains("cacar"));
        assertTrue(grammar.phrases().contains("modo cacar"));
    }
    @Test void unavailableArmsAndNegationsStillDoNotPrepareOrders() {
        var available = VoiceOptions.catalog(1 << RangiAbility.ARMS.ordinal(), false, false, false);
        assertFalse(VoiceInterpreter.resolve("não caçar",available,true).accepted());
        assertFalse(VoiceInterpreter.resolve("caçar agora",available,false).accepted());
        assertFalse(VoiceInterpreter.resolve("caçar",VoiceOptions.catalog(0,false,false,false),true).accepted());
    }
}
