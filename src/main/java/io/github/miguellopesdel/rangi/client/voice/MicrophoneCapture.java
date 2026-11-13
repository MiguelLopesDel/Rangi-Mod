package io.github.miguellopesdel.rangi.client.voice;

import javax.sound.sampled.*;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Capture (held: bounded to eight seconds; listening: endless) is stopped by closing the input line. */
public final class MicrophoneCapture {
    private volatile TargetDataLine line;
    private volatile double level;
    public double level() { return level; }
    public static final class RecordingLimitException extends IOException {
        public RecordingLimitException() { super("Recording limit reached before the key was released"); }
    }
    public static final AudioFormat FORMAT = new AudioFormat(16000, 16, 1, true, false);
    public static List<String> devices() {
        List<String> out = new ArrayList<>(); out.add("");
        var type = new DataLine.Info(TargetDataLine.class, FORMAT);
        for (Mixer.Info info : AudioSystem.getMixerInfo()) if (AudioSystem.getMixer(info).isLineSupported(type)) out.add(info.getName());
        return List.copyOf(out);
    }
    public byte[] record(String device, BooleanSupplier held) throws LineUnavailableException, IOException {
        return record(device, held, () -> { });
    }
    public byte[] record(String device, BooleanSupplier held, Runnable ready) throws LineUnavailableException, IOException {
        level = 0;
        return capture(input(device), held, ready, System::nanoTime);
    }
    private static TargetDataLine input(String device) throws LineUnavailableException {
        var info = new DataLine.Info(TargetDataLine.class, FORMAT);
        if (device.isEmpty()) return (TargetDataLine) AudioSystem.getLine(info);
        Mixer.Info selected = Arrays.stream(AudioSystem.getMixerInfo()).filter(i -> i.getName().equals(device)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Input device unavailable"));
        return (TargetDataLine) AudioSystem.getMixer(selected).getLine(info);
    }
    /**
     * Listens without end (while on holds, or until stop), handing each stretch of speech the segmenter
     * finds to heard, as it ends.
     */
    public void listen(String device, BooleanSupplier on, SpeechSegmenter segmenter, java.util.function.Consumer<byte[]> heard)
            throws LineUnavailableException {
        level = 0;
        TargetDataLine input = input(device);
        line = input;
        try {
            if (!on.getAsBoolean()) return;
            input.open(FORMAT, 6400); input.start();
            byte[] block = new byte[SpeechSegmenter.FRAME];
            while (on.getAsBoolean()) {
                int count = input.read(block, 0, block.length);
                if (count <= 0) break;
                byte[] frame = Arrays.copyOf(block, count);
                level = rms(frame);
                byte[] said = segmenter.feed(frame);
                if (said != null) heard.accept(said);
            }
        } finally { input.close(); line = null; level = 0; }
    }
    byte[] capture(TargetDataLine input, BooleanSupplier held, Runnable ready, java.util.function.LongSupplier clock)
            throws LineUnavailableException, IOException {
        line = input;
        try {
            if (!held.getAsBoolean()) return new byte[0];
            input.open(FORMAT, 6400); input.start(); ready.run();
            var out = new ByteArrayOutputStream(); byte[] block = new byte[640];
            long end = clock.getAsLong() + 8_000_000_000L;
            long releasedAt = -1;
            while (clock.getAsLong() < end && out.size() < 256000) {
                if (!held.getAsBoolean()) {
                    if (releasedAt < 0) releasedAt = clock.getAsLong();
                    if (clock.getAsLong() - releasedAt >= 180_000_000L) break;
                }
                int count = input.read(block, 0, Math.min(block.length, 256000 - out.size()));
                if (count <= 0) break;
                level = rms(java.util.Arrays.copyOf(block, count));
                out.write(block, 0, count);
            }
            if (held.getAsBoolean()) {
                if (out.size() >= 256000 || clock.getAsLong() >= end) throw new RecordingLimitException();
                throw new IOException("Input ended before the recording was released");
            }
            return out.toByteArray();
        } finally { input.close(); line = null; level = 0; }
    }
    public void stop() { TargetDataLine input = line; if (input != null) input.close(); }
    /** Require sustained signal in short windows, without diluting it with recording pauses. */
    public static boolean hasSignal(byte[] pcm, double threshold) {
        int active = 0;
        for (int from = 0; from + 640 <= pcm.length; from += 640) {
            double sum = 0;
            for (int i = from; i < from + 640; i += 2) {
                double n = (short)((pcm[i] & 255) | (pcm[i + 1] << 8)) / 32768.0;
                sum += n * n;
            }
            if (Math.sqrt(sum / 320) >= threshold && ++active >= 5) return true;
        }
        return false;
    }
    public static double rms(byte[] pcm) {
        if (pcm.length < 2) return 0;
        double sum = 0;
        for (int i = 0; i + 1 < pcm.length; i += 2) { double n = (short)((pcm[i] & 255) | (pcm[i + 1] << 8)) / 32768.0; sum += n * n; }
        return Math.sqrt(sum / (pcm.length / 2));
    }
}
