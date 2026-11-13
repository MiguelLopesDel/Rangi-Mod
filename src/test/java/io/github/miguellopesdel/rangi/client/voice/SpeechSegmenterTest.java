package io.github.miguellopesdel.rangi.client.voice;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SpeechSegmenterTest {
    /** One 20 ms frame of a tone at this amplitude (0..1). */
    private static byte[] frame(double amplitude, int index) {
        byte[] out = new byte[SpeechSegmenter.FRAME];
        for (int i = 0; i < out.length / 2; i++) {
            short v = (short) (Math.sin((index * 320 + i) * 2 * Math.PI * 220 / 16000) * amplitude * 32767);
            out[2 * i] = (byte) v;
            out[2 * i + 1] = (byte) (v >> 8);
        }
        return out;
    }

    private static List<byte[]> run(SpeechSegmenter s, double[]... spans) {
        List<byte[]> heard = new ArrayList<>();
        int index = 0;
        for (double[] span : spans) {
            for (int i = 0; i < (int) span[1]; i++) {
                byte[] said = s.feed(frame(span[0], index++));
                if (said != null) heard.add(said);
            }
        }
        return heard;
    }

    @Test
    void twoCommandsSeparatedByAPauseComeOutApart() {
        var heard = run(new SpeechSegmenter(0.008, 700), new double[]{0.001, 50}, new double[]{0.2, 40},
                new double[]{0.001, 60}, new double[]{0.2, 30}, new double[]{0.001, 60});
        assertEquals(2, heard.size());
        // each keeps its speech, a little before it and only a little of the pause after
        int first = heard.get(0).length / SpeechSegmenter.FRAME;
        assertTrue(first >= 40 && first <= 40 + 15 + 10 + 1, "frames " + first);
    }

    @Test
    void aShortBreathInsideACommandDoesNotSplitIt() {
        var heard = run(new SpeechSegmenter(0.008, 700), new double[]{0.2, 30}, new double[]{0.001, 15},
                new double[]{0.2, 30}, new double[]{0.001, 60});
        assertEquals(1, heard.size());
    }

    @Test
    void quietRoomAndShortClicksSayNothing() {
        assertTrue(run(new SpeechSegmenter(0.008, 700), new double[]{0.003, 300}).isEmpty());
        assertTrue(run(new SpeechSegmenter(0.008, 700), new double[]{0.001, 20}, new double[]{0.3, 4},
                new double[]{0.001, 80}).isEmpty());
    }

    @Test
    void endlessTalkIsCutIntoPiecesTheRecognizerTakes() {
        // words on and on, only the breaths between them quiet
        double[][] talk = new double[120][];
        for (int i = 0; i < talk.length; i++) talk[i] = i % 2 == 0 ? new double[]{0.2, 15} : new double[]{0.001, 3};
        var heard = run(new SpeechSegmenter(0.008, 700), talk);
        assertTrue(heard.size() >= 2);
        for (byte[] said : heard) assertTrue(said.length / SpeechSegmenter.FRAME <= SpeechSegmenter.MAX_FRAMES);
    }

    @Test
    void aSteadyNoisyRoomIsLearntAndNotTakenForSpeech() {
        // a hum over the threshold, then a voice well above it
        var heard = run(new SpeechSegmenter(0.002, 700), new double[]{0.004, 2}, new double[]{0.001, 1},
                new double[]{0.004, 300}, new double[]{0.2, 30}, new double[]{0.004, 60});
        // (at most the hum's first seconds, before it is learnt, then the voice alone)
        assertTrue(heard.size() <= 2, "segments " + heard.size());
        assertTrue(heard.get(heard.size() - 1).length / SpeechSegmenter.FRAME < 80);
    }
}
