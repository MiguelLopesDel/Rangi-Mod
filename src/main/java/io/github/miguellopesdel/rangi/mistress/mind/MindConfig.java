package io.github.miguellopesdel.rangi.mistress.mind;

import net.minecraftforge.common.ForgeConfigSpec;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Where Amaya's voice comes from (config/rangi-amaya.toml). With no provider she keeps to her few fixed lines.
 * The key itself never sits in this file: it is read from an environment variable or a separate file.
 */
public final class MindConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.BooleanValue LANDS;
    public static final ForgeConfigSpec.EnumValue<Provider.Kind> PROVIDER;
    public static final ForgeConfigSpec.ConfigValue<String> ENDPOINT;
    public static final ForgeConfigSpec.ConfigValue<String> MODEL;
    public static final ForgeConfigSpec.EnumValue<Family> FAMILY;
    public static final ForgeConfigSpec.ConfigValue<String> KEY_ENV;
    public static final ForgeConfigSpec.ConfigValue<String> KEY_FILE;
    public static final ForgeConfigSpec.IntValue TIMEOUT_SECONDS;
    public static final ForgeConfigSpec.IntValue MAX_REPLY_TOKENS;
    public static final ForgeConfigSpec.DoubleValue TEMPERATURE;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("Amaya's conversation. Runs on the server (or the single-player game).").push("voice");
        ENABLED = b.comment("Feature flag for her model-driven voice. false keeps her to her fixed lines",
                        "and never contacts any provider, whatever is set below.")
                .define("enabled", false);
        PROVIDER = b.comment("NONE keeps her silent but for her fixed lines.",
                        "OPENAI: any OpenAI-compatible endpoint (hosted APIs, Ollama, LM Studio, vLLM).",
                        "ANTHROPIC: the Anthropic Messages API. GEMINI: the Gemini API.",
                        "AGY: a local OpenAI-compatible bridge to the Antigravity CLI (its token goes in keyFile).")
                .defineEnum("provider", Provider.Kind.NONE);
        ENDPOINT = b.comment("Base URL. Empty uses the provider's usual one:",
                        "OPENAI https://api.openai.com/v1, ANTHROPIC https://api.anthropic.com/v1,",
                        "GEMINI https://generativelanguage.googleapis.com/v1beta, AGY http://127.0.0.1:18083/v1.",
                        "Ollama: http://127.0.0.1:11434/v1. LM Studio: http://127.0.0.1:1234/v1.")
                .define("endpoint", "");
        MODEL = b.comment("Model id, as the provider names it.").define("model", "");
        FAMILY = b.comment("How her instructions are written. AUTO guesses from the model id;",
                        "LOCAL is a short prompt with examples, for small local models.")
                .defineEnum("family", Family.AUTO);
        KEY_ENV = b.comment("Environment variable holding the API key (empty for keyless local servers).")
                .define("apiKeyEnv", "");
        KEY_FILE = b.comment("Or a file holding only the key (read when apiKeyEnv is empty or unset).")
                .define("apiKeyFile", "");
        TIMEOUT_SECONDS = b.comment("How long she may take to answer before she lets it go.")
                .defineInRange("timeoutSeconds", 30, 5, 180);
        MAX_REPLY_TOKENS = b.defineInRange("maxReplyTokens", 2000, 32, 8000);
        TEMPERATURE = b.defineInRange("temperature", 0.8, 0.0, 2.0);
        b.pop();
        b.comment("Her lands in the overworld.").push("wild");
        LANDS = b.comment("Feature flag for her vale: the biome, meeting her there and earning the arms from her.",
                        "false keeps the biome out of new chunks and the arms to commands (/rangi grant <player> arms).")
                .define("enabled", false);
        b.pop();
        SPEC = b.build();
    }

    private MindConfig() {
    }

    /** The settings now in force, or null when she has no voice (flag off, no provider, no model, or no key where one is needed). */
    public static Provider.Settings settings() {
        if (!ENABLED.get()) return null;
        Provider.Kind kind = PROVIDER.get();
        if (kind == Provider.Kind.NONE || MODEL.get().isBlank()) return null;
        String key = key();
        if (key == null && kind.needsKey()) return null;
        String endpoint = ENDPOINT.get().isBlank() ? kind.defaultEndpoint() : ENDPOINT.get().strip();
        return new Provider.Settings(kind, endpoint, MODEL.get().strip(), key,
                Family.resolve(FAMILY.get(), kind, MODEL.get()), TIMEOUT_SECONDS.get(), MAX_REPLY_TOKENS.get(),
                TEMPERATURE.get());
    }

    private static String key() {
        String env = KEY_ENV.get().strip();
        if (!env.isEmpty()) {
            String value = System.getenv(env);
            if (value != null && !value.isBlank()) return value.strip();
        }
        String file = KEY_FILE.get().strip();
        if (file.isEmpty()) return null;
        try {
            String value = Files.readString(Path.of(file.replaceFirst("^~", System.getProperty("user.home"))));
            return value.isBlank() ? null : value.strip();
        } catch (Exception e) {
            return null;
        }
    }
}
