package io.github.miguellopesdel.rangi.client.voice;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.client.RangiPanelScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Locale;

/**
 * Voice control's own screen, in the look of the mod's other screens: what is on (voice, how commands are
 * carried out, the microphone), the model that hears (chosen from a list, prepared with its progress shown
 * and, if it fails, why), and what can be said. Nothing is downloaded or started until a model is chosen here.
 */
public final class VoiceScreen extends RangiPanelScreen {
    private static final double[] SENSITIVITY = {0.008, 0.004, 0.002};
    private static final int[] PAUSES = {500, 700, 1000, 1500};
    private List<String> devices = List.of("");
    /** The model chosen in the list (not yet applied), and how it is to run. */
    private int chosen;
    private boolean combine;
    private String device, hints;

    public VoiceScreen() {
        super(Component.translatable("rangi.voice.settings"), RangiAbility.ARMS.color);
        var s = ClientVoice.settings();
        chosen = Math.max(0, VoiceModels.ALL.indexOf(VoiceModels.selected(s)));
        combine = !"whisper".equals(s.engine);
        device = s.device;
        hints = s.hints;
        // (not yet set up: straight to choosing a model)
        if (!s.configured) tab = 1;
    }

    private static Component text(String key, Object... args) {
        return Component.translatable(key, args);
    }

    @Override
    protected void init() {
        super.init();
        try {
            devices = MicrophoneCapture.devices();
        } catch (RuntimeException ignored) {
            devices = List.of("");
        }
    }

    @Override
    protected List<Tab> tabs() {
        return List.of(new Tab(text("rangi.voice.tab.general"), new ItemStack(Items.NOTE_BLOCK)),
                new Tab(text("rangi.voice.tab.model"), new ItemStack(Items.ENCHANTED_BOOK)),
                new Tab(text("rangi.voice.tab.phrases"), new ItemStack(Items.WRITABLE_BOOK)));
    }

    @Override
    protected Component headline() {
        return text("rangi.voice.model_active", VoiceService.activeModel());
    }

    @Override
    protected Component footer() {
        return text("rangi.voice.footer", ClientVoice.TALK.getTranslatedKeyMessage());
    }

    @Override
    protected int maxHeight() {
        return 340;
    }

    @Override
    protected void body(GuiGraphics g, int mx, int my, int x, int y, int w, int h) {
        switch (tab) {
            case 0 -> general(g, mx, my, x, y, w);
            case 1 -> model(g, mx, my, x, y, w);
            default -> phrases(g, x, y, w);
        }
    }

    // ------------------------------------------------------------------ general

    private void general(GuiGraphics g, int mx, int my, int x, int y, int w) {
        var s = ClientVoice.settings();
        if (!s.configured) {
            // nothing set up yet: said first, with the way there
            g.fill(x, y, x + w, y + 34, alpha(accent, 0.18F));
            paragraph(g, x + 8, y + 5, w - 120, text("rangi.voice.first_time"), 0xFFFFFFFF);
            button(g, mx, my, x + w - 104, y + 7, 96, 20, text("rangi.voice.choose_model"), true, true, () -> tab = 1);
            y += 42;
        }
        toggle(g, mx, my, x, y, w, 0, text("rangi.voice.enabled_row"), s.enabled, () -> {
            ClientVoice.cancel();
            s.enabled = !s.enabled;
            s.save();
        });
        choice(g, mx, my, x, y + ROW_H, w, 1, text("rangi.voice.execution_row"), text(!s.allowExecution ? "rangi.voice.execution.off"
                : s.executeOnSpeech ? "rangi.voice.execution.speech" : "rangi.voice.execution.explicit"), () -> {
            ClientVoice.cancel();
            if (!s.allowExecution) s.allowExecution = true;
            else if (!s.executeOnSpeech) s.executeOnSpeech = true;
            else {
                s.allowExecution = false;
                s.executeOnSpeech = false;
            }
            s.save();
        });
        choice(g, mx, my, x, y + 2 * ROW_H, w, 2, text("rangi.voice.microphone_row"),
                s.microphone.isEmpty() ? text("rangi.voice.default_device") : Component.literal(s.microphone), () -> {
                    ClientVoice.cancel();
                    int index = devices.indexOf(s.microphone);
                    s.microphone = devices.get((index + 1) % devices.size());
                    s.save();
                });
        int level = 0;
        for (int i = 0; i < SENSITIVITY.length; i++) if (Math.abs(SENSITIVITY[i] - s.silenceRms) < 1e-6) level = i;
        int next = (level + 1) % SENSITIVITY.length;
        choice(g, mx, my, x, y + 3 * ROW_H, w, 3, text("rangi.voice.sensitivity_row"), text("rangi.voice.sensitivity." + level), () -> {
            ClientVoice.cancel();
            s.silenceRms = SENSITIVITY[next];
            s.save();
        });
        choice(g, mx, my, x, y + 4 * ROW_H, w, 4, text("rangi.voice.talk_mode_row", ClientVoice.TALK.getTranslatedKeyMessage()),
                text("rangi.voice.talk_mode." + s.talkMode), () -> {
                    s.talkMode = "hold".equals(s.talkMode) ? "toggle" : "hold";
                    s.save();
                });
        int pause = 0;
        for (int i = 0; i < PAUSES.length; i++) if (PAUSES[i] <= s.pauseMs) pause = i;
        int nextPause = PAUSES[(pause + 1) % PAUSES.length];
        choice(g, mx, my, x, y + 5 * ROW_H, w, 5, text("rangi.voice.pause_row"),
                Component.literal(String.format(Locale.ROOT, "%.1f s", s.pauseMs / 1000.0)), () -> {
                    s.pauseMs = nextPause;
                    s.save();
                });
        int by = y + 6 * ROW_H + 8;
        button(g, mx, my, x, by, 160, 20, text(ClientVoice.busy() ? "rangi.voice.test_stop" : "rangi.voice.test_button"), true, s.configured, ClientVoice::test);
        if (ClientVoice.listening())
            button(g, mx, my, x + 166, by, 160, 20, text("rangi.voice.listen_stop"), true, true, ClientVoice::toggleListening);
        int ty = by + 28;
        ty += paragraph(g, x, ty, w, ClientVoice.status(), 0xFFD9BAFF) + 4;
        if (!ClientVoice.lastTranscript().isEmpty())
            paragraph(g, x, ty, w, text("rangi.voice.transcript", ClientVoice.lastTranscript()), 0xFFDDDDDD);
    }

    // ------------------------------------------------------------------ the model

    private void model(GuiGraphics g, int mx, int my, int x, int y, int w) {
        var s = ClientVoice.settings();
        int listW = Math.max(150, (int) (w * 0.42)), sideX = x + listW + 10, sideW = w - listW - 10;
        boolean busy = VoiceService.changing();
        // the models, each a row: its name and size, and what it is to this player (in use, ready, recommended)
        caption(g, x, y, text("rangi.voice.models_caption"));
        for (int i = 0; i < VoiceModels.ALL.size(); i++) {
            var m = VoiceModels.ALL.get(i);
            int ry = y + 12 + i * ROW_H;
            boolean hover = inside(mx, my, x, ry, listW, ROW_H);
            row(g, x, ry, listW, ROW_H, i, i == chosen, hover);
            g.drawString(font, m.name(), x + 8, ry + 3, 0xFFFFFFFF, false);
            String tags = m.weight();
            if (VoiceService.installed(m)) tags += "  ·  " + text("rangi.voice.tag.installed").getString();
            if (s.configured && m.equals(VoiceModels.selected(s))) tags += "  ·  " + text("rangi.voice.tag.in_use").getString();
            g.pose().pushPose();
            g.pose().translate(x + 8, ry + 13, 0);
            g.pose().scale(0.75F, 0.75F, 1);
            g.drawString(font, tags, 0, 0, 0xFF9F8FC8, false);
            g.pose().popPose();
            if (m.id().equals("turbo")) {
                String star = text("rangi.voice.tag.recommended").getString();
                g.drawString(font, star, x + listW - 6 - font.width(star), ry + 7, 0xFFE8C66A, false);
            }
            int index = i;
            if (!busy) click(x, ry, listW, ROW_H, () -> chosen = index);
        }
        // what the chosen one is, how it is to run, and the doing of it
        var m = VoiceModels.ALL.get(chosen);
        boolean whisper = m.engine().equals("whisper");
        g.drawString(font, m.name(), sideX, y, 0xFFFFFFFF, true);
        int ty = y + 12;
        ty += paragraph(g, sideX, ty, sideW, text("rangi.voice.model." + m.engine() + "." + m.id().replace('-', '_')), 0xFFCFC6E0) + 6;
        int row = 0;
        choice(g, mx, my, sideX, ty + row * ROW_H, sideW, row++, text("rangi.voice.device_row"), text("rangi.voice.processor." + device), () -> {
            if (!busy) device = switch (device) {
                case "auto" -> "cpu";
                case "cpu" -> "cuda";
                default -> "auto";
            };
        });
        if (whisper) {
            toggle(g, mx, my, sideX, ty + row * ROW_H, sideW, row++, text("rangi.voice.combine_row"), combine, () -> {
                if (!busy) combine = !combine;
            });
            choice(g, mx, my, sideX, ty + row * ROW_H, sideW, row++, text("rangi.voice.hints_row"), text("rangi.voice.hints." + hints), () -> {
                if (!busy) hints = switch (hints) {
                    case "none" -> "prompt";
                    case "prompt" -> "hotwords";
                    default -> "none";
                };
            });
        }
        int by = ty + row * ROW_H + 8;
        boolean installed = VoiceService.installed(m) && (!whisper || !combine || VoiceService.installed(VoiceModels.ALL.get(0)));
        var p = VoiceService.progress();
        if (busy && p.running()) {
            button(g, mx, my, sideX, by, sideW, 20, text("rangi.voice.cancel_download"), false, true, VoiceService::cancelDownload);
        } else {
            int half = (sideW - 6) / 2;
            button(g, mx, my, sideX, by, half, 20, text("rangi.voice.download_model"), !installed, !busy, () -> apply(true));
            button(g, mx, my, sideX + half + 6, by, half, 20, text("rangi.voice.apply_model"), installed, !busy && installed, () -> apply(false));
        }
        int py0 = by + 28;
        if (busy) {
            Component what = text("rangi.voice.stage." + (p.stage().isEmpty() ? "starting" : p.stage()));
            double f = p.fraction();
            Component label = !p.running() ? VoiceService.status()
                    : f >= 0 ? text("rangi.voice.progress", what, (int) Math.round(f * 100), size(p.done()), size(p.total())) : what;
            progress(g, sideX, py0, sideW, p.running() ? f : -1, label);
            py0 += 18;
        } else if (!p.error().isEmpty()) {
            py0 += paragraph(g, sideX, py0, sideW, text("rangi.voice.failed_because", p.error()), 0xFFFF7A7A) + 4;
        }
        paragraph(g, sideX, py0, sideW, VoiceService.status(), 0xFFD9BAFF);
    }

    private static String size(long bytes) {
        if (bytes <= 0) return "?";
        double mb = bytes / 1048576.0;
        return mb >= 1024 ? String.format(Locale.ROOT, "%.1f GB", mb / 1024) : String.format(Locale.ROOT, "%.0f MB", mb);
    }

    /** The chosen model, as it is to run, saved and prepared (downloaded first if asked) and started. */
    private void apply(boolean install) {
        if (VoiceService.changing()) return;
        ClientVoice.cancel();
        var s = ClientVoice.settings();
        var m = VoiceModels.ALL.get(chosen);
        s.engine = m.engine().equals("vosk") ? "vosk" : combine ? "hybrid" : "whisper";
        if (!m.engine().equals("vosk")) s.model = m.id();
        s.device = device;
        s.hints = hints;
        s.configured = true;
        s.save();
        VoiceService.configure(s, install);
    }

    // ------------------------------------------------------------------ what can be said

    private void phrases(GuiGraphics g, int x, int y, int w) {
        int ty = y;
        for (String key : new String[]{"rangi.voice.phrases.select", "rangi.voice.phrases.do", "rangi.voice.phrases.off",
                "rangi.voice.phrases.held", "rangi.voice.phrases.everyday", "rangi.voice.phrases.aliases"}) {
            caption(g, x, ty, text(key + ".title"));
            ty += 11;
            ty += paragraph(g, x + 6, ty, w - 6, text(key), 0xFFDDDDDD) + 5;
        }
    }

    @Override
    public void onClose() {
        ClientVoice.cancel();
        super.onClose();
    }
}
