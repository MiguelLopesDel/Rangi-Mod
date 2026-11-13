package io.github.miguellopesdel.rangi.client.voice;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.client.*;
import io.github.miguellopesdel.rangi.network.*;
import io.github.miguellopesdel.rangi.voice.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent;
import org.lwjgl.glfw.GLFW;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.concurrent.*;

/** Audio and inference never run on the render or server tick thread. */
public final class ClientVoice {
    public static final KeyMapping TALK = new KeyMapping("key.rangi.voice", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, "key.categories.rangi");
    public static final KeyMapping SETTINGS = new KeyMapping("key.rangi.voice_settings", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, "key.categories.rangi");
    public static final KeyMapping CONFIRM = new KeyMapping("key.rangi.voice_confirm", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Y, "key.categories.rangi");
    private static Pending pending;
    private record Pending(long id, String text, Context context, long deadline) { }
    private static final ExecutorService WORKER = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new SynchronousQueue<>(), r -> { Thread t = new Thread(r, "rangi-voice"); t.setDaemon(true); return t; });
    private static final MicrophoneCapture MICROPHONE = new MicrophoneCapture();
    /**
     * Endless listening: a microphone of its own, kept open, whose stretches of speech wait here to be heard one
     * after another (the oldest dropped if they pile up); what is not a command in them is let go in silence.
     */
    private static final java.util.concurrent.LinkedBlockingDeque<byte[]> HEARD = new java.util.concurrent.LinkedBlockingDeque<>(3);
    private static volatile MicrophoneCapture ear;
    private static volatile int listenEpoch;
    private static volatile boolean listening;
    private static String listenKey = "";
    /** Whether the recording being heard now came from endless listening. */
    private static boolean segment;
    private static final java.util.Set<String> QUIET = java.util.Set.of("rangi.voice.too_short", "rangi.voice.input_silent",
            "rangi.voice.unrecognized_audio", "rangi.voice.incomplete", "rangi.voice.uncovered");
    private static VoiceSettings settings;
    private static Future<?> task;
    private static volatile boolean held;
    private static boolean busy, wasDown, testing;
    private static volatile long generation;
    private static long started, noticeUntil;
    private static Context context;
    private static Component notice = Component.empty();
    private static String lastTranscript = "";
    public static String lastTranscript() { return lastTranscript; }
    private static Component pendingOrder = Component.empty();
    private static boolean orderSelected;
    private record Context(Object player, Object level, int selected, int mode, int grants, Object piece, boolean uproot, boolean grasp) {
        /**
         * Whether a command heard in this context still means the same in that one: the same player in the same
         * world, holding (or not) the same things. What changes by itself while one speaks (a held piece coming
         * ready to be told what to do, the technique chosen meanwhile) does not make it stale.
         */
        boolean same(Context other) {
            return other != null && player == other.player && level == other.level && grants == other.grants
                    && piece == other.piece && grasp == other.grasp;
        }
    }
    public static VoiceSettings settings() { if (settings == null) settings = VoiceSettings.load(); return settings; }
    public static Component status() {
        return busy && held ? Component.translatable("rangi.voice.input_level", notice, Math.min(100, (int)(MICROPHONE.level() * 1000))) : notice;
    }
    public static boolean busy() { return busy; }
    public static boolean listening() { return listening; }
    /** What endless listening was started with: if any of it changes, it starts again with the new. */
    private static String listenKey() {
        var s = settings();
        return s.enabled + "|" + s.configured + "|" + s.microphone + "|" + s.silenceRms + "|" + s.pauseMs;
    }
    public static void toggleListening() { if (listening) stopListening("user"); else startListening(); }
    private static void startListening() {
        var s = settings();
        if (!s.enabled) return;
        if (!s.configured) { show("rangi.voice.not_configured", SETTINGS.getTranslatedKeyMessage()); return; }
        if (busy && !segment) cancel("listening_started");
        HEARD.clear();
        listening = true;
        listenKey = listenKey();
        int epoch = ++listenEpoch;
        MicrophoneCapture mine = new MicrophoneCapture();
        ear = mine;
        String device = s.microphone;
        double silence = Math.max(0.001, Math.min(0.2, s.silenceRms));
        int pause = s.pauseMs;
        VoiceDiagnostics.event("client", generation, "listening_started", "pauseMs", pause, "silenceThreshold", silence);
        Thread t = new Thread(() -> {
            try {
                mine.listen(device, () -> listening && listenEpoch == epoch, new SpeechSegmenter(silence, pause), pcm -> {
                    while (!HEARD.offerLast(pcm)) HEARD.pollFirst();
                });
            } catch (Exception e) {
                VoiceDiagnostics.exception("client", generation, "listening", e);
                Rangi.LOGGER.warn("Endless voice listening stopped", e);
                Minecraft.getInstance().execute(() -> {
                    if (listening && listenEpoch == epoch) { listening = false; show("rangi.voice.microphone_error"); }
                });
            }
        }, "rangi-voice-listen");
        t.setDaemon(true);
        t.start();
        show("rangi.voice.listening_on", TALK.getTranslatedKeyMessage());
    }
    private static void stopListening(String reason) {
        if (!listening) return;
        listening = false;
        listenEpoch++;
        MicrophoneCapture mine = ear;
        if (mine != null) mine.stop();
        ear = null;
        HEARD.clear();
        VoiceDiagnostics.event("client", generation, "listening_stopped", "reason", reason);
        show("rangi.voice.listening_off");
    }
    private static Context context(Minecraft mc) {
        return new Context(mc.player, mc.level, ClientAbilityState.selected().ordinal(), ClientAbilityState.mode(ClientAbilityState.selected()),
                ClientAbilityState.grantedMask(), ClientUproot.voiceContext(), ClientUproot.voiceSelectable(), ClientGrasp.ownHolding());
    }
    private static void show(String key, Object... args) { notice = Component.translatable(key, args); noticeUntil = System.nanoTime() + 6_000_000_000L; }
    public static void cancel() { cancel("user_or_settings"); }
    private static void cancel(String reason) {
        if (pending != null) {
            VoiceDiagnostics.event("client", pending.id(), "cancelled", "reason", reason, "pendingSelection", true);
            sendCancel(pending.id()); pending = null; show("rangi.voice.cancelled");
        }
        if (!busy) return;
        long old = generation++;
        VoiceDiagnostics.event("client", old, "cancelled", "reason", reason);
        held = false; MICROPHONE.stop();
        if (task != null) task.cancel(true);
        busy = false; context = null;
        if (!testing && Minecraft.getInstance().getConnection() != null)
            RangiNetwork.CHANNEL.sendToServer(new VoiceCommandPacket(VoiceCommandPacket.CANCEL, old, "", false));
        show("rangi.voice.cancelled");
    }
    public static void test() { if (busy) held = false; else start(true); }
    private static void start(boolean demo) { start(demo, null); }
    /** heard: a stretch already caught by endless listening (null: record while the key is held). */
    private static void start(boolean demo, byte[] heard) {
        Minecraft mc = Minecraft.getInstance();
        if (busy || !settings().enabled) return;
        if (!settings().configured) { show("rangi.voice.not_configured", SETTINGS.getTranslatedKeyMessage()); return; }
        if (pending != null) cancel("new_recording");
        try { LocalTranscriber.endpoint(settings().endpoint); }
        catch (RuntimeException e) { VoiceDiagnostics.exception("client", generation, "endpoint", e); show("rangi.voice.endpoint_error"); return; }
        busy = true; held = heard == null; segment = heard != null; boolean fromEar = segment; testing = demo; lastTranscript = ""; long id = ++generation;
        started = System.nanoTime(); context = context(mc); Context captured = context;
        boolean execute = settings().allowExecution; String address = settings().endpoint, device = settings().microphone;
        boolean legion = ClientLegion.ownActive();
        boolean ready = ClientUproot.ownHolding();
        VoiceSettings capturedSettings = settings();
        double silence = Math.max(0.001, Math.min(0.2, settings().silenceRms));
        VoiceDiagnostics.event("client", id, "recording_started", "test", demo,
                "configuredEngine", capturedSettings.engine, "configuredModel", capturedSettings.model, "configuredDevice", capturedSettings.device,
                "allowExecution", execute, "executeOnSpeech", capturedSettings.executeOnSpeech,
                "selectedAbility", captured.selected, "selectedVariant", captured.mode, "grants", captured.grants,
                "uproot", captured.uproot, "pieceReady", ready, "grasp", captured.grasp, "legion", legion);
        if (!demo) RangiNetwork.CHANNEL.sendToServer(new VoiceCommandPacket(VoiceCommandPacket.BEGIN, id, "", execute));
        if (!fromEar) show("rangi.voice.preparing");
        try { task = WORKER.submit(() -> {
            boolean capturedAudio = false;
            try {
                byte[] pcm = heard != null ? heard : MICROPHONE.record(device, () -> held && generation == id,
                        () -> mc.execute(() -> { if (generation == id) show("rangi.voice.listening"); }));
                VoiceDiagnostics.event("client", id, "audio_captured", "durationMs", pcm.length / 32,
                        "rms", MicrophoneCapture.rms(pcm), "silenceThreshold", silence);
                if (generation != id) { VoiceDiagnostics.event("client", id, "discarded", "reason", "generation_changed_after_capture"); return; }
                capturedAudio = true;
                if (pcm.length < 6400) {
                    mc.execute(() -> finishError(id, "rangi.voice.too_short")); return;
                }
                if (!MicrophoneCapture.hasSignal(pcm, silence)) {
                    Rangi.LOGGER.info("Voice input below threshold: durationMs={}, rms={}, threshold={}", pcm.length / 32, MicrophoneCapture.rms(pcm), silence);
                    mc.execute(() -> finishError(id, "rangi.voice.input_silent")); return;
                }
                mc.execute(() -> { if (generation == id) show("rangi.voice.processing"); });
                long inferenceAt = System.nanoTime();
                var options = VoiceOptions.catalog(captured.grants, captured.uproot, ready, captured.grasp, legion);
                String vocabulary = VoiceOptions.vocabulary(options, captured.selected);
                var grammar = VoiceOptions.grammar(options, capturedSettings.aliases.keySet());
                // both together (hybrid): what the open recognizer heard decides; the command-only one, which
                // always finds some command in what it hears, is taken only where the open one heard something
                // that sounds like it (see VoiceInterpreter.ALIKE)
                boolean hybrid = "hybrid".equals(capturedSettings.engine);
                var transcript = LocalTranscriber.recognize(pcm, address, vocabulary, grammar, hybrid ? "whisper" : null);
                traceRecognition(id, "primary", transcript, options, execute, capturedSettings);
                if (hybrid && !transcript.blocked() && generation == id
                        && !VoiceInterpreter.resolve(capturedSettings.expand(transcript.text()), options, execute).accepted()) {
                    var closed = LocalTranscriber.recognize(pcm, address, vocabulary, grammar, "vosk");
                    traceRecognition(id, "hybrid_candidate", closed, options, execute, capturedSettings);
                    if (!closed.blocked() && VoiceInterpreter.resolve(capturedSettings.expand(closed.text()), options, execute).accepted()
                            && VoiceInterpreter.soundsAlike(transcript.text(), closed.text()) >= VoiceInterpreter.ALIKE) transcript = closed;
                    VoiceDiagnostics.event("client", id, "hybrid_choice", "adoptedCandidate", transcript == closed);
                }
                if (transcript.blocked()) {
                    String reason = transcript.blockedReason();
                    Rangi.LOGGER.info("Voice recognition rejected audio: reason={}, durationMs={}", reason, pcm.length / 32);
                    String key = switch (reason) {
                        case "no-speech" -> "rangi.voice.input_silent";
                        case "uncovered-prefix" -> "rangi.voice.incomplete";
                        case "uncovered-speech" -> "rangi.voice.uncovered";
                        default -> "rangi.voice.unrecognized_audio";
                    };
                    mc.execute(() -> finishError(id, key)); return;
                }
                var preview = VoiceInterpreter.resolve(capturedSettings.expand(transcript.text()), options, execute);
                if (generation == id && transcript.fallback() && !preview.accepted() &&
                        (preview.error().equals("rangi.voice.unknown") || preview.error().equals("rangi.voice.silence"))) {
                    transcript = LocalTranscriber.recognize(pcm, address, vocabulary, grammar, "whisper");
                    traceRecognition(id, "fallback", transcript, options, execute, capturedSettings);
                }
                if (transcript.blocked()) {
                    String reason = transcript.blockedReason();
                    Rangi.LOGGER.info("Voice recognition rejected audio: reason={}, durationMs={}", reason, pcm.length / 32);
                    String key = switch (reason) {
                        case "no-speech" -> "rangi.voice.input_silent";
                        case "uncovered-prefix" -> "rangi.voice.incomplete";
                        case "uncovered-speech" -> "rangi.voice.uncovered";
                        default -> "rangi.voice.unrecognized_audio";
                    };
                    mc.execute(() -> finishError(id, key)); return;
                }
                String raw = transcript.text();
                if (raw.isBlank()) {
                    Rangi.LOGGER.info("Voice recognition returned no words; engine={}, durationMs={}, rms={}", transcript.engine(), pcm.length / 32, MicrophoneCapture.rms(pcm));
                    mc.execute(() -> finishError(id, "rangi.voice.unrecognized_audio")); return;
                }
                var finalIntent = VoiceInterpreter.resolve(capturedSettings.expand(raw), options, execute);
                VoiceDiagnostics.interpretation("client", id, "final_preview", capturedSettings.expand(raw), finalIntent);
                var review = VoiceInterpreter.review(finalIntent, !transcript.coverageWarning().isEmpty());
                VoiceDiagnostics.event("client", id, "review", "decision", review.name(), "coverageWarning", transcript.coverageWarning());
                long elapsed = (System.nanoTime() - inferenceAt) / 1_000_000;
                mc.execute(() -> {
                    if (generation != id) { VoiceDiagnostics.event("client", id, "discarded", "reason", "generation_changed_before_delivery"); return; }
                    busy = false; held = false; context = null; lastTranscript = raw;
                    // (endless listening hears everything said: what is no command is let go in silence)
                    if (fromEar && !finalIntent.accepted()) {
                        VoiceDiagnostics.event("client", id, "ignored", "reason", finalIntent.error(), "text", raw);
                        sendCancel(id); return;
                    }
                    if (review == VoiceInterpreter.Review.REJECT && !demo) {
                        VoiceDiagnostics.event("client", id, "rejected", "reason", "rangi.voice.execution_unclear", "text", raw);
                        show("rangi.voice.execution_unclear", raw); sendCancel(id); return;
                    }
                    if (!demo && (!captured.same(context(mc)) || mc.screen != null || System.nanoTime() - started > 12_000_000_000L)) {
                        VoiceDiagnostics.event("client", id, "rejected", "reason", "rangi.voice.stale",
                                "contextChanged", !captured.same(context(mc)), "screenOpen", mc.screen != null,
                                "elapsedMs", (System.nanoTime() - started) / 1_000_000);
                        show("rangi.voice.stale"); sendCancel(id); return;
                    }
                    String text = settings().expand(raw);
                    if (text.length() > 256) { VoiceDiagnostics.event("client", id, "rejected", "reason", "expanded_text_too_long"); show("rangi.voice.unknown"); sendCancel(id); return; }
                    // one's own inventory: opened here, nothing told to the server
                    boolean bag = (ClientAbilityState.grantedMask() & (1 << io.github.miguellopesdel.rangi.ability.RangiAbility.POCKET.ordinal())) != 0;
                    if (!demo && !bag && finalIntent.accepted() && finalIntent.intent().option().kind() == VoiceInterpreter.Kind.INVENTORY) {
                        sendCancel(id);
                        show("rangi.voice.heard", raw);
                        mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                        VoiceDiagnostics.event("client", id, "local_result", "action", "INVENTORY", "outcome", "opened");
                        return;
                    }
                    // carried out as it is said, if so set (as though "agora" had been said)
                    if (execute && capturedSettings.executeOnSpeech && !VoiceInterpreter.contains(VoiceInterpreter.normalize(text), "agora"))
                        text = text + " agora";
                    if (review == VoiceInterpreter.Review.CONFIRM && !demo) {
                        pending = new Pending(id, text, captured, started + 12_000_000_000L);
                        VoiceDiagnostics.event("client", id, "confirmation_requested", "text", text, "choice", finalIntent.intent().option().label());
                        show("rangi.voice.confirm", raw, finalIntent.intent().option().label(), CONFIRM.getTranslatedKeyMessage());
                        return;
                    }
                    if (demo) {
                        var parsed = VoiceInterpreter.resolve(text, VoiceOptions.catalog(ClientAbilityState.grantedMask(),
                                captured.uproot, ClientUproot.ownHolding(), captured.grasp, ClientLegion.ownActive()), execute);
                        VoiceDiagnostics.interpretation("client", id, "test_result", text, parsed);
                        String understood = parsed.accepted() ? parsed.intent().option().label() : Component.translatable(parsed.error()).getString();
                        show("rangi.voice.test_result", raw, understood, elapsed);
                    } else {
                        show("rangi.voice.heard", raw);
                        VoiceDiagnostics.event("client", id, "submitted", "text", text, "allowExecution", execute, "elapsedMs", elapsed);
                        RangiNetwork.CHANNEL.sendToServer(new VoiceCommandPacket(VoiceCommandPacket.FINISH, id, text, execute));
                    }
                });
            } catch (MicrophoneCapture.RecordingLimitException e) { VoiceDiagnostics.exception("client", id, "capture_limit", e); mc.execute(() -> finishError(id, "rangi.voice.too_long")); }
            catch (Exception e) {
                VoiceDiagnostics.exception("client", id, capturedAudio ? "recognition" : "microphone", e);
                if (generation != id || Thread.currentThread().isInterrupted()) return;
                String key;
                if (!capturedAudio) key = "rangi.voice.microphone_error";
                else if (e instanceof java.net.ConnectException) key = "rangi.voice.service_offline";
                else if (e instanceof java.net.http.HttpTimeoutException) key = "rangi.voice.service_timeout";
                else key = "rangi.voice.recognizer_error";
                Rangi.LOGGER.warn("Voice operation failed during {}", capturedAudio ? "recognition" : "microphone capture", e);
                mc.execute(() -> finishError(id, key));
            }
        }); } catch (RejectedExecutionException e) { VoiceDiagnostics.exception("client", id, "worker", e); finishError(id, "rangi.voice.processing"); }
    }
    private static void traceRecognition(long id, String stage, LocalTranscriber.Transcription speech,
            java.util.List<VoiceInterpreter.Option> options, boolean execute, VoiceSettings captured) {
        if (!VoiceDiagnostics.enabled()) return;
        VoiceDiagnostics.event("client", id, "transcription", "stage", stage, "rawText", speech.rawText(), "text", speech.text(),
                "engine", speech.engine(), "model", speech.model(), "device", speech.device(), "inferenceMs", speech.inferenceMs(),
                "configuredEngine", captured.engine, "configuredModel", captured.model,
                "blockedReason", speech.blockedReason(), "coverageWarning", speech.coverageWarning(),
                "recognizerDiagnostics", com.google.gson.JsonParser.parseString(speech.diagnostics()));
        VoiceDiagnostics.interpretation("client", id, stage, captured.expand(speech.text()),
                VoiceInterpreter.resolve(captured.expand(speech.text()), options, execute));
    }
    private static void sendCancel(long id) {
        if (!testing && Minecraft.getInstance().getConnection() != null)
            RangiNetwork.CHANNEL.sendToServer(new VoiceCommandPacket(VoiceCommandPacket.CANCEL, id, "", false));
    }
    private static void finishError(long id, String key) {
        VoiceDiagnostics.event("client", id, "error", "reason", key, "currentRecording", generation == id);
        if (generation != id) return;
        busy = false; held = false; context = null;
        if (!(segment && QUIET.contains(key))) show(key);
        sendCancel(id);
    }
    public static void result(VoiceResultPacket packet) {
        VoiceDiagnostics.event("client", packet.recording(), "server_response", "outcome", packet.key(), "detail", packet.detail(),
                "currentRecording", packet.recording() == generation);
        if (packet.recording() != generation) return;
        if (packet.scope() >= 0 && packet.scope() < io.github.miguellopesdel.rangi.arms.Uproot.Scope.values().length) ClientUproot.voiceScope(packet.scope());
        show(packet.key(), packet.detail(), RangiKeys.USE_ABILITY.getTranslatedKeyMessage());
        orderSelected = packet.key().equals("rangi.voice.order_selected") || packet.key().equals("rangi.voice.order_prepared");
        if (orderSelected) pendingOrder = notice;
        if (packet.key().equals("rangi.voice.help") && Minecraft.getInstance().player != null)
            Minecraft.getInstance().player.displayClientMessage(notice, false);
    }
    @Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class ModBus {
        @SubscribeEvent public static void setup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent e) {
            VoiceSettings initial = settings();
            VoiceDiagnostics.event("client", 0, "session_started", "configuredEngine", initial.engine, "configuredModel", initial.model);
            Thread startup = new Thread(() -> VoiceService.start(initial), "rangi-voice-startup");
            startup.setDaemon(true);
            startup.start();
        }
        @SubscribeEvent public static void keys(net.minecraftforge.client.event.RegisterKeyMappingsEvent e) { e.register(TALK); e.register(SETTINGS); e.register(CONFIRM); }
        @SubscribeEvent public static void overlay(net.minecraftforge.client.event.RegisterGuiOverlaysEvent e) {
            e.registerAboveAll("rangi_voice", (gui, g, partial, w, h) -> {
                boolean quiet = !busy && pending == null && !orderSelected && System.nanoTime() >= noticeUntil;
                MicrophoneCapture mine = ear;
                if (listening && quiet)
                    g.drawCenteredString(Minecraft.getInstance().font, Component.translatable("rangi.voice.listening_hud",
                            Math.min(100, (int) ((mine == null ? 0 : mine.level()) * 1000)), TALK.getTranslatedKeyMessage()), w / 2, h - 76, 0xB89BE0);
                else if (!quiet)
                    g.drawCenteredString(Minecraft.getInstance().font, !busy && pending == null && orderSelected ? pendingOrder : status(), w / 2, h - 76, 0xD9BAFF);
            });
        }
    }
    @Mod.EventBusSubscriber(modid = Rangi.MOD_ID, value = Dist.CLIENT)
    public static final class ForgeBus {
        @SubscribeEvent public static void key(net.minecraftforge.client.event.InputEvent.Key e) {
            if (e.getAction() != GLFW.GLFW_PRESS) return;
            if (RangiKeys.USE_ABILITY.matches(e.getKey(), e.getScanCode()) || RangiKeys.CYCLE_MODE.matches(e.getKey(), e.getScanCode()) || RangiKeys.ABILITY_WHEEL.matches(e.getKey(), e.getScanCode())) orderSelected = false;
            if ((!busy && pending == null) || testing) return;
            for (KeyMapping key : new KeyMapping[]{RangiKeys.ABILITY_WHEEL, RangiKeys.CYCLE_MODE, RangiKeys.USE_ABILITY, RangiKeys.FIRE_COSMIC_EYE})
                if (key.matches(e.getKey(), e.getScanCode())) { cancel("manual_ability_key"); break; }
        }
        @SubscribeEvent public static void scroll(net.minecraftforge.client.event.InputEvent.MouseScrollingEvent e) {
            if ((busy || pending != null) && !testing && e.getScrollDelta() != 0) cancel("manual_scroll");
        }
        @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e) {
            if (e.phase != TickEvent.Phase.END) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null) { cancel("left_world"); stopListening("left_world"); context = null; orderSelected = false; }
            if (orderSelected && (mc.player == null || ClientAbilityState.selected() != io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS
                    || ClientAbilityState.mode(io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS) != io.github.miguellopesdel.rangi.arms.ManifestArms.LEGION)) orderSelected = false;
            if (pending != null && (mc.player == null || mc.level == null || mc.screen != null
                    || !pending.context().same(context(mc)) || System.nanoTime() >= pending.deadline())) cancel(System.nanoTime() >= pending.deadline() ? "confirmation_expired" : "confirmation_context_changed");
            while (CONFIRM.consumeClick()) {
                if (pending != null && !busy && mc.screen == null) {
                    Pending confirmed = pending; pending = null;
                    VoiceDiagnostics.event("client", confirmed.id(), "confirmation_accepted", "text", confirmed.text());
                    show("rangi.voice.heard", confirmed.text());
                    RangiNetwork.CHANNEL.sendToServer(new VoiceCommandPacket(VoiceCommandPacket.FINISH, confirmed.id(), confirmed.text(), false));
                }
            }
            while (SETTINGS.consumeClick()) if (mc.screen == null && mc.player != null) { cancel("settings_opened"); mc.setScreen(new VoiceScreen()); }
            boolean down = TALK.isDown();
            while (TALK.consumeClick()) { }
            if (busy && !testing && (mc.player == null || mc.level == null || mc.screen != null || !context.same(context(mc))
                    || RangiKeys.ABILITY_WHEEL.isDown() || RangiKeys.CYCLE_MODE.isDown() || RangiKeys.USE_ABILITY.isDown() || RangiKeys.FIRE_COSMIC_EYE.isDown())) cancel("recording_context_changed");
            if (busy && System.nanoTime() - started > 12_000_000_000L) cancel("recording_timeout");
            if (!down && wasDown && !testing) held = false;
            if (down && !wasDown && mc.screen == null) {
                boolean toggle = net.minecraft.client.gui.screens.Screen.hasShiftDown() || "toggle".equals(settings().talkMode);
                // (while listening, the key alone stops it, whatever it is set to)
                if (listening) stopListening("user");
                else if (toggle && mc.player != null && ClientAbilityState.hasPower()) startListening();
                else if (!toggle && mc.player != null && mc.player.isAlive() && ClientAbilityState.hasPower()) start(false);
            }
            wasDown = down;
            if (listening) {
                if (!settings().enabled || !settings().configured) stopListening("disabled");
                else if (!listenKey.equals(listenKey())) { stopListening("settings_changed"); startListening(); }
                else if (mc.player == null || !mc.player.isAlive() || mc.screen != null) HEARD.clear();
                else if (!busy) {
                    byte[] pcm = HEARD.pollFirst();
                    if (pcm != null && ClientAbilityState.hasPower()) start(false, pcm);
                }
            }
        }
    }
    private ClientVoice() { }
}
