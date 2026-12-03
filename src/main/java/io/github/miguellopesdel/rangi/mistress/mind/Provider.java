package io.github.miguellopesdel.rangi.mistress.mind;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The language-model services Amaya can speak through. Each one is a request shape and a response shape (pure,
 * tested without a network) over a shared HTTP client.
 */
public final class Provider {
    public enum Kind {
        NONE("", false), OPENAI("https://api.openai.com/v1", false), ANTHROPIC("https://api.anthropic.com/v1", true),
        GEMINI("https://generativelanguage.googleapis.com/v1beta", true), AGY("http://127.0.0.1:18083/v1", true);

        private final String endpoint;
        private final boolean needsKey;

        Kind(String endpoint, boolean needsKey) {
            this.endpoint = endpoint;
            this.needsKey = needsKey;
        }

        public String defaultEndpoint() {
            return endpoint;
        }

        /** Hosted OpenAI needs a key too, but local OpenAI-compatible servers do not, so OPENAI never insists. */
        public boolean needsKey() {
            return needsKey;
        }
    }

    public enum Role { USER, ASSISTANT }

    /** One line of the conversation as the model sees it. */
    public record Line(Role role, String text) {
    }

    public record Settings(Kind kind, String endpoint, String model, String key, Family family, int timeoutSeconds,
                           int maxTokens, double temperature) {
        /** Without the key, so it can be logged. */
        @Override
        public String toString() {
            return kind + " " + model + " at " + endpoint + " (" + family + ")";
        }
    }

    /** What went to the network: a URL, headers and a JSON body. */
    public record Call(String url, List<String> headers, JsonObject body) {
    }

    public static final class Failure extends RuntimeException {
        public Failure(String message) {
            super(message);
        }
    }

    /** HTTP/1.1: local servers often refuse the HTTP/2 upgrade the client would otherwise ask for. */
    private static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10)).build();

    private Provider() {
    }

    /** Asks for her next line. Runs off the game thread; completes with her raw text or fails with a {@link Failure}. */
    public static CompletableFuture<String> reply(Settings s, String system, List<Line> history) {
        return reply(s, system, history, false);
    }

    /** As above; with {@code json}, asks for a JSON object where the service has a safe way to (Gemini, the local bridge). */
    public static CompletableFuture<String> reply(Settings s, String system, List<Line> history, boolean json) {
        Call call = call(s, system, history, json);
        return send(s, call).thenApply(response -> text(s.kind(), response));
    }

    static CompletableFuture<JsonObject> agyReply(Settings s, JsonArray messages, JsonArray tools) {
        Call call = call(s, "", List.of(), true);
        call.body().add("messages", messages);
        call.body().add("tools", tools);
        return send(s, call).thenApply(root -> root.getAsJsonObject().getAsJsonArray("choices")
                .get(0).getAsJsonObject().getAsJsonObject("message"));
    }

    private static CompletableFuture<JsonElement> send(Settings s, Call call) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(call.url()))
                .timeout(Duration.ofSeconds(s.timeoutSeconds()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(call.body().toString()));
        for (int i = 0; i + 1 < call.headers().size(); i += 2) request.header(call.headers().get(i), call.headers().get(i + 1));
        return HTTP.sendAsync(request.build(), HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
            if (response.statusCode() / 100 != 2) {
                throw new Failure(s.kind() + " answered HTTP " + response.statusCode());
            }
            return JsonParser.parseString(response.body());
        });
    }

    /** The request for this provider. */
    static Call call(Settings s, String system, List<Line> history) {
        return call(s, system, history, false);
    }

    static Call call(Settings s, String system, List<Line> history, boolean json) {
        String base = s.endpoint().replaceAll("/+$", "");
        return switch (s.kind()) {
            case OPENAI -> new Call(base + "/chat/completions", bearer(s.key()), openAi(s, system, history));
            case AGY -> {
                JsonObject body = openAi(s, system, history);
                if (json) {
                    JsonObject format = new JsonObject();
                    format.addProperty("type", "json_object");
                    body.add("response_format", format);
                }
                yield new Call(base + "/chat/completions", bearer(s.key()), body);
            }
            case ANTHROPIC -> new Call(base + "/messages",
                    List.of("x-api-key", s.key(), "anthropic-version", "2023-06-01"), anthropic(s, system, history));
            case GEMINI -> {
                JsonObject body = gemini(s, system, history);
                if (json) body.getAsJsonObject("generationConfig").addProperty("responseMimeType", "application/json");
                yield new Call(base + "/models/" + s.model() + ":generateContent", List.of("x-goog-api-key", s.key()), body);
            }
            case NONE -> throw new Failure("no provider");
        };
    }

    private static List<String> bearer(String key) {
        return key == null ? List.of() : List.of("Authorization", "Bearer " + key);
    }

    static JsonObject openAi(Settings s, String system, List<Line> history) {
        JsonArray messages = new JsonArray();
        messages.add(message("system", system));
        for (Line line : history) messages.add(message(line.role() == Role.USER ? "user" : "assistant", line.text()));
        JsonObject body = new JsonObject();
        body.addProperty("model", s.model());
        body.add("messages", messages);
        body.addProperty("max_tokens", s.maxTokens());
        body.addProperty("temperature", s.temperature());
        return body;
    }

    static JsonObject anthropic(Settings s, String system, List<Line> history) {
        JsonArray messages = new JsonArray();
        for (Line line : merged(history)) messages.add(message(line.role() == Role.USER ? "user" : "assistant", line.text()));
        JsonObject body = new JsonObject();
        body.addProperty("model", s.model());
        body.addProperty("system", system);
        body.add("messages", messages);
        body.addProperty("max_tokens", s.maxTokens());
        body.addProperty("temperature", Math.min(1.0, s.temperature()));
        return body;
    }

    static JsonObject gemini(Settings s, String system, List<Line> history) {
        JsonArray contents = new JsonArray();
        for (Line line : merged(history)) {
            JsonObject content = new JsonObject();
            content.addProperty("role", line.role() == Role.USER ? "user" : "model");
            content.add("parts", parts(line.text()));
            contents.add(content);
        }
        JsonObject instruction = new JsonObject();
        instruction.add("parts", parts(system));
        JsonObject config = new JsonObject();
        config.addProperty("maxOutputTokens", s.maxTokens());
        config.addProperty("temperature", s.temperature());
        JsonObject body = new JsonObject();
        body.add("systemInstruction", instruction);
        body.add("contents", contents);
        body.add("generationConfig", config);
        return body;
    }

    /** Anthropic and Gemini want turns that alternate and start with the user; consecutive lines of one side are joined. */
    static List<Line> merged(List<Line> history) {
        java.util.ArrayList<Line> out = new java.util.ArrayList<>();
        for (Line line : history) {
            if (out.isEmpty() && line.role() != Role.USER) continue;
            if (!out.isEmpty() && out.get(out.size() - 1).role() == line.role()) {
                Line last = out.remove(out.size() - 1);
                out.add(new Line(last.role(), last.text() + "\n" + line.text()));
            } else {
                out.add(line);
            }
        }
        return out;
    }

    /** Her text out of each provider's response. */
    static String text(Kind kind, JsonElement response) {
        try {
            JsonObject root = response.getAsJsonObject();
            StringBuilder out = new StringBuilder();
            switch (kind) {
                case OPENAI, AGY -> {
                    JsonElement content = root.getAsJsonArray("choices").get(0).getAsJsonObject()
                            .getAsJsonObject("message").get("content");
                    if (content != null && !content.isJsonNull()) out.append(content.getAsString());
                }
                case ANTHROPIC -> {
                    for (JsonElement block : root.getAsJsonArray("content")) {
                        JsonObject b = block.getAsJsonObject();
                        if ("text".equals(b.get("type").getAsString())) out.append(b.get("text").getAsString());
                    }
                }
                case GEMINI -> {
                    JsonObject content = root.getAsJsonArray("candidates").get(0).getAsJsonObject().getAsJsonObject("content");
                    if (content != null && content.has("parts")) {
                        for (JsonElement part : content.getAsJsonArray("parts")) {
                            JsonObject p = part.getAsJsonObject();
                            if (p.has("text") && !(p.has("thought") && p.get("thought").getAsBoolean())) {
                                out.append(p.get("text").getAsString());
                            }
                        }
                    }
                }
                case NONE -> { }
            }
            if (out.isEmpty()) throw new Failure(kind + " returned no text");
            return out.toString();
        } catch (RuntimeException e) {
            if (e instanceof Failure f) throw f;
            throw new Failure(kind + " returned an unexpected response");
        }
    }

    private static JsonObject message(String role, String text) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", text);
        return m;
    }

    private static JsonArray parts(String text) {
        JsonObject part = new JsonObject();
        part.addProperty("text", text);
        JsonArray parts = new JsonArray();
        parts.add(part);
        return parts;
    }
}
