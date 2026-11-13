package io.github.miguellopesdel.rangi.client.voice;

import com.google.gson.*;
import net.minecraftforge.fml.loading.FMLPaths;
import java.nio.file.*;
import java.io.*;
import java.util.*;

/** Optional client-only settings; no model or audio is packaged in the mod jar. */
public final class VoiceSettings {
    public boolean enabled = true;
    /** Whether a model has been chosen (on the voice screen): until it has, nothing is downloaded or started. */
    public boolean configured = false;
    public boolean autoStartService = true;
    public String serviceDirectory = "";
    public boolean allowExecution = false;
    /** With execution allowed: every command heard is carried out at once, as said (no "agora" needed). */
    public boolean executeOnSpeech = false;
    /** Both recognizers together (see ClientVoice), the open one a large fast model: the most right, the fewest wrong. */
    public String engine = "hybrid";
    public String model = "turbo";
    public String device = "auto";
    /** How the commands' names are suggested to Whisper: "none", a short "prompt", or "hotwords" (too many make it hear commands not said). */
    public String hints = "none";
    public String endpoint = "http://127.0.0.1:17863/transcribe";
    public String microphone = "";
    public double silenceRms = 0.008;
    /** What the talk key does: "hold" to speak, or "toggle" endless listening on and off (Shift + the key always toggles). */
    public String talkMode = "hold";
    /** While listening endlessly: how long a pause ends one command (ms). */
    public int pauseMs = 700;
    public Map<String, String> aliases = new LinkedHashMap<>();
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    public static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("rangi-voice.json");
    public static VoiceSettings load() {
        if (Files.exists(FILE)) {
            try {
                String raw = Files.readString(FILE);
                VoiceSettings s = JSON.fromJson(raw, VoiceSettings.class);
                if (s != null && s.endpoint != null && s.microphone != null && s.aliases != null) {
                    // (settings from before this was asked: set up already, as they were used)
                    if (!JsonParser.parseString(raw).getAsJsonObject().has("configured")) s.configured = true;
                    if (!Set.of("vosk", "whisper", "hybrid").contains(s.engine == null ? "" : s.engine)) s.engine = "vosk";
                    if (!Set.of("tiny", "base", "small", "medium", "large-v3", "turbo").contains(s.model == null ? "" : s.model)) s.model = "small";
                    if (!Set.of("auto", "cpu", "cuda").contains(s.device == null ? "" : s.device)) s.device = "auto";
                    if (!Set.of("none", "prompt", "hotwords").contains(s.hints == null ? "" : s.hints)) s.hints = "none";
                    if (!Double.isFinite(s.silenceRms)) s.silenceRms = 0.008;
                    if (!Set.of("hold", "toggle").contains(s.talkMode == null ? "" : s.talkMode)) s.talkMode = "hold";
                    s.pauseMs = s.pauseMs <= 0 ? 700 : Math.max(300, Math.min(2000, s.pauseMs));
                    s.aliases.entrySet().removeIf(e -> e.getKey() == null || e.getValue() == null || e.getKey().length() > 256 || e.getValue().length() > 256);
                    return s;
                }
            } catch (IOException | RuntimeException e) {
                io.github.miguellopesdel.rangi.Rangi.LOGGER.warn("Voice settings could not be read; using defaults");
            }
            return new VoiceSettings();
        }
        VoiceSettings s = new VoiceSettings(); s.save(); return s;
    }
    public void save() {
        try { Files.createDirectories(FILE.getParent()); Files.writeString(FILE, JSON.toJson(this)); }
        catch (IOException e) { io.github.miguellopesdel.rangi.Rangi.LOGGER.warn("Voice settings could not be saved"); }
    }
    public String expand(String text) {
        if (text.isBlank()) return text;
        String normalized = io.github.miguellopesdel.rangi.voice.VoiceInterpreter.normalize(text);
        for (var e : aliases.entrySet()) if (normalized.equals(io.github.miguellopesdel.rangi.voice.VoiceInterpreter.normalize(e.getKey())))
            return e.getValue();
        return text;
    }
}
