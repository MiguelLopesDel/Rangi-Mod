package io.github.miguellopesdel.rangi.voice;

import com.google.gson.*;
import io.github.miguellopesdel.rangi.ability.*;
import io.github.miguellopesdel.rangi.arms.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static io.github.miguellopesdel.rangi.voice.VoiceInterpreter.Kind.*;

/** The same translated ability catalog is available on clients and dedicated servers. */
public final class VoiceOptions {
    private static final Map<String, String> NAMES = names();
    private static final Map<String, List<String>> ALIASES = aliases();
    private static Map<String, List<String>> aliases() {
        try (InputStream in = VoiceOptions.class.getResourceAsStream("/assets/rangi/voice/pt_br.json")) {
            if (in == null) return Map.of();
            var object = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            Map<String, List<String>> out = new HashMap<>();
            object.entrySet().forEach(e -> {
                List<String> values = new ArrayList<>(); e.getValue().getAsJsonArray().forEach(v -> values.add(v.getAsString()));
                out.put(e.getKey(), List.copyOf(values));
            });
            return Map.copyOf(out);
        } catch (IOException e) { return Map.of(); }
    }
    private static Map<String, String> names() {
        try (InputStream in = VoiceOptions.class.getResourceAsStream("/assets/rangi/lang/pt_br.json")) {
            if (in == null) return Map.of();
            JsonObject object = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            Map<String, String> out = new HashMap<>();
            object.entrySet().forEach(e -> out.put(e.getKey(), e.getValue().getAsString()));
            return Map.copyOf(out);
        } catch (IOException e) { return Map.of(); }
    }
    private static String name(String key) { return NAMES.getOrDefault(key, key); }
    private static VoiceInterpreter.Option option(VoiceInterpreter.Kind kind, int ability, int value, String label, String... aliases) {
        List<String> all = new ArrayList<>(List.of(aliases)); all.add(label);
        String key = switch (kind) {
            case UPROOT_FATE -> "rangi.uproot." + Uproot.Fate.values()[value].name().toLowerCase(Locale.ROOT);
            case GRASP_FATE -> "rangi.grasp." + Grasp.Fate.values()[value].name().toLowerCase(Locale.ROOT);
            case ORDER -> "rangi.legion." + Legion.Behavior.values()[value].name().toLowerCase(Locale.ROOT);
            case SCOPE -> "rangi.uproot.scope." + Uproot.Scope.values()[value].name().toLowerCase(Locale.ROOT);
            case TURN -> "rangi.voice.turn";
            case NEARER -> "rangi.voice.nearer";
            case FARTHER -> "rangi.voice.farther";
            default -> "";
        };
        all.addAll(ALIASES.getOrDefault(key, List.of()));
        if (kind == UPROOT_FATE || kind == GRASP_FATE) {
            String target = kind == UPROOT_FATE ? " blocos" : " criatura";
            for (String alias : List.copyOf(all)) all.add(alias + target);
        }
        return new VoiceInterpreter.Option(kind, ability, value, label, List.copyOf(all));
    }
    public static List<VoiceInterpreter.Option> catalog(int granted, boolean uproot, boolean grasp, boolean legion) {
        return catalog(granted, uproot, uproot, grasp, legion);
    }
    public static List<VoiceInterpreter.Option> catalog(int granted, boolean uproot, boolean ready, boolean grasp, boolean legion) {
        List<VoiceInterpreter.Option> out = new ArrayList<>();
        boolean armsGranted = AbilityGroup.granted(granted, RangiAbility.ARMS);
        uproot &= armsGranted; ready &= uproot; grasp &= armsGranted; legion &= armsGranted;
        for (RangiAbility a : RangiAbility.values()) if (AbilityGroup.granted(granted, a)) {
            String label = name("rangi.ability." + a.id());
            String group = name("rangi.group." + AbilityGroup.of(a).id());
            List<String> aliases = new ArrayList<>(List.of(label, a.id()));
            aliases.addAll(ALIASES.getOrDefault("rangi.ability." + a.id(), List.of()));
            if (!group.startsWith("rangi.") && !AbilityGroup.of(a).combined()) aliases.add(group);
            if (a == RangiAbility.ARMS) aliases.addAll(List.of("bracos", "sombras", "maos de sombra"));
            out.add(new VoiceInterpreter.Option(ABILITY, a.ordinal(), -1, label, aliases));
            for (int m = 0; m < AbilityVariants.count(a); m++) {
                String variant = name(AbilityVariants.key(a, m));
                List<String> modes = new ArrayList<>(List.of(variant, label + " " + variant));
                modes.addAll(ALIASES.getOrDefault(AbilityVariants.key(a, m), List.of()));
                if (a == RangiAbility.ARMS && m == 7) modes.addAll(List.of("arrancar blocos", "arrancar", "arrancar os blocos"));
                if (a == RangiAbility.ARMS && m == 4) modes.addAll(List.of("agarrar criaturas", "agarrar mob"));
                if (a == RangiAbility.ARMS && m == 5) modes.add("me carregar");
                if (a == RangiAbility.ARMS && m == 8) modes.addAll(List.of("aparar", "defender ataques", "bloquear ataques"));
                if (a == RangiAbility.ARMS && m == 9) modes.addAll(List.of("retaguarda", "proteger as costas", "guardar as costas"));
                if (a == RangiAbility.ARMS && m == 10) modes.addAll(List.of("espancamento", "espancar", "todos batem"));
                if (a == RangiAbility.ARMS && m == 11) modes.addAll(List.of("escavar", "cavar", "minerar", "quebrar blocos"));
                if (a == RangiAbility.ARMS && m == 12) modes.addAll(List.of("enraizar", "prender os pes", "segurar pelos pes"));
                if (a == RangiAbility.ARMS && m == 13) modes.addAll(List.of("construir", "construcao", "colocar blocos"));
                if (a == RangiAbility.ARMS && m == 14) modes.addAll(List.of("colheita", "colher", "colher plantacao"));
                if (a == RangiAbility.ARMS && m == 15) modes.addAll(List.of("buscar", "pegar de longe", "trazer"));
                out.add(new VoiceInterpreter.Option(ABILITY, a.ordinal(), m, variant, modes));
            }
        }
        if (uproot || grasp) {
            if (uproot) for (Uproot.Fate f : Uproot.Fate.values())
                out.add(option(UPROOT_FATE, RangiAbility.ARMS.ordinal(), f.ordinal(), name("rangi.uproot." + f.name().toLowerCase(Locale.ROOT)),
                        switch (f) { case PLACE -> "colocar"; case HURL -> "arremessar"; case CRUSH -> "esmagar"; case SLAM -> "cravar"; case RETURN -> "devolver"; },
                        name("rangi.uproot." + f.name().toLowerCase(Locale.ROOT)) + " blocos",
                        name("rangi.uproot." + f.name().toLowerCase(Locale.ROOT)) + " a peca"));
            if (grasp) for (Grasp.Fate f : Grasp.Fate.values())
                out.add(option(GRASP_FATE, RangiAbility.ARMS.ordinal(), f.ordinal(), name("rangi.grasp." + f.name().toLowerCase(Locale.ROOT)),
                        switch (f) { case HURL -> "arremessar"; case SLAM -> "cravar"; case BEAT -> "surrar"; case CRUSH -> "esmagar"; case BEATDOWN -> "espancar"; case PLACE -> "soltar"; case COLLIDE -> "colidir"; case PILE -> "empilhar"; case DISARM -> "desarmar"; },
                        name("rangi.grasp." + f.name().toLowerCase(Locale.ROOT)) + " criatura",
                        name("rangi.grasp." + f.name().toLowerCase(Locale.ROOT)) + " o mob"));
        }
        if (armsGranted && !uproot && !grasp) {
            for (Uproot.Scope scope : Uproot.Scope.values()) {
                String label = name("rangi.uproot.scope." + scope.name().toLowerCase(Locale.ROOT));
                String[] synonyms = switch (scope.name()) {
                    case "BLOCK" -> new String[]{"so um bloco", "um bloco", "pegar bloco", "pega bloco", "pegue bloco", "pegar um bloco", "pegar esse bloco"};
                    case "SET" -> new String[]{"mesmo tipo", "conjunto de blocos"};
                    case "STRUCTURE" -> new String[]{"estrutura inteira", "toda a estrutura"};
                    default -> new String[]{label};
                };
                out.add(option(SCOPE, RangiAbility.ARMS.ordinal(), scope.ordinal(), label, synonyms));
            }
        }
        if (ready) {
            out.add(option(NEARER, -1, 0, "mais perto", "aproximar"));
            out.add(option(FARTHER, -1, 0, "mais longe", "afastar"));
            out.add(option(TURN, -1, 0, "girar", "rotacionar"));
        }
        if (armsGranted) for (Legion.Behavior b : Legion.Behavior.values())
            out.add(option(ORDER, RangiAbility.ARMS.ordinal(), b.ordinal(), name("rangi.legion." + b.name().toLowerCase(Locale.ROOT))));
        out.add(option(USE, -1, 0, "habilidade atual", "usar agora", "executar agora"));
        // one's own inventory (opened on one's own side, never told to the server)
        out.add(option(INVENTORY, -1, 0, "mochila", "abrir mochila", "abre mochila", "abrir inventario", "abre inventario", "inventario",
                "abrir bolsa", "abre bolsa"));
        // stopping what the arms are about, whatever that is just now (see VoiceCommands.stop)
        if (armsGranted) out.add(option(STOP, -1, 0, "parar", "pare", "parem", "pararem", "chega"));
        return List.copyOf(out);
    }
    public static String vocabulary(List<VoiceInterpreter.Option> options, int selected) {
        String common = "Sombras, braços, modo, usar, selecionar, agora, não, cancelar, arremessar, devolver, cravar, arrancar, blocos, estrutura, criatura. ";
        String names = String.join(", ", options.stream().sorted(java.util.Comparator.comparingInt(o ->
                o.kind() != ABILITY ? 0 : o.ability() == selected ? 1 : o.value() < 0 ? 2 : 3))
                .map(VoiceInterpreter.Option::label).distinct().toList());
        String result = common + names;
        return result.substring(0, Math.min(1200, result.length()));
    }
    public record SpeechVocabulary(List<String> phrases, Map<String, List<String>> lexicon) { }
    private static final class SpeechAssets {
        static final Map<String, List<String>> LEXICON = buildLexicon();
        private static Map<String, List<String>> buildLexicon() {
            Map<String, java.util.SortedSet<String>> words = new TreeMap<>();
            List<String> raw = new ArrayList<>(NAMES.values());
            ALIASES.values().forEach(raw::addAll);
            var pattern = java.util.regex.Pattern.compile("\\p{L}+");
            for (String phrase : raw) {
                var matcher = pattern.matcher(phrase.toLowerCase(Locale.ROOT));
                while (matcher.find()) {
                    String word = matcher.group();
                    if (word.length() > 40) continue;
                    String folded = java.text.Normalizer.normalize(word, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
                    words.computeIfAbsent(folded, k -> new TreeSet<>()).add(word);
                }
            }
            Map<String, List<String>> out = new LinkedHashMap<>();
            words.entrySet().stream().limit(4096).forEach(e -> out.put(e.getKey(), e.getValue().stream().limit(4).toList()));
            return Map.copyOf(out);
        }
    }
    public static SpeechVocabulary grammar(List<VoiceInterpreter.Option> options) { return grammar(options, List.of()); }
    public static SpeechVocabulary grammar(List<VoiceInterpreter.Option> options, Collection<String> customAliases) {
        LinkedHashSet<String> phrases = new LinkedHashSet<>(List.of("[unk]", "não", "nunca", "se eu", "quando",
                "cancelar comando", "o que posso fazer", "ajuda", "não arremessar agora", "se eu arremessar agora",
                "arremessar ou devolver agora", "mais perto", "mais longe", "girar", "para", "por", "com", "os", "as", "do", "da", "ativar"));
        phrases.addAll(customAliases);
        // Reserve grammar space for short commands and contextual actions before verbose combinations.
        for (var o : options) if (o.kind() != ABILITY)
            for (String alias : o.aliases()) { phrases.add(alias); phrases.add(alias + " agora"); }
        for (var o : options) for (String alias : o.aliases()) {
            phrases.add(alias); phrases.add("modo " + alias); phrases.add("não " + alias);
        }
        for (var o : options) if (o.kind() == ABILITY && o.value() >= 0) {
            var base = options.stream().filter(b -> b.kind() == ABILITY && b.ability() == o.ability() && b.value() < 0).findFirst().orElseThrow();
            for (String family : base.aliases()) for (String prefix : List.of("usar ", "selecionar ", "quero usar ", "não usar ", "se eu usar "))
                phrases.add(prefix + family + " modo " + o.label());
            for (String family : base.aliases()) {
                phrases.add("usar " + family + " para " + o.label());
                phrases.add("quero usar " + family + " para " + o.label());
            }
        }
        for (var o : options) for (String alias : o.aliases()) phrases.add(alias);
        for (var o : options) for (String alias : o.aliases()) for (String prefix : List.of("usar ", "quero usar ", "selecionar ", "modo ", "não ", "se eu ")) {
            phrases.add(prefix + alias); phrases.add(prefix + alias + " agora");
        }
        List<String> bounded = new ArrayList<>(); int characters = 0;
        for (String phrase : phrases) {
            if (phrase.length() > 200) continue;
            if (bounded.size() >= 8192 || characters + phrase.length() > 200000) break;
            bounded.add(phrase); characters += phrase.length();
        }
        return new SpeechVocabulary(List.copyOf(bounded), SpeechAssets.LEXICON);
    }
    private VoiceOptions() { }
}
