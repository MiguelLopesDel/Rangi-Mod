package io.github.miguellopesdel.rangi.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Whether this computer has a touchpad, and whether the desktop stops it while a key is held ("disable while
 * typing": then one cannot turn while holding V). Linux only: the kernel lists every input device by name in
 * a file anyone may read, and each desktop keeps that setting where it can be asked.
 */
public final class TouchpadProbe {
    public enum Desktop { HYPRLAND, GNOME, KDE, OTHER }

    /** What was found: a touchpad or not; whether it stops while typing (null: could not tell); the desktop. */
    public record Result(boolean touchpad, Boolean stopsWhileTyping, Desktop desktop) {
        /** Whether a player here may be stopped turning while holding a key. */
        public boolean atRisk() {
            return touchpad && !Boolean.FALSE.equals(stopsWhileTyping);
        }
    }

    private TouchpadProbe() {
    }

    /** Asks the system (slow: run it away from the game). */
    public static Result probe() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux")) return new Result(false, null, Desktop.OTHER);
        boolean touchpad;
        try {
            touchpad = hasTouchpad(Files.readString(Path.of("/proc/bus/input/devices"), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            touchpad = false;
        }
        Desktop desktop = desktop(System.getenv());
        Boolean stops = null;
        if (touchpad) {
            try {
                stops = switch (desktop) {
                    case HYPRLAND -> hyprland(run("hyprctl", "getoption", "input:touchpad:disable_while_typing"));
                    case GNOME -> gnome(run("gsettings", "get", "org.gnome.desktop.peripherals.touchpad", "disable-while-typing"));
                    case KDE -> {
                        Path rc = Path.of(System.getProperty("user.home"), ".config", "kcminputrc");
                        yield kde(Files.exists(rc) ? Files.readString(rc, StandardCharsets.UTF_8) : "");
                    }
                    case OTHER -> null;
                };
            } catch (IOException | RuntimeException e) {
                stops = null;
            }
        }
        return new Result(touchpad, stops, desktop);
    }

    /** Whether the kernel's list of input devices names a touchpad. */
    static boolean hasTouchpad(String devices) {
        for (String line : devices.split("\n")) {
            if (!line.startsWith("N: Name=")) continue;
            String name = line.toLowerCase(Locale.ROOT);
            if (name.contains("touchpad") || name.contains("trackpad") || name.contains("synaptics") || name.contains("glidepoint")) return true;
        }
        return false;
    }

    static Desktop desktop(Map<String, String> env) {
        if (env.get("HYPRLAND_INSTANCE_SIGNATURE") != null) return Desktop.HYPRLAND;
        String current = (env.getOrDefault("XDG_CURRENT_DESKTOP", "") + ":" + env.getOrDefault("DESKTOP_SESSION", "")).toLowerCase(Locale.ROOT);
        if (current.contains("hyprland")) return Desktop.HYPRLAND;
        if (current.contains("kde") || current.contains("plasma")) return Desktop.KDE;
        if (current.contains("gnome") || current.contains("unity") || current.contains("ubuntu")) return Desktop.GNOME;
        return Desktop.OTHER;
    }

    /** hyprctl's answer ("int: 1", "bool: true", or as JSON). */
    static Boolean hyprland(String out) {
        if (out == null) return null;
        String o = out.toLowerCase(Locale.ROOT).replace(" ", "");
        if (o.contains("int:1") || o.contains("bool:true") || o.contains("\"int\":1") || o.contains("\"bool\":true")) return true;
        if (o.contains("int:0") || o.contains("bool:false") || o.contains("\"int\":0") || o.contains("\"bool\":false")) return false;
        return null;
    }

    static Boolean gnome(String out) {
        if (out == null) return null;
        String o = out.trim();
        return o.equals("true") ? Boolean.TRUE : o.equals("false") ? Boolean.FALSE : null;
    }

    /** KDE keeps it per touchpad (on unless turned off). */
    static Boolean kde(String rc) {
        return !rc.replace(" ", "").contains("DisableWhileTyping=false");
    }

    private static String run(String... command) {
        try {
            Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
            if (!p.waitFor(2, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            return new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}
