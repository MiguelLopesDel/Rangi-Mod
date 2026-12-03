package io.github.miguellopesdel.rangi.mistress.mind;

import java.util.Locale;

/** The way a model family follows instructions best (see {@link AmayaPrompt}). */
public enum Family {
    AUTO, CLAUDE, GEMINI, OPENAI, LOCAL;

    static Family resolve(Family chosen, Provider.Kind kind, String model) {
        if (chosen != AUTO) return chosen;
        String m = model.toLowerCase(Locale.ROOT);
        if (m.contains("claude")) return CLAUDE;
        if (m.contains("gemini") || m.contains("gemma")) return GEMINI;
        if (kind == Provider.Kind.ANTHROPIC) return CLAUDE;
        if (kind == Provider.Kind.GEMINI || kind == Provider.Kind.AGY) return GEMINI;
        if (m.startsWith("gpt") || m.matches("o\\d.*")) return OPENAI;
        return LOCAL;
    }
}
