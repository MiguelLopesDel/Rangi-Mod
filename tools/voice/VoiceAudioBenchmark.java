import com.google.gson.*;
import io.github.miguellopesdel.rangi.ability.*;
import io.github.miguellopesdel.rangi.voice.*;
import io.github.miguellopesdel.rangi.client.voice.LocalTranscriber;
import java.nio.file.*;
import java.util.*;
import javax.sound.sampled.*;

/** Runs the actual client recognition/fallback policy on an offline PCM WAV corpus. */
public final class VoiceAudioBenchmark {
    private static boolean matchesExpected(JsonObject c, VoiceInterpreter.Result source, VoiceInterpreter.Result actual) {
        if (c.has("expectedReject") && c.get("expectedReject").getAsBoolean()) return !actual.accepted();
        if (c.has("expected")) {
            if (!actual.accepted()) return false;
            var e = c.getAsJsonObject("expected"); var o = actual.intent().option();
            return o.kind().name().equals(e.get("kind").getAsString()) && o.ability() == e.get("ability").getAsInt()
                    && o.value() == e.get("mode").getAsInt() && actual.intent().execute() == e.get("execute").getAsBoolean();
        }
        return source.accepted() ? actual.accepted() && source.intent().equals(actual.intent()) : !actual.accepted();
    }
    public static void main(String[] args) throws Exception {
        Path corpus = Path.of(args[0]), destination = Path.of(args[1]);
        String endpoint = args[2];
        var cases = JsonParser.parseString(Files.readString(corpus)).getAsJsonArray();
        var gson = new GsonBuilder().setPrettyPrinting().create();
        var results = new ArrayList<Map<String,Object>>();
        for (var raw : cases) {
            var c = raw.getAsJsonObject(); String phrase = c.get("phrase").getAsString();
            int mask = (1 << RangiAbility.values().length) - 1;
            boolean piece = c.has("piece") && c.get("piece").getAsBoolean();
            boolean mob = c.has("mob") && c.get("mob").getAsBoolean();
            boolean legion = c.has("legion") && c.get("legion").getAsBoolean();
            long prepareAt = System.nanoTime();
            var options = VoiceOptions.catalog(mask, piece, mob, legion);
            var grammar = VoiceOptions.grammar(options);
            var hints = VoiceOptions.vocabulary(options, RangiAbility.ARMS.ordinal());
            double preparationMs = (System.nanoTime() - prepareAt) / 1_000_000.0;
            var expected = VoiceInterpreter.resolve(phrase, options, true);
            byte[] pcm;
            try (var audio = AudioSystem.getAudioInputStream(Path.of(c.get("path").getAsString()).toFile())) {
                if (audio.getFormat().getSampleRate() != 16000 || audio.getFormat().getChannels() != 1 || audio.getFormat().getSampleSizeInBits() != 16)
                    throw new IllegalArgumentException("Expected PCM16 mono at 16 kHz");
                pcm = audio.readAllBytes();
            }
            long begin = System.nanoTime();
            try {
            var speech = LocalTranscriber.recognize(pcm, endpoint, hints, grammar, null);
            double fastMs = (System.nanoTime() - begin) / 1_000_000.0;
            var actual = VoiceInterpreter.resolve(speech.text(), options, true);
            double fallbackMs = 0;
            if (speech.blocked()) actual = new VoiceInterpreter.Result(null, "rangi.voice.incomplete");
            else if (speech.fallback() && !actual.accepted() &&
                    (actual.error().equals("rangi.voice.unknown") || actual.error().equals("rangi.voice.silence"))) {
                long at = System.nanoTime();
                speech = LocalTranscriber.recognize(pcm, endpoint, hints, grammar, "whisper");
                fallbackMs = (System.nanoTime() - at) / 1_000_000.0;
                actual = speech.blocked() ? new VoiceInterpreter.Result(null, "rangi.voice.incomplete") : VoiceInterpreter.resolve(speech.text(), options, true);
            }
            var review = VoiceInterpreter.review(actual, !speech.coverageWarning().isEmpty());
            if (review == VoiceInterpreter.Review.REJECT)
                actual = new VoiceInterpreter.Result(null, "rangi.voice.execution_unclear");
            double totalMs = preparationMs + (System.nanoTime() - begin) / 1_000_000.0;
            boolean pass = matchesExpected(c, expected, actual);
            var row = new LinkedHashMap<String,Object>();
            row.put("phrase",phrase);row.put("text",speech.text());row.put("sourceInterpretation",expected);
            row.put("expected",c.has("expected") ? c.get("expected") : expected);row.put("expectedReject",c.has("expectedReject") && c.get("expectedReject").getAsBoolean());row.put("actual",actual);
            row.put("pass",pass);row.put("engine",speech.engine());row.put("blocked",speech.blocked());row.put("coverageWarning",speech.coverageWarning());row.put("review",review.name());
            row.put("preparationMs",preparationMs);row.put("fastMs",fastMs);row.put("fallbackMs",fallbackMs);row.put("totalMs",totalMs);
            results.add(row);
            Files.writeString(destination,gson.toJson(results));
            System.out.println(results.size()+"/"+cases.size()+" "+pass+" "+String.format(Locale.ROOT,"%.1f",totalMs)+" ms "+phrase+" => "+speech.text());
            } catch (Exception failure) {
                var row = new LinkedHashMap<String,Object>(); row.put("phrase",phrase); row.put("expected",expected);
                row.put("actual",new VoiceInterpreter.Result(null,"rangi.voice.audio_error")); row.put("pass",false);
                row.put("engine","error"); row.put("text",""); row.put("blocked",false);
                row.put("error",failure.getClass().getSimpleName()); row.put("preparationMs",preparationMs); row.put("totalMs",preparationMs+(System.nanoTime()-begin)/1_000_000.0);
                results.add(row); Files.writeString(destination,gson.toJson(results));
                System.out.println(results.size()+"/"+cases.size()+" ERROR "+failure.getClass().getSimpleName()+" "+phrase);
            }
        }
    }
}
