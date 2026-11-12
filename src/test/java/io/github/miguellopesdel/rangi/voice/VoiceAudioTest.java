package io.github.miguellopesdel.rangi.voice;

import io.github.miguellopesdel.rangi.client.voice.*;
import io.github.miguellopesdel.rangi.network.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import java.nio.*;
import static org.junit.jupiter.api.Assertions.*;

class VoiceAudioTest {
    @Test void loopbackOnlyWithoutRedirectDestinations() {
        assertDoesNotThrow(() -> LocalTranscriber.endpoint("http://127.0.0.1:17863/transcribe"));
        for (String address : new String[]{"https://example.com", "http://example.com", "http://127.0.0.1.example.com", "file:///tmp/audio", "http://user@localhost:80/", "http://localhost/?target=other"})
            assertThrows(IllegalArgumentException.class, () -> LocalTranscriber.endpoint(address));
    }
    @Test void waveHeaderAndSamplesAreValid() throws Exception {
        byte[] pcm = new byte[6400]; pcm[0] = 12;
        byte[] wav = LocalTranscriber.wave(pcm);
        var b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(6444, wav.length); assertEquals(6436, b.getInt(4));
        assertEquals(16000, b.getInt(24)); assertEquals(16, b.getShort(34)); assertEquals(6400, b.getInt(40));
        assertEquals(12, wav[44]);
    }
    @Test void silenceAndSignedAmplitude() {
        assertEquals(0, MicrophoneCapture.rms(new byte[3200]));
        assertEquals(0.5, MicrophoneCapture.rms(new byte[]{0, 64, 0, -64}), 1e-8);
    }
    @Test void commandAndResultPacketsRoundTrip() {
        FriendlyByteBuf b = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var p = new VoiceCommandPacket(1, 73, "usar sombras modo arrancar", false); p.encode(b);
            assertEquals(p, VoiceCommandPacket.decode(b)); b.clear();
            var reply = new VoiceResultPacket(73, "rangi.voice.applied", "estrutura", 2); reply.encode(b);
            assertEquals(reply, VoiceResultPacket.decode(b));
        } finally { b.release(); }
    }
}
