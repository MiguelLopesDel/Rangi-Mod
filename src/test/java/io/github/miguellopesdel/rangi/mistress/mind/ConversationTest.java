package io.github.miguellopesdel.rangi.mistress.mind;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConversationTest {
    @Test
    void sheListensWhenNamedAndThenForAWhileWithoutIt() {
        Conversation talk = new Conversation();
        assertFalse(talk.addressed("que dia bonito", 0));
        assertTrue(talk.addressed("Ei, AMÁYA, tudo bem?", 0));
        talk.hear("Ei Amaya", 0);
        assertTrue(talk.addressed("e você?", Conversation.ENGAGED));
        assertFalse(talk.addressed("e você?", Conversation.ENGAGED + 1));
        assertFalse(new Conversation().addressed("amayana", 0), "only her name as a word");
    }

    @Test
    void oneQuestionAtATimeAndWhatIsHeardMeanwhileIsAnsweredNext() {
        Conversation talk = new Conversation();
        talk.hear("amaya, oi", 0);
        assertTrue(talk.ask(0));
        talk.hear("e aí?", 5);
        assertFalse(talk.ask(10), "one in flight");
        talk.answered("Hm.", 20);
        assertTrue(talk.due());
        assertFalse(talk.ask(20), "too soon after the last");
        assertTrue(talk.ask(Conversation.GAP));
        assertFalse(talk.due());
    }

    @Test
    void agyOnlyAppendsNewInputAndKeepsMessagesHeardWhileWaiting() {
        Conversation talk = new Conversation();
        talk.hear("#1 Dev: espera", 0);
        assertTrue(talk.ask(0));
        assertEquals(List.of(new Provider.Line(Provider.Role.USER, "#1 Dev: espera")), talk.newAgyInput());

        talk.hear("#2 Dev: a cama", 5);
        talk.answered("#3 Amaya: Onde?", 10);
        assertTrue(talk.ask(Conversation.GAP));
        assertEquals(List.of(new Provider.Line(Provider.Role.USER, "#2 Dev: a cama")), talk.newAgyInput());
        assertTrue(talk.newAgyInput().isEmpty());
    }

    @Test
    void historyKeepsTheLatestLinesAndAlwaysStartsWithThePlayer() {
        Conversation talk = new Conversation();
        for (int i = 0; i < 20; i++) {
            talk.hear("p" + i, i * 100L);
            talk.ask(i * 100L);
            talk.answered("a" + i, i * 100L + 1);
        }
        List<Provider.Line> history = talk.history();
        assertTrue(history.size() <= Conversation.KEPT);
        assertEquals(Provider.Role.USER, history.get(0).role());
        assertEquals("a19", history.get(history.size() - 1).text());
    }

    @Test
    void aFailedAnswerAddsNothing() {
        Conversation talk = new Conversation();
        talk.hear("amaya?", 0);
        talk.ask(0);
        talk.answered(null, 1);
        assertEquals(1, talk.history().size());
        assertFalse(talk.waiting());
    }

    @Test
    void speechIsCleanedForChat() {
        assertEquals("Não.", Conversation.speech("Amaya: \"Não.\""));
        assertEquals("Hm. Talvez.", Conversation.speech("*cruza os braços* Hm.\n\nTalvez."));
        assertEquals("Fique.", Conversation.speech("<Amaya> Fique."));
        assertNull(Conversation.speech("  *suspira*  "));
        String longer = Conversation.speech(("Uma frase comprida o bastante. ").repeat(40));
        assertTrue(longer.length() <= Conversation.SPOKEN && longer.endsWith("."));
    }
}
