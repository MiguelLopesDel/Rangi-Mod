package io.github.miguellopesdel.rangi.client;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TouchpadProbeTest {
    private static final String DEVICES = """
            I: Bus=0011 Vendor=0001 Product=0001 Version=ab83
            N: Name="AT Translated Set 2 keyboard"
            H: Handlers=sysrq kbd event3

            I: Bus=0018 Vendor=093a Product=3848 Version=0100
            N: Name="PIXA3848:00 093A:3848 Touchpad"
            H: Handlers=mouse1 event6
            """;

    @Test
    void aTouchpadIsFoundByItsName() {
        assertTrue(TouchpadProbe.hasTouchpad(DEVICES));
        assertFalse(TouchpadProbe.hasTouchpad(DEVICES.replace("Touchpad", "Mouse")));
    }

    @Test
    void theDesktopIsToldByItsEnvironment() {
        assertEquals(TouchpadProbe.Desktop.HYPRLAND, TouchpadProbe.desktop(Map.of("HYPRLAND_INSTANCE_SIGNATURE", "x")));
        assertEquals(TouchpadProbe.Desktop.GNOME, TouchpadProbe.desktop(Map.of("XDG_CURRENT_DESKTOP", "ubuntu:GNOME")));
        assertEquals(TouchpadProbe.Desktop.KDE, TouchpadProbe.desktop(Map.of("XDG_CURRENT_DESKTOP", "KDE")));
        assertEquals(TouchpadProbe.Desktop.OTHER, TouchpadProbe.desktop(Map.of()));
    }

    @Test
    void eachDesktopsAnswerIsRead() {
        assertEquals(Boolean.TRUE, TouchpadProbe.hyprland("bool: true\nset: true\n"));
        assertEquals(Boolean.FALSE, TouchpadProbe.hyprland("int: 0\nset: true\n"));
        assertNull(TouchpadProbe.hyprland("no such option"));
        assertEquals(Boolean.FALSE, TouchpadProbe.gnome("false\n"));
        assertEquals(Boolean.TRUE, TouchpadProbe.kde(""));
        assertEquals(Boolean.FALSE, TouchpadProbe.kde("[Libinput][2362][14408][PIXA Touchpad]\nDisableWhileTyping=false\n"));
    }

    @Test
    void onlyATouchpadThatStopsIsARisk() {
        assertTrue(new TouchpadProbe.Result(true, null, TouchpadProbe.Desktop.OTHER).atRisk());
        assertFalse(new TouchpadProbe.Result(true, false, TouchpadProbe.Desktop.GNOME).atRisk());
        assertFalse(new TouchpadProbe.Result(false, true, TouchpadProbe.Desktop.GNOME).atRisk());
    }
}
