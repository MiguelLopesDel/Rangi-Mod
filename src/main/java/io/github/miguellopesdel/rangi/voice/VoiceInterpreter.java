package io.github.miguellopesdel.rangi.voice;

import java.text.Normalizer;
import java.util.*;

/** Resolves final transcripts against a bounded, context-specific command vocabulary. */
public final class VoiceInterpreter {
    public enum Kind { ABILITY, UPROOT_FATE, GRASP_FATE, SCOPE, ORDER, NEARER, FARTHER, TURN, USE, HELP, CANCEL }
    public record Option(Kind kind, int ability, int value, String label, List<String> aliases) {
        public Option { aliases = aliases.stream().map(VoiceInterpreter::normalize).filter(s -> !s.isEmpty()).distinct().toList(); }
    }
    public record Intent(Option option, boolean execute) { }
    public enum Review { DIRECT, CONFIRM, REJECT }
    public static Review review(Result result, boolean uncertainCoverage) {
        if (!uncertainCoverage || !result.accepted()) return Review.DIRECT;
        return result.intent().execute() ? Review.REJECT : Review.CONFIRM;
    }
    public record Result(Intent intent, String error) {
        public boolean accepted() { return intent != null; }
    }
    private static final java.util.regex.Pattern MARKS = java.util.regex.Pattern.compile("\\p{M}");
    private static final java.util.regex.Pattern OTHER = java.util.regex.Pattern.compile("[^a-z0-9 ]");
    private static final java.util.regex.Pattern SPACE = java.util.regex.Pattern.compile("\\s+");
    private static final java.util.regex.Pattern ARTICLES = java.util.regex.Pattern.compile("\\b(?:o|a|os|as|de|do|da|dos|das|para|por|pelo|pela)\\b");
    private static int parentMode(Kind kind) {
        return switch (kind) { case ORDER -> 3; case GRASP_FATE -> 4; case UPROOT_FATE, SCOPE -> 7; default -> -2; };
    }
    public static String normalize(String text) {
        String lower = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return SPACE.matcher(ARTICLES.matcher(OTHER.matcher(MARKS.matcher(lower).replaceAll("")).replaceAll(" ")).replaceAll(" ")).replaceAll(" ").trim();
    }
    public static boolean contains(String text, String phrase) {
        return (" " + text + " ").contains(" " + phrase + " ");
    }
    public static Result resolve(String transcript, List<Option> options, boolean allowExecution) {
        if (transcript == null || transcript.length() > 256) return new Result(null, "rangi.voice.unknown");
        String text = normalize(transcript);
        if (text.isEmpty()) return new Result(null, "rangi.voice.silence");
        if (contains(text, "cancelar") || contains(text, "cancela"))
            return new Result(new Intent(new Option(Kind.CANCEL, -1, 0, "", List.of()), false), null);
        String guarded = text;
        // Negation inside an actual mode name (such as 'No teleport') is not a refusal.
        for (Option o : options) for (String alias : o.aliases) {
            String n = alias;
            if (n.startsWith("sem ")) guarded = (" " + guarded + " ").replace(" " + n + " ", " ").trim();
        }
        String sentence = guarded;
        if (List.of("nao", "nunca", "nem", "sem", "depois", "talvez", "se", "quando", "como").stream().anyMatch(w -> contains(sentence, w)))
            return new Result(null, "rangi.voice.negative");
        if (contains(text, "que posso fazer") || contains(text, "quais comandos") || contains(text, "ajuda"))
            return new Result(new Intent(new Option(Kind.HELP, -1, 0, "", List.of()), false), null);
        boolean execute = contains(text, "agora") || contains(text, "executar") || contains(text, "execute");
        if (execute && !allowExecution) return new Result(null, "rangi.voice.execution_disabled");
        // A final explicit verb is required for execution; 'usar' selects unless followed by 'agora'.
        Map<Option, Integer> found = new LinkedHashMap<>();
        var exact = VoicePhraseTable.match(text, options);
        for (Option option : exact.isEmpty() ? options : exact) {
            for (String alias : option.aliases) {
                String normalized = alias;
                if (normalized.isEmpty() || !contains(text, normalized)) continue;
                int score = normalized.length();
                found.merge(option, score, Math::max);
            }
        }
        Set<Integer> families = new HashSet<>();
        for (Option o : found.keySet()) if (o.kind == Kind.ABILITY && o.value < 0) families.add(o.ability);
        if (families.size() > 1) return new Result(null, "rangi.voice.ambiguous");
        if (families.size() == 1) {
            int family = families.iterator().next();
            found.keySet().removeIf(o -> o.ability >= 0 && o.ability != family);
        } else if (found.keySet().stream().anyMatch(o -> o.kind == Kind.UPROOT_FATE || o.kind == Kind.GRASP_FATE || o.kind == Kind.ORDER)) {
            // A held target supplies the meaning of a bare verb such as 'throw'.
            found.keySet().removeIf(o -> o.kind == Kind.ABILITY);
        }
        Set<Option> contextualParents = new HashSet<>();
        for (Option action : found.keySet()) if (parentMode(action.kind) >= 0)
            for (Option parent : found.keySet()) if (parent.kind == Kind.ABILITY && parent.ability == action.ability && parent.value == parentMode(action.kind)) contextualParents.add(parent);
        contextualParents.forEach(found::remove);
        boolean scopeRequest = found.keySet().stream().anyMatch(o -> o.kind == Kind.SCOPE);
        if (scopeRequest) found.keySet().removeIf(o -> o.kind == Kind.ABILITY);
        // A family name and one of its modes are one request, not competing requests.
        Set<Option> bases = new HashSet<>();
        for (Option o : found.keySet()) if (o.kind == Kind.ABILITY && o.value < 0 &&
                found.keySet().stream().anyMatch(v -> v.ability == o.ability && (v.value >= 0 || v.kind != Kind.ABILITY))) bases.add(o);
        bases.forEach(found::remove);
        int best = found.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        Set<Option> matches = new LinkedHashSet<>();
        found.forEach((option, score) -> { if (score == best) matches.add(option); });
        if (matches.size() != 1) return new Result(null, matches.isEmpty() ? "rangi.voice.unknown" : "rangi.voice.ambiguous");
        Option chosen = matches.iterator().next();
        if (chosen.kind == Kind.ABILITY && chosen.value < 0 &&
                (contains(text, "modo") || contains(text, "variante") || contains(text, "forma") || contains(text, "transformacao")))
            return new Result(null, "rangi.voice.unknown");
        // Do not silently choose one of two incompatible actions because its name is longer.
        for (Option other : found.keySet()) if (!other.equals(chosen) && other.kind != Kind.USE &&
                (other.kind != chosen.kind || other.ability != chosen.ability || other.value != chosen.value)) {
            for (String alias : other.aliases) if (contains(text, alias) &&
                    chosen.aliases.stream().noneMatch(a -> contains(a, alias)))
                return new Result(null, "rangi.voice.ambiguous");
        }
        // A recognized noun must not hide an unrecognized action in a corrupted transcript.
        String remaining = " " + text + " ";
        List<String> consumed = new ArrayList<>(chosen.aliases);
        for (Option o : options) if (o.kind == Kind.ABILITY && o.ability == chosen.ability &&
                (o.value < 0 || o.value == parentMode(chosen.kind))) consumed.addAll(o.aliases);
        consumed.sort(Comparator.comparingInt(String::length).reversed());
        for (String alias : consumed) remaining = remaining.replace(" " + alias + " ", " ");
        Set<String> fillers = Set.of("quero", "queria", "eu", "usar", "usa", "use", "usando", "selecionar", "selecione", "seleciona",
                "modo", "forma", "variante", "transformacao", "poder", "habilidade", "ativar", "ative", "ativa", "preparar", "prepare",
                "trocar", "troca", "troque", "mudar", "muda", "mude", "agora", "executar", "execute", "favor", "comando");
        for (String word : remaining.trim().split("\\s+")) if (!word.isEmpty() && !fillers.contains(word))
            return new Result(null, "rangi.voice.unknown");
        return new Result(new Intent(chosen, execute), null);
    }
    private VoiceInterpreter() { }
}
