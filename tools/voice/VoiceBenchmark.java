import com.google.gson.*;
import io.github.miguellopesdel.rangi.ability.*;
import io.github.miguellopesdel.rangi.voice.*;
import java.nio.file.*;
import java.util.*;

/** Offline catalog, intent and latency probe; compile against the mod's temporary classes. */
public final class VoiceBenchmark {
    record Case(String phrase, VoiceInterpreter.Kind kind, int ability, int mode, boolean execute, boolean reject,
                boolean piece, boolean mob, boolean legion) { }
    static final int ALL = (1 << RangiAbility.values().length) - 1;
    static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    static List<VoiceInterpreter.Option> options(Case c) { return VoiceOptions.catalog(ALL, c.piece, c.mob, c.legion); }
    static boolean correct(Case c, VoiceInterpreter.Result r) {
        if (c.reject) return !r.accepted();
        if (!r.accepted()) return false;
        var o = r.intent().option();
        return o.kind() == c.kind && o.ability() == c.ability && o.value() == c.mode && r.intent().execute() == c.execute;
    }
    public static void main(String[] args) throws Exception {
        Path destination = Path.of(args[0]); Files.createDirectories(destination);
        List<Case> cases = new ArrayList<>();
        var catalog = VoiceOptions.catalog(ALL, false, false, false);
        for (var o : catalog) if (o.kind() == VoiceInterpreter.Kind.ABILITY && o.value() >= 0) {
            var base = catalog.stream().filter(v -> v.kind() == o.kind() && v.ability() == o.ability() && v.value() < 0).findFirst().orElseThrow();
            String full = base.label() + " modo " + o.label();
            for (String phrase : List.of("selecionar " + full, "quero usar " + full, "queria usar " + full,
                    "troca para " + o.label() + " da habilidade " + base.label(), "preparar " + full, "usar " + full + " agora"))
                cases.add(new Case(phrase, o.kind(), o.ability(), o.value(), phrase.endsWith(" agora"), false, false, false, false));
            for (String prefix : List.of("não usar ", "se eu usar ", "talvez usar "))
                cases.add(new Case(prefix + full, o.kind(), o.ability(), o.value(), false, true, false, false, false));
        }
        for (var o : catalog) if (o.kind() == VoiceInterpreter.Kind.ABILITY) {
            var base = catalog.stream().filter(v -> v.kind() == o.kind() && v.ability() == o.ability() && v.value() < 0).findFirst().orElseThrow();
            for (String alias : o.aliases()) if (!alias.equals(VoiceInterpreter.normalize(o.label()))) {
                String phrase = (o.value() < 0 ? "quero usar " : "quero usar " + base.label() + " modo ") + alias;
                // A family nickname can also be the exact name of one of its concrete modes.
                int mode = o.value();
                if (mode < 0) for (var concrete : catalog) if (concrete.kind() == o.kind() && concrete.ability() == o.ability()
                        && concrete.value() >= 0 && concrete.aliases().contains(alias)) { mode = concrete.value(); break; }
                cases.add(new Case(phrase, o.kind(), o.ability(), mode, false, false, false, false, false));
            }
        }
        for (boolean piece : List.of(false, true)) for (boolean mob : List.of(false, true)) {
            var context = VoiceOptions.catalog(ALL, piece, mob, true);
            for (var o : context) if (o.kind() != VoiceInterpreter.Kind.ABILITY && o.kind() != VoiceInterpreter.Kind.USE) {
                String phrase = o.label();
                if (o.kind() == VoiceInterpreter.Kind.UPROOT_FATE && mob) phrase += " blocos";
                if (o.kind() == VoiceInterpreter.Kind.GRASP_FATE && piece) phrase += " criatura";
                for (boolean execute : List.of(false, true))
                    cases.add(new Case(phrase + (execute ? " agora" : ""), o.kind(), o.ability(), o.value(), execute, false, piece, mob, true));
            }
        }
        for (var o : catalog) if (o.kind() == VoiceInterpreter.Kind.ABILITY && o.value() < 0) {
            for (String prefix : List.of("selecionar ", "quero usar "))
                cases.add(new Case(prefix + o.label(), o.kind(), o.ability(), -1, false, false, false, false, false));
        }
        Map<Case, List<VoiceInterpreter.Option>> catalogs = new HashMap<>();
        for (Case c : cases) catalogs.put(c, options(c));
        for (int n = 0; n < 3; n++) for (Case c : cases) VoiceInterpreter.resolve(c.phrase, catalogs.get(c), true);
        List<Map<String, Object>> results = new ArrayList<>(); List<Double> millis = new ArrayList<>(); int passed = 0;
        for (Case c : cases) {
            long start = System.nanoTime(); var r = VoiceInterpreter.resolve(c.phrase, catalogs.get(c), true);
            double ms = (System.nanoTime() - start) / 1_000_000.0; millis.add(ms);
            boolean ok = correct(c, r); if (ok) passed++;
            var row = new LinkedHashMap<String, Object>(); row.put("case", c); row.put("result", r); row.put("pass", ok); row.put("ms", ms); results.add(row);
        }
        Collections.sort(millis);
        var summary = Map.of("cases", cases.size(), "passed", passed, "medianMs", millis.get(millis.size()/2),
                "p95Ms", millis.get((int)(millis.size()*.95)), "maxMs", millis.get(millis.size()-1));
        Files.writeString(destination.resolve("intent-results.json"), JSON.toJson(results));
        Files.writeString(destination.resolve("intent-summary.json"), JSON.toJson(summary));
        Files.writeString(destination.resolve("audio-cases.json"), JSON.toJson(cases.stream()
                .filter(c -> c.kind == VoiceInterpreter.Kind.ABILITY && c.phrase.startsWith("selecionar ")).toList()));
        if (args.length > 1) {
            var recordings = JsonParser.parseString(Files.readString(Path.of(args[1]))).getAsJsonArray();
            List<Map<String,Object>> analyzed = new ArrayList<>();
            for (var raw : recordings) {
                var record = raw.getAsJsonObject(); String phrase = record.get("phrase").getAsString();
                boolean piece = !record.has("piece") || record.get("piece").getAsBoolean();
                boolean mob = record.has("mob") && record.get("mob").getAsBoolean();
                boolean legion = !record.has("legion") || record.get("legion").getAsBoolean();
                var vocabulary = VoiceOptions.catalog(ALL, piece, mob, legion);
                var expected = VoiceInterpreter.resolve(phrase, vocabulary, true);
                var actual = VoiceInterpreter.resolve(record.get("text").getAsString(), vocabulary, true);
                boolean same = expected.accepted() ? actual.accepted() && expected.intent().equals(actual.intent()) : !actual.accepted();
                var row = new LinkedHashMap<String,Object>(); row.put("audio", raw); row.put("expected", expected); row.put("actual", actual); row.put("sameIntent", same); analyzed.add(row);
            }
            Files.writeString(destination.resolve("audio-intents.json"), JSON.toJson(analyzed));
        }
        System.out.println(JSON.toJson(summary));
    }
}
