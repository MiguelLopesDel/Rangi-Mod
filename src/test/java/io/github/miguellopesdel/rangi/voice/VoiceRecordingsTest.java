package io.github.miguellopesdel.rangi.voice;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class VoiceRecordingsTest {
    private final VoiceRecordings<Object> gate = new VoiceRecordings<>();
    private final UUID player = new UUID(1, 2);
    @Test void oneRecordingCannotExecuteTwice() {
        Object piece = new Object(); assertTrue(gate.begin(player, 1, 0, piece));
        assertSame(piece, gate.take(player, 1, 1000, c -> c == piece));
        assertNull(gate.take(player, 1, 1001, c -> true));
    }
    @Test void replacedPieceOrWorldRejectsAndConsumes() {
        Object piece = new Object(), replacement = new Object(); gate.begin(player, 1, 0, piece);
        assertNull(gate.take(player, 1, 1, c -> c == replacement));
        assertNull(gate.take(player, 1, 2, c -> c == piece));
    }
    @Test void delayedSpeechExpires() {
        gate.begin(player, 1, 0, new Object()); assertNull(gate.take(player, 1, 12_000_000_001L, c -> true));
    }
    @Test void oldResponseOrCancelDoesNotConsumeNewRecording() {
        Object next = new Object(); gate.begin(player, 1, 0, new Object()); gate.begin(player, 2, 300_000_000, next);
        assertNull(gate.take(player, 1, 400_000_000, c -> true)); gate.cancel(player, 1);
        assertSame(next, gate.take(player, 2, 500_000_000, c -> true));
    }
    @Test void floodingCannotReplaceValidRecording() {
        Object first = new Object(); gate.begin(player, 1, 0, first);
        assertFalse(gate.begin(player, 2, 100, new Object()));
        assertSame(first, gate.take(player, 1, 101, c -> true));
    }
    @Test void abandonedRecordingsAreExpiredWithoutAnotherCommand() {
        gate.begin(player, 1, 0, new Object()); gate.expire(12_000_000_001L);
        assertNull(gate.take(player, 1, 12_000_000_002L, c -> true));
    }
    @Test void logoutDropsTicketsAndRateLimit() {
        gate.begin(player, 1, 0, new Object()); gate.remove(player);
        assertNull(gate.take(player, 1, 1, c -> true)); assertTrue(gate.begin(player, 2, 1, new Object()));
    }
}
