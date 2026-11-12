package io.github.miguellopesdel.rangi.client.voice;

import javax.sound.sampled.TargetDataLine;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MicrophoneReleaseTest {
    @Test void releaseRetainsTheRealAudioTailAndClosesTheDevice() throws Exception {
        var time = new AtomicLong();
        var closed = new AtomicBoolean();
        TargetDataLine input = (TargetDataLine)Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{TargetDataLine.class}, (proxy, method, args) -> {
            if (method.getName().equals("read")) {
                byte[] target = (byte[])args[0];
                java.util.Arrays.fill(target, (byte)1);
                time.addAndGet(20_000_000L);
                return (int)args[2];
            }
            if (method.getName().equals("close")) closed.set(true);
            return null;
        });
        byte[] pcm = new MicrophoneCapture().capture(input, () -> time.get() < 200_000_000L, () -> {}, time::get);
        assertEquals(380 * 32, pcm.length, "200 ms of speech plus 180 ms captured after release");
        assertEquals(1, pcm[pcm.length - 1], "Tail must contain real microphone samples");
        assertTrue(closed.get());
    }
    @Test void aKeyReleasedBeforeOpeningDoesNotStartRecording() throws Exception {
        var closed = new AtomicBoolean();
        TargetDataLine input = (TargetDataLine)Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{TargetDataLine.class}, (proxy, method, args) -> {
            if (method.getName().equals("close")) closed.set(true);
            else fail("Released key must not open input: " + method.getName());
            return null;
        });
        assertEquals(0, new MicrophoneCapture().capture(input, () -> false, () -> fail("not ready"), () -> 0).length);
        assertTrue(closed.get());
    }
}
