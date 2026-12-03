package io.github.miguellopesdel.rangi.mistress.mind;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SightTest {
    @Test
    void bearingTellsDistanceMovementAndGaze() {
        assertEquals("right beside you (2 blocks), coming towards you, looking straight at you, crouching",
                Sight.describe(2, 9, .99, List.of("crouching")));
        assertEquals("far from you (20 blocks), moving away from you, with their back to you",
                Sight.describe(20, 12, -.9, List.of()));
        assertEquals("a little way off (8 blocks)", Sight.describe(8, 8.5, .2, List.of()));
    }

    @Test
    void repeatedDeedsAreCounted() {
        Map<String, Integer> done = new LinkedHashMap<>();
        done.put("The player broke Stone", 5);
        done.put("The player ate Bread", 1);
        assertEquals(List.of("The player broke Stone (x5)", "The player ate Bread"), Sight.lines(done));
    }

    @Test
    void timeAgoReadsLikeSpeech() {
        assertEquals("just now", Senses.ago(600));
        assertEquals("5 min ago", Senses.ago(6000));
        assertEquals("2 h ago", Senses.ago(2 * 72000));
        assertEquals("3 days ago", Senses.ago(3 * 24 * 72000));
    }
}
