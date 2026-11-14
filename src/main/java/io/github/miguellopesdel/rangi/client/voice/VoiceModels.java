package io.github.miguellopesdel.rangi.client.voice;

import java.util.List;

/** Fixed model sources match the conversion format consumed by the local runtime. */
public final class VoiceModels {
    public record Model(String engine, String id, String name, String weight, String url) { }
    public static final List<Model> ALL = List.of(
            new Model("vosk", "small", "Vosk Português", "32 MB", "https://alphacephei.com/vosk/models"),
            whisper("tiny", "Tiny", "~75 MB", "Systran/faster-whisper-tiny"),
            whisper("base", "Base", "~145 MB", "Systran/faster-whisper-base"),
            whisper("small", "Small", "~485 MB", "Systran/faster-whisper-small"),
            whisper("medium", "Medium", "~1.5 GB", "Systran/faster-whisper-medium"),
            whisper("large-v3", "Large v3", "~3.1 GB", "Systran/faster-whisper-large-v3"),
            whisper("turbo", "Turbo", "~1.6 GB", "mobiuslabsgmbh/faster-whisper-large-v3-turbo"));
    private static Model whisper(String id, String name, String weight, String repo) {
        return new Model("whisper", id, "Whisper " + name, weight, "https://huggingface.co/" + repo);
    }
    /** The model in use (hybrid runs a Whisper model beside the command recognizer: that Whisper model is the one chosen). */
    public static Model selected(VoiceSettings s) {
        String engine = "hybrid".equals(s.engine) ? "whisper" : s.engine;
        return ALL.stream().filter(m -> m.engine().equals(engine) && (m.engine().equals("vosk") || m.id().equals(s.model))).findFirst().orElse(ALL.get(0));
    }
    private VoiceModels() { }
}
