package io.github.miguellopesdel.rangi.voice;

import com.sun.net.httpserver.HttpServer;
import io.github.miguellopesdel.rangi.client.voice.LocalTranscriber;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class VoiceTransportTest {
    @Test void cancellingAnObsoleteRecognitionReleasesTheWorker() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var arrived = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var finished = new java.util.concurrent.CountDownLatch(1);
        server.createContext("/wait", e -> {
            arrived.countDown();
            try { release.await(2, java.util.concurrent.TimeUnit.SECONDS); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            finally { e.close(); }
        });
        var worker = java.util.concurrent.Executors.newSingleThreadExecutor(); server.start();
        try {
            var future = worker.submit(() -> {
                try { LocalTranscriber.transcribe(new byte[6400], "http://127.0.0.1:" + server.getAddress().getPort() + "/wait"); }
                catch (Exception expected) { }
                finally { finished.countDown(); }
            });
            assertTrue(arrived.await(2, java.util.concurrent.TimeUnit.SECONDS));
            future.cancel(true);
            assertTrue(finished.await(1, java.util.concurrent.TimeUnit.SECONDS), "Obsolete HTTP work must release the voice worker");
        } finally { release.countDown(); worker.shutdownNow(); server.stop(0); }
    }
    @Test void realHttpCarriesWaveAndRejectsOversizedResponses() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/transcribe", e -> {
            String request = new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] raw = (request.contains("\"audio\":\"UklGR") ? "{\"text\":\"usar sombras modo arrancar\"}" : "{}").getBytes(StandardCharsets.UTF_8);
            e.sendResponseHeaders(200, raw.length); e.getResponseBody().write(raw); e.close();
        });
        server.createContext("/large", e -> {
            byte[] raw = new byte[12000]; e.sendResponseHeaders(200, 0); e.getResponseBody().write(raw); e.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            assertEquals("usar sombras modo arrancar", LocalTranscriber.transcribe(new byte[6400], base + "/transcribe"));
            assertThrows(java.io.IOException.class, () -> LocalTranscriber.transcribe(new byte[6400], base + "/large"));
        } finally { server.stop(0); }
    }
}
