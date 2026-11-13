package io.github.miguellopesdel.rangi.client.voice;

import com.google.gson.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.io.*;

/** One bounded request to a persistent loopback recognizer; never called on the game thread. */
public final class LocalTranscriber {
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
        private java.util.concurrent.Flow.Subscription subscription;
        private long received;
        public java.util.concurrent.CompletionStage<byte[]> getBody() { return delegate.getBody(); }
        public void onSubscribe(java.util.concurrent.Flow.Subscription s) { subscription = s; delegate.onSubscribe(s); }
        public void onNext(java.util.List<java.nio.ByteBuffer> buffers) {
            for (var b : buffers) received += b.remaining();
            if (received > 8192) { subscription.cancel(); delegate.onError(new IOException("Recognizer response too large")); }
            else delegate.onNext(buffers);
        }
        public void onError(Throwable t) { delegate.onError(t); }
        public void onComplete() { delegate.onComplete(); }
    }
    public static URI endpoint(String value) {
        URI uri = URI.create(value);
        if (!"http".equals(uri.getScheme()) || !java.util.Set.of("127.0.0.1", "localhost", "[::1]").contains(uri.getHost())
                || uri.getUserInfo() != null || uri.getFragment() != null || uri.getQuery() != null)
            throw new IllegalArgumentException("Local recognition requires a loopback HTTP endpoint");
        return uri;
    }
    public static String transcribe(byte[] pcm, String address) throws IOException, InterruptedException {
        return transcribe(pcm, address, "");
    }
    public record Transcription(String text, boolean fallback, String blockedReason, String engine, String coverageWarning,
                                String rawText, String model, String device, double inferenceMs, String diagnostics) {
        public Transcription(String text, boolean fallback, String blockedReason, String engine, String coverageWarning) {
            this(text, fallback, blockedReason, engine, coverageWarning, text, "", "", -1, "{}");
        }
        public boolean blocked() { return !blockedReason.isEmpty(); }
    }
    public static String transcribe(byte[] pcm, String address, String vocabulary) throws IOException, InterruptedException {
        return recognize(pcm, address, vocabulary, null, null).text();
    }
    public static Transcription recognize(byte[] pcm, String address, String vocabulary,
            io.github.miguellopesdel.rangi.voice.VoiceOptions.SpeechVocabulary grammar, String engine) throws IOException, InterruptedException {
        if (pcm.length < 6400 || pcm.length > 256000 || (pcm.length & 1) != 0) throw new IOException("Invalid audio length");
        byte[] wav = wave(pcm);
        var body = new JsonObject(); body.addProperty("audio", java.util.Base64.getEncoder().encodeToString(wav));
        body.addProperty("vocabulary", vocabulary.substring(0, Math.min(1200, vocabulary.length())));
        if (grammar != null) body.add("grammar", new Gson().toJsonTree(grammar));
        if (engine != null) body.addProperty("engine", engine);
        String payload = body.toString();
        if (payload.getBytes(StandardCharsets.UTF_8).length > 1048576) throw new IOException("Voice request too large");
        var request = HttpRequest.newBuilder(endpoint(address)).timeout(Duration.ofSeconds(7))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(payload)).build();
        var response = CLIENT.send(request, ignored -> new LimitedBody());
        if (response.statusCode() != 200) throw new IOException("Recognizer HTTP status " + response.statusCode() + ": " + new String(response.body(), StandardCharsets.UTF_8));
        JsonObject result = JsonParser.parseString(new String(response.body(), StandardCharsets.UTF_8)).getAsJsonObject();
        String text = result.get("text").getAsString().trim();
        if (text.length() > 256) throw new IOException("Transcript too long");
        return new Transcription(text, result.has("fallback_available") && result.get("fallback_available").getAsBoolean(),
                result.has("blocked") && !result.get("blocked").isJsonNull() ? result.get("blocked").getAsString() : "", result.has("engine") ? result.get("engine").getAsString() : "",
                result.has("coverage_warning") && !result.get("coverage_warning").isJsonNull() ? result.get("coverage_warning").getAsString() : "",
                result.has("raw_text") ? result.get("raw_text").getAsString() : text,
                result.has("model") ? result.get("model").getAsString() : "",
                result.has("device") ? result.get("device").getAsString() : "",
                result.has("inference_ms") ? result.get("inference_ms").getAsDouble() : -1,
                result.has("diagnostics") ? result.get("diagnostics").toString() : "{}");
    }
    public static byte[] wave(byte[] pcm) throws IOException {
        var out = new ByteArrayOutputStream(pcm.length + 44); var b = new DataOutputStream(out);
        b.writeBytes("RIFF"); little(b, pcm.length + 36, 4); b.writeBytes("WAVEfmt "); little(b, 16, 4);
        little(b, 1, 2); little(b, 1, 2); little(b, 16000, 4); little(b, 32000, 4); little(b, 2, 2); little(b, 16, 2);
        b.writeBytes("data"); little(b, pcm.length, 4); b.write(pcm); return out.toByteArray();
    }
    private static void little(DataOutputStream out, int n, int bytes) throws IOException {
        for (int i = 0; i < bytes; i++) out.writeByte(n >>> (8 * i));
    }
    private LocalTranscriber() { }
}
