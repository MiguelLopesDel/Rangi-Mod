package io.github.miguellopesdel.rangi.mistress.mind;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.miguellopesdel.rangi.mistress.mind.Provider.Role.ASSISTANT;
import static io.github.miguellopesdel.rangi.mistress.mind.Provider.Role.USER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderTest {
    private static final List<Provider.Line> TALK = List.of(new Provider.Line(USER, "oi"),
            new Provider.Line(ASSISTANT, "Hm."), new Provider.Line(USER, "tudo bem?"));

    private static Provider.Settings settings(Provider.Kind kind, String key) {
        return new Provider.Settings(kind, kind.defaultEndpoint() + "/", "m", key, Family.GEMINI, 30, 200, 1.3);
    }

    @Test
    void openAiCompatibleRequestsCarryTheSystemPromptFirstAndABearerKeyOnlyWhenThereIsOne() {
        Provider.Call call = Provider.call(settings(Provider.Kind.OPENAI, "k"), "sys", TALK);
        assertEquals("https://api.openai.com/v1/chat/completions", call.url());
        assertEquals(List.of("Authorization", "Bearer k"), call.headers());
        JsonObject first = call.body().getAsJsonArray("messages").get(0).getAsJsonObject();
        assertEquals("system", first.get("role").getAsString());
        assertEquals(4, call.body().getAsJsonArray("messages").size());
        assertTrue(Provider.call(settings(Provider.Kind.OPENAI, null), "sys", TALK).headers().isEmpty());
    }

    @Test
    void anthropicRequestsUseTheMessagesApiAndKeepTemperatureInItsRange() {
        Provider.Call call = Provider.call(settings(Provider.Kind.ANTHROPIC, "k"), "sys", TALK);
        assertEquals("https://api.anthropic.com/v1/messages", call.url());
        assertEquals(List.of("x-api-key", "k", "anthropic-version", "2023-06-01"), call.headers());
        assertEquals("sys", call.body().get("system").getAsString());
        assertEquals(1.0, call.body().get("temperature").getAsDouble());
        assertEquals(3, call.body().getAsJsonArray("messages").size());
    }

    @Test
    void geminiRequestsNameTheModelInThePathAndUseModelForHerTurns() {
        Provider.Call call = Provider.call(settings(Provider.Kind.GEMINI, "k"), "sys", TALK);
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/m:generateContent", call.url());
        assertEquals("model", call.body().getAsJsonArray("contents").get(1).getAsJsonObject().get("role").getAsString());
        assertEquals("sys", call.body().getAsJsonObject("systemInstruction").getAsJsonArray("parts").get(0)
                .getAsJsonObject().get("text").getAsString());
    }

    @Test
    void turnsAreMergedSoTheyAlternateAndStartWithThePlayer() {
        List<Provider.Line> merged = Provider.merged(List.of(new Provider.Line(ASSISTANT, "x"),
                new Provider.Line(USER, "a"), new Provider.Line(USER, "b"), new Provider.Line(ASSISTANT, "c")));
        assertEquals(List.of(new Provider.Line(USER, "a\nb"), new Provider.Line(ASSISTANT, "c")), merged);
    }

    @Test
    void herTextIsReadOutOfEachResponseShape() {
        assertEquals("olá", Provider.text(Provider.Kind.OPENAI,
                JsonParser.parseString("{\"choices\":[{\"message\":{\"content\":\"olá\"}}]}")));
        assertEquals("ab", Provider.text(Provider.Kind.ANTHROPIC, JsonParser.parseString(
                "{\"content\":[{\"type\":\"thinking\",\"thinking\":\"x\"},{\"type\":\"text\",\"text\":\"a\"},{\"type\":\"text\",\"text\":\"b\"}]}")));
        assertEquals("sim", Provider.text(Provider.Kind.GEMINI, JsonParser.parseString(
                "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"pensando\",\"thought\":true},{\"text\":\"sim\"}]}}]}")));
    }

    @Test
    void emptyOrStrangeResponsesFailCleanly() {
        assertThrows(Provider.Failure.class, () -> Provider.text(Provider.Kind.OPENAI,
                JsonParser.parseString("{\"choices\":[{\"message\":{\"content\":null}}]}")));
        assertThrows(Provider.Failure.class, () -> Provider.text(Provider.Kind.GEMINI, JsonParser.parseString("{\"error\":{}}")));
    }

    @Test
    void settingsNeverShowTheKey() {
        assertFalse(settings(Provider.Kind.ANTHROPIC, "secret-key").toString().contains("secret-key"));
    }

    @Test
    void theFamilyFollowsTheModelThenTheProvider() {
        assertEquals(Family.CLAUDE, Family.resolve(Family.AUTO, Provider.Kind.AGY, "claude-sonnet-5-5-low"));
        assertEquals(Family.GEMINI, Family.resolve(Family.AUTO, Provider.Kind.OPENAI, "gemini-3.8-flash"));
        assertEquals(Family.GEMINI, Family.resolve(Family.AUTO, Provider.Kind.AGY, "gpt-oss-120b-medium"));
        assertEquals(Family.OPENAI, Family.resolve(Family.AUTO, Provider.Kind.OPENAI, "gpt-6"));
        assertEquals(Family.LOCAL, Family.resolve(Family.AUTO, Provider.Kind.OPENAI, "qwen3:8b"));
        assertEquals(Family.LOCAL, Family.resolve(Family.LOCAL, Provider.Kind.ANTHROPIC, "claude-opus-5-5"));
    }
}
