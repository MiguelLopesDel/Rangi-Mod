package io.github.miguellopesdel.rangi.voice;

import java.util.*;
import java.util.regex.Pattern;

/** Exact phrases are indexed only for commands currently available to the player. */
final class VoicePhraseTable {
    private static final int CACHE_SIZE = 4;
    private static final Map<List<VoiceInterpreter.Option>, Map<String, List<VoiceInterpreter.Option>>> CACHE =
            new LinkedHashMap<>(CACHE_SIZE, 0.75f, true);
    private static final Pattern PREFIX = Pattern.compile("^(?:(?:eu|quero|queria|usar|usa|use|selecionar|selecione|seleciona|modo|forma|variante|poder|habilidade|ativar|ative|ativa|preparar|prepare|trocar|troca|troque|mudar|muda|mude|executar|execute) )+");
    static synchronized List<VoiceInterpreter.Option> match(String text, List<VoiceInterpreter.Option> options) {
        Map<String, List<VoiceInterpreter.Option>> table = CACHE.get(options);
        if (table == null) {
            Map<String, List<VoiceInterpreter.Option>> entries = new HashMap<>();
            for (var option : options) for (String phrase : option.aliases())
                entries.computeIfAbsent(phrase, k -> new ArrayList<>()).add(option);
            Map<String, List<VoiceInterpreter.Option>> frozen = new HashMap<>();
            entries.forEach((phrase, matches) -> frozen.put(phrase, List.copyOf(matches)));
            table = Map.copyOf(frozen);
            CACHE.put(List.copyOf(options), table);
            while (CACHE.size() > CACHE_SIZE) CACHE.remove(CACHE.keySet().iterator().next());
        }
        var exact = table.get(text);
        if (exact != null) return exact;
        String shortCommand = text.endsWith(" agora") ? text.substring(0, text.length() - 6) : text;
        shortCommand = PREFIX.matcher(shortCommand).replaceFirst("");
        return table.getOrDefault(shortCommand, List.of());
    }
    private VoicePhraseTable() { }
}
