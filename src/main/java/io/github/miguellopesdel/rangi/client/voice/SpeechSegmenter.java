package io.github.miguellopesdel.rangi.client.voice;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;

/**
 * Splits an endless stream of microphone audio into what was said, one stretch at a time: a stretch begins
 * when most of the last few frames are loud, and ends at a pause long enough (or when it grows too long to be
 * one command). Loud means above the set threshold and well above the room's own noise, which it keeps
 * learning from the quiet between stretches. Each stretch keeps a little of the quiet before it (a word's
 * soft start) and a little after.
 */
public final class SpeechSegmenter {
    /** 20 ms of 16 kHz mono 16-bit audio. */
    public static final int FRAME = 640;
    private static final int BEFORE = 15, AFTER = 10, WINDOW = 5, ONSET = 3, MIN_VOICED = 10;
    /** The longest one stretch can be (7.5 s), short of the recognizer's own limit. */
    static final int MAX_FRAMES = 375;
    private final double threshold;
    private final int pauseFrames;
    private final ArrayDeque<byte[]> before = new ArrayDeque<>();
    private final ByteArrayOutputStream speech = new ByteArrayOutputStream();
    private boolean speaking;
    private int recent, silent, voiced, frames;
    private double noise;

    /** threshold: the least loudness (RMS) that counts as speech; pauseMs: how long a silence ends a stretch. */
    public SpeechSegmenter(double threshold, int pauseMs) {
        this.threshold = threshold;
        this.pauseFrames = Math.max(5, pauseMs / 20);
    }

    /** One frame in; a whole stretch of speech out when one has just ended (null otherwise). */
    public byte[] feed(byte[] frame) {
        double rms = MicrophoneCapture.rms(frame);
        boolean loud = rms >= Math.max(threshold, noise * 2.5);
        // the room's own noise: falls at once to any quieter moment (a pause between words), rises only slowly
        // (a steady hum, over seconds), so speech never long enough to count as the room's
        noise = rms < noise ? rms : noise + (rms - noise) * 0.005;
        if (!speaking) {
            before.addLast(frame);
            if (before.size() > BEFORE) before.removeFirst();
            recent = (recent << 1 | (loud ? 1 : 0)) & ((1 << WINDOW) - 1);
            if (Integer.bitCount(recent) < ONSET) return null;
            speaking = true;
            for (byte[] b : before) speech.write(b, 0, b.length);
            frames = before.size();
            voiced = Integer.bitCount(recent);
            silent = 0;
            before.clear();
            return null;
        }
        speech.write(frame, 0, frame.length);
        frames++;
        if (loud) {
            voiced++;
            silent = 0;
        } else {
            silent++;
        }
        return silent >= pauseFrames || frames >= MAX_FRAMES ? finish() : null;
    }

    private byte[] finish() {
        byte[] all = speech.toByteArray();
        // (only a little of the closing silence is kept)
        int cut = Math.max(0, silent - AFTER) * FRAME;
        byte[] out = voiced >= MIN_VOICED ? java.util.Arrays.copyOf(all, Math.max(0, all.length - cut)) : null;
        speech.reset();
        speaking = false;
        recent = 0;
        silent = 0;
        voiced = 0;
        frames = 0;
        return out;
    }
}
