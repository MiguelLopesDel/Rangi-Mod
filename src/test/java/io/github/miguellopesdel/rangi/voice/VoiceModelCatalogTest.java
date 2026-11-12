package io.github.miguellopesdel.rangi.voice;
import io.github.miguellopesdel.rangi.client.voice.VoiceModels;
import org.junit.jupiter.api.Test;
import java.net.URI;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class VoiceModelCatalogTest {
    @Test void allMainMultilingualSizesAreAvailable() {
        var whisper = VoiceModels.ALL.stream().filter(m -> m.engine().equals("whisper")).map(VoiceModels.Model::id).toList();
        assertEquals(List.of("tiny", "base", "small", "medium", "large-v3", "turbo"), whisper);
    }
    @Test void sourcesUseThePublishedRuntimeFormat() {
        Set<String> identities = new HashSet<>();
        for (var model : VoiceModels.ALL) {
            assertTrue(identities.add(model.engine() + ":" + model.id()));
            var uri = URI.create(model.url()); assertEquals("https", uri.getScheme());
            assertTrue(Set.of("alphacephei.com", "huggingface.co").contains(uri.getHost()));
            assertFalse(model.id().endsWith(".en"));
        }
    }
}
