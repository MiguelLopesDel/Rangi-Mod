package io.github.miguellopesdel.rangi.voice;

import com.google.gson.*;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Development-only text diagnostics; no audio and no file I/O on game threads. */
public final class VoiceDiagnostics {
    private static final String SESSION = UUID.randomUUID().toString();
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static final Gson JSON = new GsonBuilder().serializeNulls().create();
    private static final class Holder {
        static final Sink SINK = create();
        private static Sink create() {
            Sink sink = new Sink(FMLPaths.GAMEDIR.get().resolve("logs/rangi-voice-events.jsonl"), 512, 5 * 1024 * 1024);
            Runtime.getRuntime().addShutdownHook(new Thread(sink::close, "rangi-voice-log-shutdown"));
            return sink;
        }
    }
    public static boolean enabled() { return !FMLEnvironment.production; }
    public static void event(String side, long recording, String event, Object... fields) {
        if (FMLEnvironment.production) return;
        try {
            JsonObject row = new JsonObject();
            row.addProperty("time", Instant.now().toString()); row.addProperty("session", SESSION);
            row.addProperty("sequence", SEQUENCE.incrementAndGet()); row.addProperty("side", side);
            row.addProperty("recording", recording); row.addProperty("event", event);
            for (int i = 0; i + 1 < fields.length; i += 2) row.add(String.valueOf(fields[i]), JSON.toJsonTree(fields[i + 1]));
            Holder.SINK.submit(row);
        } catch (RuntimeException e) {
            io.github.miguellopesdel.rangi.Rangi.LOGGER.warn("Voice diagnostics could not be queued", e);
        }
    }
    public static void interpretation(String side, long id, String stage, String text, VoiceInterpreter.Result result) {
        if (FMLEnvironment.production) return;
        Map<String, Object> intent = new LinkedHashMap<>();
        if (result.accepted()) {
            var choice = result.intent().option();
            intent.put("kind", choice.kind().name()); intent.put("ability", choice.ability());
            intent.put("variant", choice.value()); intent.put("label", choice.label()); intent.put("execute", result.intent().execute());
        }
        event(side, id, "interpretation", "stage", stage, "text", text,
                "normalized", VoiceInterpreter.normalize(text), "accepted", result.accepted(),
                "intent", intent, "error", result.error());
    }
    public static void exception(String side, long id, String stage, Throwable error) {
        if (FMLEnvironment.production) return;
        List<String> causes = new ArrayList<>();
        for (Throwable t = error; t != null && causes.size() < 8; t = t.getCause())
            causes.add(t.getClass().getName() + ": " + t.getMessage());
        event(side, id, "exception", "stage", stage, "causes", causes);
    }

    static final class Sink implements AutoCloseable {
        private final Path file;
        private final long maxBytes;
        private final ThreadPoolExecutor writer;
        private final AtomicLong dropped = new AtomicLong();
        private boolean warned;
        Sink(Path file, int capacity, long maxBytes) {
            this.file = file; this.maxBytes = maxBytes;
            writer = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(capacity), r -> {
                Thread thread = new Thread(r, "rangi-voice-log"); thread.setDaemon(true); return thread;
            });
        }
        void submit(JsonObject row) {
            String json = JSON.toJson(row);
            try { writer.execute(() -> write(json)); }
            catch (RejectedExecutionException e) { dropped.incrementAndGet(); }
        }
        private void write(String json) {
            try {
                Files.createDirectories(file.getParent());
                byte[] bytes = (json + "\n").getBytes(StandardCharsets.UTF_8);
                if (Files.exists(file) && Files.size(file) + bytes.length > maxBytes) {
                    for (int i = 2; i >= 1; i--) {
                        Path from = file.resolveSibling(file.getFileName() + "." + i);
                        if (Files.exists(from)) Files.move(from, file.resolveSibling(file.getFileName() + "." + (i + 1)), StandardCopyOption.REPLACE_EXISTING);
                    }
                    Files.move(file, file.resolveSibling(file.getFileName() + ".1"), StandardCopyOption.REPLACE_EXISTING);
                }
                long lost = dropped.getAndSet(0);
                if (lost > 0) {
                    JsonObject gap = new JsonObject(); gap.addProperty("event", "diagnostic_events_dropped"); gap.addProperty("count", lost);
                    Files.writeString(file, JSON.toJson(gap) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                }
                Files.write(file, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException | RuntimeException e) {
                if (!warned) { warned = true; io.github.miguellopesdel.rangi.Rangi.LOGGER.warn("Voice diagnostics could not be written", e); }
            }
        }
        public void close() {
            writer.shutdown();
            try { writer.awaitTermination(3, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }
    private VoiceDiagnostics() { }
}
