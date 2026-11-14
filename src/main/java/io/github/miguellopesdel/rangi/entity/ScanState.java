package io.github.miguellopesdel.rangi.entity;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client side: entities the caster's eye is currently scanning (outlined) and its focus.
 * Kept in a common class so the Entity mixin can read it without touching client classes.
 */
public final class ScanState {
    /** entity id -> game time until which it stays marked. */
    public static final Map<Integer, Long> SCANNED = new ConcurrentHashMap<>();
    public static volatile int focusId = -1;
    /** Neon green outline for scanned creatures, neon purple for the eye's focus. */
    public static final int SCAN_COLOR = 0x46FF28;
    public static final int FOCUS_COLOR = 0xAA28FF;

    private ScanState() {
    }

    /** A new world: its creatures' numbers are not the old one's (one there would be outlined for one here). */
    public static void forget() {
        SCANNED.clear();
        focusId = -1;
    }

    public static boolean isScanned(int id, long gameTime) {
        Long until = SCANNED.get(id);
        return until != null && until >= gameTime;
    }
}
