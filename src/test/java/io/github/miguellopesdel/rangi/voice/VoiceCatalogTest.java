package io.github.miguellopesdel.rangi.voice;

import io.github.miguellopesdel.rangi.ability.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VoiceCatalogTest {
    @Test void realCatalogSelectsUprootUsingBothNaturalExamples() {
        var options = VoiceOptions.catalog(1 << RangiAbility.ARMS.ordinal(), false, false, false);
        for (String text : new String[]{"usar sombras modo arrancar", "usar braços para arrancar os blocos"}) {
            var r = VoiceInterpreter.resolve(text, options, true);
            assertTrue(r.accepted(), r.error()); assertEquals(7, r.intent().option().value());
            assertFalse(r.intent().execute());
        }
    }
    @Test void explicitFamilyDisambiguatesSharedNamesAcrossAllPowers() {
        var options = VoiceOptions.catalog((1 << RangiAbility.values().length) - 1, false, false, false);
        var arms = VoiceInterpreter.resolve("usar sombras modo arrancar", options, true);
        assertTrue(arms.accepted(), arms.error()); assertEquals(RangiAbility.ARMS.ordinal(), arms.intent().option().ability());
        var heart = VoiceInterpreter.resolve("coração arrancar", options, true);
        assertTrue(heart.accepted(), heart.error()); assertEquals(RangiAbility.HEART.ordinal(), heart.intent().option().ability());
        assertEquals("rangi.voice.ambiguous", VoiceInterpreter.resolve("arrancar", options, true).error());
    }
    @Test void heldPieceOverridesGenericThrowButExplicitFamilyCanOverrideIt() {
        var options = VoiceOptions.catalog((1 << RangiAbility.values().length) - 1, true, false, false);
        var held = VoiceInterpreter.resolve("arremessar agora", options, true);
        assertTrue(held.accepted(), held.error()); assertEquals(VoiceInterpreter.Kind.UPROOT_FATE, held.intent().option().kind());
        var pocket = VoiceInterpreter.resolve("bolsa dimensional arremessar", options, true);
        assertTrue(pocket.accepted(), pocket.error()); assertEquals(RangiAbility.POCKET.ordinal(), pocket.intent().option().ability());
    }
    @Test void missingModeCannotFallBackToTheFamily() {
        var options = VoiceOptions.catalog((1 << RangiAbility.values().length) - 1, false, false, false);
        assertFalse(VoiceInterpreter.resolve("selecionar Litomancia modo o a", options, true).accepted());
        assertFalse(VoiceInterpreter.resolve("usar sombras modo", options, true).accepted());
    }
    @Test void uprootModeAndScopeAreOneCompatibleRequest() {
        var options = VoiceOptions.catalog((1 << RangiAbility.values().length) - 1, false, false, false);
        var r = VoiceInterpreter.resolve("usar braços para arrancar blocos do mesmo tipo", options, true);
        assertTrue(r.accepted(), r.error()); assertEquals(VoiceInterpreter.Kind.SCOPE, r.intent().option().kind());
        assertEquals(1, r.intent().option().value());
        var bare = VoiceInterpreter.resolve("arrancar blocos do mesmo tipo", options, true);
        assertTrue(bare.accepted(), bare.error()); assertEquals(VoiceInterpreter.Kind.SCOPE, bare.intent().option().kind());
    }
    @Test void fullSlamPhraseHasNoUnconsumedLocationWords() {
        var options = VoiceOptions.catalog((1 << RangiAbility.values().length) - 1, true, false, false);
        var r = VoiceInterpreter.resolve("cravar no chão", options, true);
        assertTrue(r.accepted(), r.error()); assertEquals(VoiceInterpreter.Kind.UPROOT_FATE, r.intent().option().kind());
    }
    @Test void familyNamesCanQualifyAnActiveOrderOrHeldObjectAction() {
        int mask = (1 << RangiAbility.values().length) - 1;
        var legion = VoiceInterpreter.resolve("legião defender", VoiceOptions.catalog(mask, false, false, true), true);
        assertTrue(legion.accepted(), legion.error()); assertEquals(VoiceInterpreter.Kind.ORDER, legion.intent().option().kind());
        var piece = VoiceInterpreter.resolve("sombras arrancar arremessar", VoiceOptions.catalog(mask, true, false, false), true);
        assertTrue(piece.accepted(), piece.error()); assertEquals(VoiceInterpreter.Kind.UPROOT_FATE, piece.intent().option().kind());
    }
    @Test void speechGrammarKeepsAccentsGuardsAndCustomShortcuts() {
        var options = VoiceOptions.catalog((1 << RangiAbility.values().length) - 1, true, true, true);
        var grammar = VoiceOptions.grammar(options, java.util.List.of("modo construtor"));
        assertTrue(grammar.phrases().contains("não"));
        assertTrue(grammar.phrases().contains("modo construtor"));
        assertTrue(grammar.lexicon().get("nao").contains("não"));
        assertTrue(new com.google.gson.Gson().toJson(grammar).getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 600000);
    }
    @Test void scopeCatalogFollowsTheActualEnum() {
        var options = VoiceOptions.catalog(1 << RangiAbility.ARMS.ordinal(), false, false, false);
        assertEquals(io.github.miguellopesdel.rangi.arms.Uproot.Scope.values().length,
                options.stream().filter(o -> o.kind() == VoiceInterpreter.Kind.SCOPE).count());
    }
    @Test void staleHeldStateDoesNotExposeCommandsAfterArmsAreRevoked() {
        var options = VoiceOptions.catalog(1 << RangiAbility.HEART.ordinal(), true, true, true);
        // (one's own inventory is no power of the arms: it stays)
        for (var o : options) assertTrue(o.kind() == VoiceInterpreter.Kind.ABILITY || o.kind() == VoiceInterpreter.Kind.USE
                || o.kind() == VoiceInterpreter.Kind.INVENTORY, o.label());
    }
    @Test void extractionAllowsPreparationButNotPrematureExecutionOrTransportControls() {
        for (int stage = 0; stage <= 11; stage++) {
            assertEquals(stage <= 3, io.github.miguellopesdel.rangi.arms.Uproot.canChooseFate(stage, false));
            assertEquals(stage == 3, io.github.miguellopesdel.rangi.arms.Uproot.canExecuteFate(stage, false));
            assertFalse(io.github.miguellopesdel.rangi.arms.Uproot.canChooseFate(stage, true));
        }
        var options = VoiceOptions.catalog(1 << RangiAbility.ARMS.ordinal(), true, false, false, false);
        assertTrue(VoiceInterpreter.resolve("modo arremessar", options, true).accepted());
        assertFalse(VoiceInterpreter.resolve("mais perto", options, true).accepted());
        assertFalse(VoiceInterpreter.resolve("estrutura inteira", options, true).accepted());
    }
    @Test void heldPieceEnablesFatesAndOutsideHoldRejectsThem() {
        int mask = 1 << RangiAbility.ARMS.ordinal();
        var held = VoiceInterpreter.resolve("arremessar agora", VoiceOptions.catalog(mask, true, false, false), true);
        assertTrue(held.accepted(), held.error()); assertEquals(VoiceInterpreter.Kind.UPROOT_FATE, held.intent().option().kind());
        assertFalse(VoiceInterpreter.resolve("arremessar", VoiceOptions.catalog(mask, false, false, false), true).accepted());
    }
    @Test void multipleHeldTargetsRequireAnExplicitKind() {
        var options = VoiceOptions.catalog(1 << RangiAbility.ARMS.ordinal(), true, true, false);
        assertEquals("rangi.voice.ambiguous", VoiceInterpreter.resolve("arremessar agora", options, true).error());
        var piece = VoiceInterpreter.resolve("arremessar blocos agora", options, true);
        assertTrue(piece.accepted(), piece.error()); assertEquals(VoiceInterpreter.Kind.UPROOT_FATE, piece.intent().option().kind());
        var mob = VoiceInterpreter.resolve("arremessar criatura agora", options, true);
        assertTrue(mob.accepted(), mob.error()); assertEquals(VoiceInterpreter.Kind.GRASP_FATE, mob.intent().option().kind());
    }
    @Test void everyModeAcceptsMultiplePhrasingsWithoutConfusingNegationInItsName() {
        var all = VoiceOptions.catalog((1 << RangiAbility.values().length) - 1, false, false, false);
        for (var o : all) if (o.kind() == VoiceInterpreter.Kind.ABILITY && o.value() >= 0) {
            var family = all.stream().filter(a -> a.kind() == VoiceInterpreter.Kind.ABILITY && a.ability() == o.ability() && a.value() < 0).findFirst().orElseThrow();
            String full = family.label() + " modo " + o.label();
            for (String phrase : java.util.List.of("selecionar " + full, "quero usar " + full,
                    "queria usar " + full, "troca para " + o.label() + " da habilidade " + family.label(), "preparar " + full, "usar " + full + " agora")) {
                var r = VoiceInterpreter.resolve(phrase, all, true);
                assertTrue(r.accepted(), phrase + ": " + r.error());
                assertEquals(o.ability(), r.intent().option().ability(), phrase);
                assertEquals(o.value(), r.intent().option().value(), phrase);
                assertEquals(phrase.endsWith(" agora"), r.intent().execute(), phrase);
            }
            assertFalse(VoiceInterpreter.resolve("não usar " + full + " agora", all, true).accepted(), full);
            assertFalse(VoiceInterpreter.resolve("se eu usar " + full, all, true).accepted(), full);
        }
    }
    @Test void allGrantedModesHaveNonFallbackNames() {
        for (RangiAbility a : RangiAbility.values()) {
            var options = VoiceOptions.catalog(1 << a.ordinal(), false, false, false);
            for (int m = 0; m < AbilityVariants.count(a); m++) {
                final int mode = m;
                var o = options.stream().filter(v -> v.kind() == VoiceInterpreter.Kind.ABILITY && v.ability() == a.ordinal() && v.value() == mode).findFirst().orElseThrow();
                assertFalse(o.label().startsWith("rangi."), a + ": " + o.label());
            }
        }
    }
}
