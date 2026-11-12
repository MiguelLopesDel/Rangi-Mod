package io.github.miguellopesdel.rangi.client.voice;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Model choice and explicit downloads stay outside the render thread. */
public final class VoiceModelsScreen extends Screen {
    private final Screen parent;
    private int page;
    private String engine, modelId, device;
    public VoiceModelsScreen(Screen parent) {
        super(Component.translatable("rangi.voice.models")); this.parent = parent;
        var s = ClientVoice.settings(); engine = s.engine; modelId = s.model; device = s.device;
    }
    private void apply(boolean install) {
        if (VoiceService.changing()) return;
        ClientVoice.cancel(); var s = ClientVoice.settings();
        s.engine = engine; s.model = modelId; s.device = device; s.save();
        VoiceService.configure(s, install);
    }
    private static Component text(String key, Object... args) { return Component.translatable(key, args); }
    @Override protected void init() {
        int x = width / 2 - 155;
        for (int row = 0; row < 3; row++) {
            int index = page * 3 + row;
            if (index >= VoiceModels.ALL.size()) break;
            var model = VoiceModels.ALL.get(index);
            boolean selected = engine.equals(model.engine()) && (engine.equals("vosk") || modelId.equals(model.id()));
            addRenderableWidget(Button.builder(Component.literal((selected ? "> " : "") + model.name() + " · " + model.weight()), b -> {
                if (VoiceService.changing()) return;
                engine = model.engine(); modelId = model.id(); rebuildWidgets();
            }).bounds(x, 34 + row * 26, 246, 22).build());
            addRenderableWidget(Button.builder(text("rangi.voice.source"), b -> Util.getPlatform().openUri(model.url()))
                    .bounds(x + 250, 34 + row * 26, 60, 22).build());
        }
        addRenderableWidget(Button.builder(Component.literal("<"), b -> { page = Math.max(0, page - 1); rebuildWidgets(); })
                .bounds(x, 114, 40, 20).build());
        addRenderableWidget(Button.builder(Component.literal(">"), b -> { page = Math.min((VoiceModels.ALL.size() - 1) / 3, page + 1); rebuildWidgets(); })
                .bounds(x + 44, 114, 40, 20).build());
        addRenderableWidget(Button.builder(text("rangi.voice.device_backend", text("rangi.voice.processor." + device)), b -> {
            if (VoiceService.changing()) return;
            device = switch(device) { case "auto" -> "cpu"; case "cpu" -> "cuda"; default -> "auto"; };
            b.setMessage(text("rangi.voice.device_backend", text("rangi.voice.processor." + device)));
        }).bounds(x + 90, 114, 220, 20).tooltip(net.minecraft.client.gui.components.Tooltip.create(text("rangi.voice.model_note"))).build());
        addRenderableWidget(Button.builder(text("rangi.voice.download_model"), b -> {
            apply(true);
        }).bounds(x, 140, 152, 20).build());
        addRenderableWidget(Button.builder(text("rangi.voice.apply_model"), b -> {
            apply(false);
        }).bounds(x + 158, 140, 152, 20).build());
        addRenderableWidget(Button.builder(text("rangi.voice.cancel_download"), b -> VoiceService.cancelDownload())
                .bounds(x, height - 26, 152, 20).build());
        addRenderableWidget(Button.builder(text("gui.done"), b -> onClose()).bounds(x + 158, height - 26, 152, 20).build());
    }
    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g); super.render(g, mouseX, mouseY, partial);
        g.drawCenteredString(font, title, width / 2, 12, 0xFFFFFF);
        g.drawString(font, text("rangi.voice.model_active", VoiceService.activeModel()), width / 2 - 155, 166, 0xDDDDDD);
        g.drawWordWrap(font, VoiceService.status(), width / 2 - 155, 180, 310, 0xD9BAFF);
        g.drawString(font, text("rangi.voice.hardware_note"), width / 2 - 155, height - 40, 0xBBBBBB);
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
