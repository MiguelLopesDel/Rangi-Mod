package io.github.miguellopesdel.rangi.client.voice;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.List;

/** Setup and a recording test that never sends an ability command. */
public final class VoiceScreen extends Screen {
    private EditBox endpoint;
    private List<String> devices = List.of("");
    public VoiceScreen() { super(Component.translatable("rangi.voice.settings")); }
    private static Component text(String key, Object... args) { return Component.translatable(key, args); }
    @Override protected void init() {
        var s = ClientVoice.settings();
        try { devices = MicrophoneCapture.devices(); } catch (RuntimeException ignored) { }
        int x = width / 2 - 150, y = 32;
        addRenderableWidget(Button.builder(text("rangi.voice.enabled", s.enabled), b -> {
            ClientVoice.cancel(); s.enabled = !s.enabled; s.save(); b.setMessage(text("rangi.voice.enabled", s.enabled));
        }).bounds(x, y, 147, 20).build());
        // only choosing; carrying out what is said with "agora"; carrying out everything as it is said
        addRenderableWidget(Button.builder(execution(s), b -> {
            ClientVoice.cancel();
            if (!s.allowExecution) s.allowExecution = true;
            else if (!s.executeOnSpeech) s.executeOnSpeech = true;
            else { s.allowExecution = false; s.executeOnSpeech = false; }
            s.save(); b.setMessage(execution(s));
        }).bounds(x + 153, y, 147, 20).build());
        addRenderableWidget(Button.builder(text("rangi.voice.device", s.microphone.isEmpty() ? text("rangi.voice.default_device").getString() : s.microphone), b -> {
            ClientVoice.cancel(); int index = devices.indexOf(s.microphone);
            s.microphone = devices.get((index + 1) % devices.size()); s.save();
            b.setMessage(text("rangi.voice.device", s.microphone.isEmpty() ? text("rangi.voice.default_device").getString() : s.microphone));
        }).bounds(x, y + 24, 300, 20).build());
        addRenderableWidget(Button.builder(text("rangi.voice.threshold", s.silenceRms), b -> {
            ClientVoice.cancel();
            s.silenceRms = s.silenceRms > 0.006 ? 0.004 : s.silenceRms > 0.003 ? 0.002 : 0.008;
            s.save(); b.setMessage(text("rangi.voice.threshold", s.silenceRms));
        }).bounds(x, y + 48, 300, 20).build());
        addRenderableWidget(Button.builder(text("rangi.voice.model_active", VoiceService.activeModel()), b -> {
            ClientVoice.cancel(); minecraft.setScreen(new VoiceModelsScreen(this));
        }).bounds(x, y + 72, 300, 20).build());
        endpoint = new EditBox(font, x, y + 108, 300, 20, text("rangi.voice.endpoint"));
        endpoint.setMaxLength(256); endpoint.setValue(s.endpoint); addRenderableWidget(endpoint);
        addRenderableWidget(Button.builder(text("rangi.voice.test"), b -> {
            try { LocalTranscriber.endpoint(endpoint.getValue()); s.endpoint = endpoint.getValue(); s.save(); ClientVoice.test(); }
            catch (RuntimeException ignored) { endpoint.setTextColor(0xFF5555); }
        }).bounds(x, y + 132, 147, 20).build());
        addRenderableWidget(Button.builder(text("gui.done"), b -> {
            try { LocalTranscriber.endpoint(endpoint.getValue()); s.endpoint = endpoint.getValue(); s.save(); onClose(); }
            catch (RuntimeException ignored) { endpoint.setTextColor(0xFF5555); }
        }).bounds(x + 153, y + 132, 147, 20).build());
    }
    private static Component execution(VoiceSettings s) {
        return text("rangi.voice.execution", text(!s.allowExecution ? "rangi.voice.execution.off"
                : s.executeOnSpeech ? "rangi.voice.execution.speech" : "rangi.voice.execution.explicit"));
    }
    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g); super.render(g, mouseX, mouseY, partial);
        g.drawCenteredString(font, title, width / 2, 12, 0xFFFFFF);
        g.drawString(font, text("rangi.voice.endpoint"), width / 2 - 150, 128, 0xDDDDDD);
        g.drawWordWrap(font, ClientVoice.status(), width / 2 - 150, 190, 300, 0xD9BAFF);
        if (!ClientVoice.lastTranscript().isEmpty())
            g.drawWordWrap(font, text("rangi.voice.transcript", ClientVoice.lastTranscript()), width / 2 - 150, 218, 300, 0xDDDDDD);
    }
    @Override public void onClose() { ClientVoice.cancel(); super.onClose(); }
    @Override public boolean isPauseScreen() { return false; }
}
