package io.github.miguellopesdel.rangi.mistress.mind;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AmayaPromptTest {
    private static final AmayaPrompt.Context NOW = new AmayaPrompt.Context("Alice",
            "defensive: you strike only what threatens them or you", "night", "rain", "overworld, plains",
            "lightly hurt", "one hostile creature", "Iron Sword", List.of("a creeper blew up near them"), "pt_br");

    @Test
    void everyFamilyCarriesTheSameSubstanceAndTheSituation() {
        for (Family family : List.of(Family.CLAUDE, Family.GEMINI, Family.OPENAI, Family.LOCAL)) {
            String p = AmayaPrompt.system(family, NOW, false);
            assertTrue(p.contains("Amaya"), family.name());
            assertTrue(p.contains("Alice"), family.name());
            assertTrue(p.contains("rain") && p.contains("Iron Sword") && p.contains("one hostile creature"), family.name());
            assertTrue(p.contains("language"), family + " keeps the player's language");
            assertFalse(p.contains("%s"), family + " has every placeholder filled");
        }
        assertTrue(AmayaPrompt.system(Family.CLAUDE, NOW, false).contains("a creeper blew up near them"));
    }

    @Test
    void eachFamilyGetsItsOwnForm() {
        assertTrue(AmayaPrompt.system(Family.CLAUDE, NOW, false).contains("<identity>"));
        String gemini = AmayaPrompt.system(Family.GEMINI, NOW, false);
        assertTrue(gemini.startsWith("# You are Amaya") && gemini.strip().endsWith("unless the situation says so."));
        assertTrue(AmayaPrompt.system(Family.OPENAI, NOW, false).startsWith("Priorities, in order:"));
        String local = AmayaPrompt.system(Family.LOCAL, NOW, false);
        assertTrue(local.contains("Examples:") && local.length() < AmayaPrompt.system(Family.CLAUDE, NOW, false).length());
    }

    @Test
    void behindAnAgentHarnessSheIsToldSheIsNotACodingAssistant() {
        assertTrue(AmayaPrompt.system(Family.GEMINI, NOW, true).startsWith(AmayaPrompt.AGY_FRAME));
        assertFalse(AmayaPrompt.system(Family.GEMINI, NOW, false).contains("coding assistant"));
    }
}
