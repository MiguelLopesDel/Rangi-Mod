package io.github.miguellopesdel.rangi.voice;

import io.github.miguellopesdel.rangi.client.voice.MicrophoneCapture;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VoiceSignalTest {
    private static void tone(byte[] pcm, int from, int samples, double amplitude) {
        for (int i = 0; i < samples; i++) {
            short value = (short)(32767 * amplitude * Math.sin(i * 2 * Math.PI * 220 / 16000));
            pcm[from + i * 2] = (byte)value;
            pcm[from + i * 2 + 1] = (byte)(value >>> 8);
        }
    }
    @Test void pausesDoNotDiluteAudibleSignal() {
        byte[] pcm = new byte[256000];
        tone(pcm, 32000, 4800, 0.02);
        assertTrue(MicrophoneCapture.rms(pcm) < 0.008);
        assertTrue(MicrophoneCapture.hasSignal(pcm, 0.008));
    }
    @Test void silenceAndBriefClicksDoNotPass() {
        byte[] pcm = new byte[64000];
        assertFalse(MicrophoneCapture.hasSignal(pcm, 0.008));
        tone(pcm, 0, 320, 0.5);
        assertFalse(MicrophoneCapture.hasSignal(pcm, 0.008));
    }
    @Test void quietInputCanUseLowerThreshold() {
        byte[] pcm = new byte[32000];
        tone(pcm, 0, 4800, 0.005);
        assertFalse(MicrophoneCapture.hasSignal(pcm, 0.008));
        assertTrue(MicrophoneCapture.hasSignal(pcm, 0.002));
    }
}
