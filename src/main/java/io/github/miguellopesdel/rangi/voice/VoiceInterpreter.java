package io.github.miguellopesdel.rangi.voice;

import java.text.Normalizer;
import java.util.*;

/** Resolves final transcripts against a bounded, context-specific command vocabulary. */
public final class VoiceInterpreter {
    public enum Kind { ABILITY, UPROOT_FATE, GRASP_FATE, SCOPE, ORDER, NEARER, FARTHER, TURN, USE, HELP, CANCEL, STOP, INVENTORY }
    public record Option(Kind kind, int ability, int value, String label, List<String> aliases) {
        public Option { aliases = aliases.stream().map(VoiceInterpreter::normalize).filter(s -> !s.isEmpty()).distinct().toList(); }
    }
    /** Whether something is to be turned on or off (said so: "ligar X", "desligar X"), or neither. */
    public enum Switch { NONE, ON, OFF }
    public record Intent(Option option, boolean execute, Switch turn) {
        public Intent(Option option, boolean execute) { this(option, execute, Switch.NONE); }
    }
    /** The ways of saying a thing is to be turned off, and on. */
    private static final Set<String> OFF_WORDS = Set.of("desligar", "desliga", "desligue", "desabilitar", "desabilita", "desabilite",
            "desativar", "desativa", "desative", "encerrar", "encerra", "encerre", "dispensar", "dispensa", "dispense",
            "tirar", "tira", "tire", "remover", "remove", "remova", "abaixar", "abaixa", "abaixe");
    private static final Set<String> ON_WORDS = Set.of("ligar", "liga", "ligue", "habilitar", "habilita", "habilite");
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
        String text = correct(normalize(transcript), options);
        if (text.isEmpty()) return new Result(null, "rangi.voice.silence");
        // turning something on or off: what is to be is the rest, said as any command is
        Switch turn = Switch.NONE;
        StringBuilder rest = new StringBuilder();
        for (String word : text.split(" ")) {
            if (OFF_WORDS.contains(word)) turn = Switch.OFF;
            else if (ON_WORDS.contains(word) && turn == Switch.NONE) turn = Switch.ON;
            else rest.append(rest.length() == 0 ? "" : " ").append(word);
        }
        if (turn != Switch.NONE) {
            if (rest.length() == 0) return new Result(null, "rangi.voice.unknown");
            Result what = resolve(rest.toString(), options, true);
            if (!what.accepted()) return what;
            Kind kind = what.intent().option().kind();
            if (kind != Kind.ABILITY && kind != Kind.ORDER) return new Result(null, "rangi.voice.unknown");
            // (turning off is always heard; turning on carries something out, so only where that is allowed)
            if (turn == Switch.ON && !allowExecution) return new Result(new Intent(what.intent().option(), false), null);
            return new Result(new Intent(what.intent().option(), true, turn), null);
        }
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
        for (String word : remaining.trim().split("\\s+")) if (!word.isEmpty() && !FILLERS.contains(word))
            return new Result(null, "rangi.voice.unknown");
        return new Result(new Intent(chosen, execute), null);
    }
    // ------------------------------------------------------------------ heard a little wrong

    /** Words that may be said about a command without being part of it. */
    private static final Set<String> FILLERS = Set.of("quero", "queria", "eu", "usar", "usa", "use", "usando", "selecionar", "selecione", "seleciona",
            "modo", "forma", "variante", "transformacao", "poder", "habilidade", "ativar", "ative", "ativa", "preparar", "prepare",
            "trocar", "troca", "troque", "mudar", "muda", "mude", "agora", "executar", "execute", "favor", "comando",
            "pra", "pro", "ok", "vai", "bora", "vamos", "entao", "ai", "la");

    /** Words never corrected to, nor from: refusals and conditions must be heard as they were said. */
    private static final Set<String> GUARDED = Set.of("nao", "nunca", "nem", "sem", "depois", "talvez", "se", "quando", "como", "cancelar", "cancela");
    /** Words of the commands themselves, besides the options' names (corrected to, as those are). */
    private static final List<String> COMMON = List.of("desligar", "desabilitar", "desativar", "ligar", "habilitar", "encerrar", "pegar", "usar", "modo", "agora", "executar", "selecionar", "ativar", "trocar", "mudar",
            "quero", "habilidade", "poder", "comando", "legiao", "bracos", "sombras", "blocos", "estrutura", "criatura", "ajuda");

    /**
     * Each word heard that is not one of the words the commands are made of, and sounds near enough to just
     * one of them (as Portuguese is spoken: s, ss, c, z alike; ch and x; a verb's final r dropped; and so on),
     * taken for that one: a recognizer mishearing a letter or two ("arranca" for "arrancar", "garimpa" for
     * "garimpar") no longer loses the command. Words too short to tell apart, refusals and conditions are
     * never changed, and nothing is changed into them.
     */
    static String correct(String text, List<Option> options) {
        if (text.isEmpty()) return text;
        Set<String> vocabulary = new HashSet<>(COMMON);
        // (every way of turning off or on is a word of its own, never mistaken for another)
        vocabulary.addAll(OFF_WORDS);
        vocabulary.addAll(ON_WORDS);
        vocabulary.addAll(FILLERS);
        for (Option o : options) for (String alias : o.aliases) vocabulary.addAll(Arrays.asList(alias.split(" ")));
        vocabulary.removeIf(w -> w.length() < 3 || GUARDED.contains(w));
        StringBuilder out = new StringBuilder();
        for (String word : text.split(" ")) {
            String chosen = word;
            if (word.length() >= 4 && !GUARDED.contains(word) && !vocabulary.contains(word)) {
                String sound = sound(word), best = null;
                double first = 0, second = 0;
                for (String known : vocabulary) {
                    double sim = similarity(sound, sound(known));
                    if (sim > first) {
                        second = first;
                        first = sim;
                        best = known;
                    } else if (sim > second) second = sim;
                }
                if (best != null && first >= 0.75 && first - second >= 0.08) chosen = best;
            }
            if (out.length() > 0) out.append(' ');
            out.append(chosen);
        }
        return out.toString();
    }

    /**
     * How near two transcripts of the same speech must sound to be taken as the same words: the command-only
     * recognizer's reading is believed only where the open one heard about the same (measured on a corpus of
     * spoken commands: above this, its readings are mostly right; below it, mostly a command forced onto
     * something else).
     */
    public static final double ALIKE = 0.6;

    /** How alike two transcripts sound (1 the same), as whole utterances. */
    public static double soundsAlike(String a, String b) {
        String x = sound(String.join("", normalize(a).split(" "))), y = sound(String.join("", normalize(b).split(" ")));
        if (x.isEmpty() || y.isEmpty()) return 0;
        return similarity(x, y);
    }

    /** A word as it sounds, roughly, in Brazilian Portuguese (of a word already lower case and without accents). */
    static String sound(String w) {
        w = w.replace("ch", "x").replace("lh", "l").replace("nh", "n").replace("rr", "r").replace("ss", "s")
                .replace("qu", "k").replace("gu", "g").replace("sc", "s");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i), next = i + 1 < w.length() ? w.charAt(i + 1) : ' ';
            switch (c) {
                case 'h' -> { }
                case 'c' -> b.append(next == 'e' || next == 'i' ? 's' : 'k');
                case 'g' -> b.append(next == 'e' || next == 'i' ? 'j' : 'g');
                case 'z' -> b.append('s');
                case 'y' -> b.append('i');
                case 'w' -> b.append('v');
                default -> b.append(c);
            }
        }
        String s = b.toString();
        // (a verb's final r and a plural's s are often lost; a final o and e are said u and i)
        if (s.length() > 3 && (s.endsWith("r") || s.endsWith("s"))) s = s.substring(0, s.length() - 1);
        if (s.endsWith("o")) s = s.substring(0, s.length() - 1) + "u";
        else if (s.endsWith("e")) s = s.substring(0, s.length() - 1) + "i";
        return s;
    }

    /** How alike two sounds are (1 the same), by how few letters would have to change. */
    static double similarity(String a, String b) {
        if (a.equals(b)) return 1;
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++)
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return 1 - prev[b.length()] / (double) Math.max(a.length(), b.length());
    }

    private VoiceInterpreter() { }
}
