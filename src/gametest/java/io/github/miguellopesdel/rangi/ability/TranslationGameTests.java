package io.github.miguellopesdel.rangi.ability;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Every name and description the wheels and HUD show exists in English and Portuguese. */
@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class TranslationGameTests {
    private static final Pattern WORD = Pattern.compile("\\p{L}{3,}");

    private static JsonObject lang(String code) {
        var in = TranslationGameTests.class.getResourceAsStream("/assets/rangi/lang/" + code + ".json");
        if (in == null) throw new AssertionError("Missing language file " + code);
        return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static String key(Component c) {
        return c.getContents() instanceof TranslatableContents t ? t.getKey() : null;
    }

    /** The keys the game builds at run time for abilities, their variants and the sets. */
    private static List<String> builtKeys() {
        List<String> keys = new ArrayList<>();
        for (RangiAbility a : RangiAbility.values()) {
            keys.add(key(a.displayName()));
            keys.add(key(a.description()));
            for (int i = 0; i < AbilityVariants.count(a); i++) {
                keys.add(AbilityVariants.key(a, i));
            }
        }
        for (AbilityGroup g : AbilityGroup.values()) {
            if (g.combined()) {
                keys.add(key(g.displayName()));
                keys.add(key(g.description()));
            }
        }
        keys.removeIf(k -> k == null);
        return keys;
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 20)
    public static void everyBuiltKeyIsTranslatedInBothLanguages(GameTestHelper helper) {
        JsonObject en = lang("en_us"), pt = lang("pt_br");
        TreeSet<String> missing = new TreeSet<>();
        for (String k : builtKeys()) {
            if (!en.has(k)) missing.add("en_us: " + k);
            if (!pt.has(k)) missing.add("pt_br: " + k);
        }
        if (!missing.isEmpty()) throw new AssertionError("Untranslated keys: " + missing);
        helper.succeed();
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 20)
    public static void languagesHaveTheSameKeysAndPortugueseIsTranslated(GameTestHelper helper) {
        JsonObject en = lang("en_us"), pt = lang("pt_br");
        TreeSet<String> problems = new TreeSet<>();
        for (String k : en.keySet()) if (!pt.has(k)) problems.add("only in en_us: " + k);
        for (String k : pt.keySet()) if (!en.has(k)) problems.add("only in pt_br: " + k);
        for (String k : en.keySet()) {
            if (!pt.has(k)) continue;
            String text = en.get(k).getAsString();
            // A sentence left identical in Portuguese was never translated (names may stay the same)
            if (text.equals(pt.get(k).getAsString()) && WORD.matcher(text).results().count() >= 3) {
                problems.add("pt_br still in English: " + k);
            }
        }
        if (!problems.isEmpty()) throw new AssertionError(String.join("; ", problems));
        helper.succeed();
    }
}
