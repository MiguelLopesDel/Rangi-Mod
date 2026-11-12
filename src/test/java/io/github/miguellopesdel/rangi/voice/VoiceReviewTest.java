package io.github.miguellopesdel.rangi.voice;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
class VoiceReviewTest {
    private static VoiceInterpreter.Result accepted(boolean execute) {
        return new VoiceInterpreter.Result(new VoiceInterpreter.Intent(new VoiceInterpreter.Option(
                VoiceInterpreter.Kind.ABILITY, 0, 0, "Example", List.of("example")), execute), null);
    }
    @Test void alignmentWarningsRequireReviewInsteadOfDroppingSelections() {
        assertEquals(VoiceInterpreter.Review.CONFIRM, VoiceInterpreter.review(accepted(false), true));
    }
    @Test void alignmentWarningsCannotAuthorizeExecution() {
        assertEquals(VoiceInterpreter.Review.REJECT, VoiceInterpreter.review(accepted(true), true));
    }
    @Test void clearAudioKeepsTheNormalFlow() {
        assertEquals(VoiceInterpreter.Review.DIRECT, VoiceInterpreter.review(accepted(false), false));
        assertEquals(VoiceInterpreter.Review.DIRECT, VoiceInterpreter.review(accepted(true), false));
    }
    @Test void reviewDoesNotTurnAnInvalidIntentIntoAChoice() {
        var result = new VoiceInterpreter.Result(null, "rangi.voice.negative");
        assertEquals(VoiceInterpreter.Review.DIRECT, VoiceInterpreter.review(result, true));
        assertFalse(result.accepted());
    }
}
