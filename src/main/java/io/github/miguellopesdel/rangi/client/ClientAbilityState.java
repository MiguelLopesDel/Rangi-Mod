package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.EyeMode;
import io.github.miguellopesdel.rangi.ability.HeartMode;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.network.AbilityStatePacket;

/** What the server told this client about its Rangi powers. */
public final class ClientAbilityState {
    private static final java.util.Map<io.github.miguellopesdel.rangi.ability.AbilityGroup, RangiAbility> remembered =
            new java.util.EnumMap<>(io.github.miguellopesdel.rangi.ability.AbilityGroup.class);
    private static boolean power;
    private static int granted;
    private static java.util.List<io.github.miguellopesdel.rangi.ability.AbilityGroup> groups = java.util.List.of();
    private static RangiAbility[] available = RangiAbility.values();
    private static RangiAbility selected = RangiAbility.COSMIC_EYE;
    private static EyeMode eyeMode = EyeMode.SINGLE;
    private static HeartMode heartMode = HeartMode.DIVIDE;
    private static io.github.miguellopesdel.rangi.ability.LaunchMode launchMode = io.github.miguellopesdel.rangi.ability.LaunchMode.BLOCK;
    private static int bearers;
    private static int ownedBearers;
    private static int[] modes = new int[0];
    private static io.github.miguellopesdel.rangi.ability.LawRule lawRule = io.github.miguellopesdel.rangi.ability.LawRule.REFLECT;
    private static io.github.miguellopesdel.rangi.ability.PetrifyMode petrifyMode = io.github.miguellopesdel.rangi.ability.PetrifyMode.PETRIFY;

    private ClientAbilityState() {
    }

    public static void update(AbilityStatePacket packet) {
        power = packet.selected() >= 0;
        if (granted != packet.granted() || available.length == 0) {
            granted = packet.granted();
            groups = io.github.miguellopesdel.rangi.ability.AbilityGroup.available(granted);
            available = java.util.Arrays.stream(RangiAbility.values()).filter(a -> (granted & (1 << a.ordinal())) != 0).toArray(RangiAbility[]::new);
            if (available.length == 0) {
                available = new RangiAbility[]{selected};
            }
        }
        if (power) {
            selected = RangiAbility.byId(packet.selected());
            remembered.put(io.github.miguellopesdel.rangi.ability.AbilityGroup.of(selected), selected);
        }
        eyeMode = EyeMode.byId(packet.eyeMode());
        heartMode = HeartMode.byId(packet.heartMode());
        launchMode = io.github.miguellopesdel.rangi.ability.LaunchMode.byId(packet.launchMode());
        bearers = packet.bearers();
        ownedBearers = packet.ownedBearers();
        petrifyMode = io.github.miguellopesdel.rangi.ability.PetrifyMode.byId(packet.petrifyMode());
        lawRule = io.github.miguellopesdel.rangi.ability.LawRule.byId(packet.lawRule());
        modes = packet.modes();
        timeFlight = packet.timeFlight();
    }

    /** Whether the server granted this player the Launch's flight (kept even if something else strips it). */
    private static boolean timeFlight;

    public static boolean timeFlight() {
        return power && timeFlight;
    }

    public static void reset() {
        timeFlight = false;
        power = false;
        granted = 0;
        groups = java.util.List.of();
        available = new RangiAbility[0];
        remembered.clear();
        bearers = 0;
        ownedBearers = 0;
    }

    /** The abilities this player holds, in wheel order. */
    public static RangiAbility[] available() {
        return available;
    }

    public static int grantedMask() { return granted; }

    public static java.util.List<io.github.miguellopesdel.rangi.ability.AbilityGroup> groups() {
        return groups;
    }

    public static RangiAbility preferred(io.github.miguellopesdel.rangi.ability.AbilityGroup group) {
        RangiAbility last = remembered.get(group);
        if (last != null && io.github.miguellopesdel.rangi.ability.AbilityGroup.granted(granted, last)) return last;
        return group.members().stream().filter(a -> io.github.miguellopesdel.rangi.ability.AbilityGroup.granted(granted, a))
                .findFirst().orElseThrow();
    }

    /** Index of an ability on the wheel (0 if not held). */
    public static int indexOf(RangiAbility ability) {
        for (int i = 0; i < available.length; i++) {
            if (available[i] == ability) {
                return i;
            }
        }
        return 0;
    }

    /** Whether this ability is among those held. */
    public static boolean has(RangiAbility ability) {
        for (RangiAbility a : available) if (a == ability) return true;
        return false;
    }

    public static boolean hasPower() {
        return power;
    }

    public static RangiAbility selected() {
        return selected;
    }

    public static EyeMode eyeMode() {
        return eyeMode;
    }

    public static HeartMode heartMode() {
        return heartMode;
    }

    public static int mode(RangiAbility ability) {
        return ability.ordinal() < modes.length ? modes[ability.ordinal()] : 0;
    }

    public static io.github.miguellopesdel.rangi.ability.LawRule lawRule() {
        return lawRule;
    }

    public static io.github.miguellopesdel.rangi.ability.PetrifyMode petrifyMode() {
        return petrifyMode;
    }

    public static io.github.miguellopesdel.rangi.ability.LaunchMode launchMode() {
        return launchMode;
    }

    public static int bearers() {
        return bearers;
    }

    public static int ownedBearers() {
        return ownedBearers;
    }
}
