package io.github.miguellopesdel.rangi.client.voice;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/** Owns only the recognizer launched by this client; existing services remain independent. */
public final class VoiceService {
    private static volatile Process owned;
    private static volatile Process download;
    private static String active = "";
    private static volatile String activeDescription = "";
    private static volatile boolean cancelledDownload;
    static { Runtime.getRuntime().addShutdownHook(new Thread(() -> { cancelDownload(); stop(); }, "rangi-voice-shutdown")); }
    private static volatile String state = "rangi.voice.service_idle";
    private static final java.util.concurrent.atomic.AtomicBoolean changing = new java.util.concurrent.atomic.AtomicBoolean();
    private static final java.util.concurrent.ExecutorService MANAGER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "rangi-voice-models"); t.setDaemon(true); return t;
    });
    public static net.minecraft.network.chat.Component status() { return net.minecraft.network.chat.Component.translatable(state, activeDescription); }
    public static net.minecraft.network.chat.Component activeModel() {
        return activeDescription.isEmpty() ? net.minecraft.network.chat.Component.translatable("rangi.voice.service_idle")
                : net.minecraft.network.chat.Component.literal(activeDescription);
    }
    public static boolean changing() { return changing.get(); }

    /** What was last found installed (by model), and when (looked for again every few seconds, not each frame). */
    private static final java.util.Map<VoiceModels.Model, Boolean> INSTALLED = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile long installedAt;

    /** Whether a model's files are already in the runtime (ready to use without downloading). */
    public static boolean installed(VoiceModels.Model m) {
        long now = System.currentTimeMillis();
        if (now - installedAt > 3000 && !changing()) {
            INSTALLED.clear();
            installedAt = now;
        }
        return INSTALLED.computeIfAbsent(m, VoiceService::lookInstalled);
    }

    private static boolean lookInstalled(VoiceModels.Model m) {
        Path dir = locate(Path.of(""), ClientVoice.settings().serviceDirectory);
        if (dir == null) return false;
        Path models = dir.resolve(".runtime/models");
        if (m.engine().equals("vosk")) return Files.isRegularFile(models.resolve("vosk-model-small-pt-0.3/final.mdl"));
        String repo = m.url().replace("https://huggingface.co/", "");
        Path snapshots = models.resolve("models--" + repo.replace("/", "--")).resolve("snapshots");
        if (!Files.isDirectory(snapshots)) return false;
        try (var walk = Files.walk(snapshots, 2)) {
            return walk.anyMatch(p -> p.getFileName().toString().equals("model.bin"));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * How a preparation is going, as the installer tells it (see tools/voice/manage.py): its step, how far
     * through it (total 0: not known), and, if it failed, why.
     */
    public record Progress(boolean running, String stage, long done, long total, String error) {
        public double fraction() { return total > 0 ? Math.min(1, done / (double) total) : -1; }
    }
    private static volatile Progress progress = new Progress(false, "", 0, 0, "");
    public static Progress progress() { return progress; }

    /** Reads what the installer says as it goes, every line kept in the log too. */
    private static void follow(Process process, Path log) throws IOException {
        try (var in = new java.io.BufferedReader(new java.io.InputStreamReader(process.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
             var out = Files.newBufferedWriter(log, java.nio.charset.StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            String line;
            while ((line = in.readLine()) != null) {
                out.write(line);
                out.newLine();
                if (!line.startsWith("@")) continue;
                String[] words = line.substring(1).split(" ", 3);
                Progress p = progress;
                switch (words[0]) {
                    case "stage" -> progress = new Progress(true, words.length > 1 ? words[1] : "", 0, 0, "");
                    case "progress" -> {
                        try {
                            progress = new Progress(true, p.stage(), Long.parseLong(words[1]), Long.parseLong(words[2]), "");
                        } catch (RuntimeException ignored) { }
                    }
                    case "error" -> progress = new Progress(true, p.stage(), p.done(), p.total(), line.substring(Math.min(line.length(), 7)).trim());
                    default -> { }
                }
            }
        }
    }
    public static void configure(VoiceSettings settings, boolean install) {
        if (!changing.compareAndSet(false, true)) return;
        cancelledDownload = false;
        VoiceSettings snapshot = new VoiceSettings();
        snapshot.enabled = settings.enabled; snapshot.autoStartService = settings.autoStartService;
        snapshot.endpoint = settings.endpoint; snapshot.serviceDirectory = settings.serviceDirectory;
        snapshot.engine = settings.engine; snapshot.model = settings.model; snapshot.device = settings.device;
        snapshot.hints = settings.hints; snapshot.configured = true;
        MANAGER.execute(() -> {
            try {
                if (install) {
                    state = "rangi.voice.service_downloading";
                    progress = new Progress(true, "starting", 0, 0, "");
                    Path directory = locate(Path.of(""), snapshot.serviceDirectory);
                    if (directory == null) throw new IOException("Voice tools not found");
                    Path python = directory.resolve(".runtime/venv/bin/python");
                    Path log = Path.of("logs/rangi-voice-download.log").toAbsolutePath(); Files.createDirectories(log.getParent());
                    download = new ProcessBuilder(Files.isExecutable(python) ? python.toString() : "python3", directory.resolve("manage.py").toString(),
                            "--engine", snapshot.engine, "--model", snapshot.model, "--device", snapshot.device).directory(directory.toFile())
                            .redirectErrorStream(true).start();
                    follow(download, log);
                    if (download.waitFor() != 0) {
                        String why = progress.error();
                        throw new IOException(why.isEmpty() ? "falhou; veja logs/rangi-voice-download.log" : why);
                    }
                    download = null;
                    progress = new Progress(false, "done", 1, 1, "");
                }
                start(snapshot);
            } catch (IOException | InterruptedException e) {
                state = cancelledDownload ? "rangi.voice.cancelled" : "rangi.voice.service_failed";
                Progress p = progress;
                progress = new Progress(false, p.stage(), p.done(), p.total(), cancelledDownload ? "" : e.getMessage() == null ? e.toString() : e.getMessage());
                if (!cancelledDownload) io.github.miguellopesdel.rangi.Rangi.LOGGER.warn("Voice model preparation failed", e);
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            } finally {
                // (a download given up on by an error here, the log not writable say, is not left running unseen:
                // with it forgotten, neither cancelling nor closing the game could stop it)
                Process left = download;
                if (left != null && left.isAlive()) {
                    left.descendants().forEach(ProcessHandle::destroy);
                    left.destroy();
                }
                download = null;
                changing.set(false);
            }
        });
    }
    public static void cancelDownload() {
        Process process = download;
        if (process != null) {
            cancelledDownload = true;
            process.descendants().forEach(ProcessHandle::destroy);
            process.destroy(); state = "rangi.voice.cancelled";
        }
    }
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(400))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public static synchronized void start(VoiceSettings settings) {
        // (nothing is started, nor downloaded, until a model has been chosen on the voice screen)
        if (!settings.configured) { state = "rangi.voice.service_not_configured"; return; }
        if (!settings.enabled || !settings.autoStartService) { state = "rangi.voice.service_disabled"; return; }
        String key = settings.endpoint + "|" + settings.engine + "|" + settings.model + "|" + settings.device + "|" + settings.hints;
        if (owned != null && owned.isAlive()) { if (active.equals(key)) { state = "rangi.voice.service_ready"; return; } stop(); }
        state = "rangi.voice.service_starting";
        try {
            URI endpoint = LocalTranscriber.endpoint(settings.endpoint);
            // The bundled service listens on IPv4 loopback only.
            if (!endpoint.getHost().equals("127.0.0.1") && !endpoint.getHost().equals("localhost")) return;
            int port = endpoint.getPort() < 0 ? 80 : endpoint.getPort();
            if (healthy(port)) { state = "rangi.voice.service_external"; return; }
            Path directory = locate(Path.of(""), settings.serviceDirectory);
            if (directory == null) throw new IOException("Voice runtime not found; prepare tools/voice/setup.sh or configure serviceDirectory");
            Path python = directory.resolve(".runtime/venv/bin/python");
            if (!Files.isExecutable(python)) throw new IOException("Voice runtime is not prepared; run tools/voice/setup.sh once");
            Path log = Path.of("logs", "rangi-voice-service.log").toAbsolutePath();
            Files.createDirectories(log.getParent());
            ProcessBuilder builder = new ProcessBuilder(python.toString(), directory.resolve("service.py").toString(), "--port", Integer.toString(port),
                            "--engine", settings.engine, "--model", settings.model, "--device", settings.device, "--hints", settings.hints)
                    .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()));
            addGpuLibraries(builder, directory.resolve(".runtime/venv/lib"));
            owned = builder.start();
            active = key;
            Process launched = owned;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
            while (launched.isAlive() && System.nanoTime() < deadline) {
                if (healthy(port)) {
                    state = "rangi.voice.service_ready";
                    io.github.miguellopesdel.rangi.Rangi.LOGGER.info("Local voice recognizer is ready: engine={}, model={}, device={}", settings.engine, settings.model, settings.device);
                    return;
                }
                Thread.sleep(150);
            }
            stop();
            throw new IOException("Voice service did not become ready; check logs/rangi-voice-service.log");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); stop();
        } catch (IOException | RuntimeException e) {
            state = "rangi.voice.service_failed";
            io.github.miguellopesdel.rangi.Rangi.LOGGER.warn("Could not start local voice recognition", e);
        }
    }

    private static void addGpuLibraries(ProcessBuilder builder, Path libraryRoot) throws IOException {
        if (!Files.isDirectory(libraryRoot)) return;
        java.util.List<String> paths = new java.util.ArrayList<>();
        try (var versions = Files.list(libraryRoot)) {
            for (Path version : versions.toList()) for (String module : java.util.List.of("cublas", "cudnn")) {
                Path directory = version.resolve("site-packages/nvidia/" + module + "/lib");
                if (Files.isDirectory(directory)) paths.add(directory.toString());
            }
        }
        String existing = builder.environment().get("LD_LIBRARY_PATH");
        if (existing != null && !existing.isBlank()) paths.add(existing);
        if (!paths.isEmpty()) builder.environment().put("LD_LIBRARY_PATH", String.join(java.io.File.pathSeparator, paths));
    }

    static Path locate(Path working, String configured) {
        if (configured != null && !configured.isBlank()) {
            Path path = Path.of(configured).toAbsolutePath().normalize();
            return Files.isRegularFile(path.resolve("service.py")) ? path : null;
        }
        Path path = working.toAbsolutePath().normalize();
        for (int i = 0; path != null && i < 6; i++, path = path.getParent()) {
            Path candidate = path.resolve("tools/voice");
            if (Files.isRegularFile(candidate.resolve("service.py"))) return candidate;
        }
        return null;
    }

    private static boolean healthy(int port) throws InterruptedException {
        try {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/health"))
                    .timeout(Duration.ofMillis(500)).GET().build();
            var response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200 || response.body().length() > 4096) return false;
            try {
                var info = com.google.gson.JsonParser.parseString(response.body()).getAsJsonObject();
                if (!info.has("ready") || !info.get("ready").getAsBoolean()) return false;
                String engine = info.has("engine") ? info.get("engine").getAsString() : "";
                activeDescription = (engine.equals("vosk") ? "Vosk" : "Whisper") + " "
                        + (info.has("model") ? info.get("model").getAsString() : "") + " / "
                        + (info.has("device") ? info.get("device").getAsString().toUpperCase(java.util.Locale.ROOT) : "");
                return true;
            } catch (RuntimeException e) { return false; }
        } catch (IOException e) { return false; }
    }

    public static void stop() {
        Process process = owned; owned = null; active = ""; if (process != null) activeDescription = "";
        if (process == null) return;
        process.destroy();
        try { if (!process.waitFor(1500, TimeUnit.MILLISECONDS)) process.destroyForcibly(); }
        catch (InterruptedException e) { process.destroyForcibly(); Thread.currentThread().interrupt(); }
    }
    private VoiceService() { }
}
