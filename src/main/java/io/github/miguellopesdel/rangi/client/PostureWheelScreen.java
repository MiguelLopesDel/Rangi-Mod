package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.arms.BorneHands;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.SelectVariantPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * The arms' postures: what they keep up, beside anything else they do, and never in its way. Each turned on
 * or off here, whatever technique (or power) is chosen; grouped as they serve (guarding, carrying one,
 * gathering), and after them two smaller wheels: the gestures, and (the legion standing) its orders.
 */
public class PostureWheelScreen extends RadialWheelScreen {
    /** The postures, as the server knows them (see SelectVariantPacket.POSTURES). */
    public static final int LEGION = 0, PARRY = 1, LIFT = 2, SHIELD = 3, MAGNET = 4, PLATFORM = 5, COUNT = 6;
    private static final String[] NAMES = {"rangi.arms.3", "rangi.arms.8", "rangi.arms.5", "rangi.posture.shield", "rangi.posture.magnet",
            "rangi.posture.platform"};
    /** The order they are shown in: guarding first, then carrying one, then gathering. */
    private static final int[] SHOWN = {LEGION, PARRY, SHIELD, LIFT, PLATFORM, MAGNET};
    /** Past the postures: the gestures' wheel, and the legion's orders' wheel. */
    private static final int GESTURES = COUNT, ORDERS = COUNT + 1;
    /** Colours: the postures' own (on), dimmed (off), and the smaller wheels'. */
    private static final int OFF = 0x6A5A7A, GESTURE_COLOR = 0xE0A040, ORDER_COLOR = 0xD04050;
    /** Which kept postures are on, as the server tells it (see Postures); the last turned on or off (a tap turns it again). */
    private static int flags;
    private static int last = LEGION;

    public PostureWheelScreen() {
        super(Component.translatable("rangi.posture.wheel"), -1);
    }

    public static void flags(int on) {
        flags = on;
    }

    /** Whether a posture is up just now, as this client sees it. */
    public static boolean on(int posture) {
        var mc = Minecraft.getInstance();
        return switch (posture) {
            case LEGION -> ClientLegion.ownActive();
            case PARRY -> (flags & io.github.miguellopesdel.rangi.arms.Postures.PARRY_BIT) != 0;
            case SHIELD -> (flags & io.github.miguellopesdel.rangi.arms.Postures.SHIELD_BIT) != 0;
            case MAGNET -> (flags & io.github.miguellopesdel.rangi.arms.Postures.MAGNET_BIT) != 0;
            case PLATFORM -> (flags & io.github.miguellopesdel.rangi.arms.Postures.PLATFORM_BIT) != 0;
            default -> mc.player != null && mc.player.getVehicle() instanceof BorneHands;
        };
    }

    /** A posture turned on or off. */
    public static void toggle(int posture) {
        last = posture;
        RangiNetwork.CHANNEL.sendToServer(new SelectVariantPacket(RangiAbility.ARMS.ordinal(), SelectVariantPacket.POSTURES + posture));
    }

    /** A tap of the key: the last posture turned on or off again. */
    public static void tap() {
        toggle(last);
    }

    /** What is shown at this place on the wheel: a posture's number, or GESTURES / ORDERS. */
    private static int at(int index) {
        return index < COUNT ? SHOWN[index] : index == COUNT ? GESTURES : ORDERS;
    }

    @Override
    protected int size() {
        return COUNT + 1 + (ClientLegion.ownActive() ? 1 : 0);
    }

    @Override
    protected Component shortLabel(int index) {
        int what = at(index);
        if (index >= COUNT) return Component.translatable(what == GESTURES ? "rangi.posture.gestures" : "rangi.posture.orders");
        return Component.translatable(NAMES[what]);
    }

    @Override
    protected Component label(int index) {
        if (index >= COUNT) return Component.translatable("rangi.posture.more", shortLabel(index));
        return Component.translatable(on(at(index)) ? "rangi.posture.on" : "rangi.posture.off", shortLabel(index));
    }

    @Override
    protected Component description(int index) {
        int what = at(index);
        if (index >= COUNT) return Component.translatable(what == GESTURES ? "rangi.posture.gestures.desc" : "rangi.posture.orders.desc");
        if (what >= SHIELD) return Component.translatable(NAMES[what] + ".desc");
        return Component.translatable(on(what) ? "rangi.posture.turn_off" : "rangi.posture.turn_on");
    }

    @Override
    protected int color(int index) {
        if (index >= COUNT) return at(index) == GESTURES ? GESTURE_COLOR : ORDER_COLOR;
        return on(at(index)) ? RangiAbility.ARMS.color : OFF;
    }

    @Override
    protected int current() {
        return -1;
    }

    @Override
    protected void pick(int index) {
        if (index < COUNT) {
            toggle(at(index));
            return;
        }
        // (the smaller wheel opened once this one has closed)
        Minecraft mc = Minecraft.getInstance();
        boolean gestures = at(index) == GESTURES;
        mc.tell(() -> mc.setScreen(gestures ? new GestureWheelScreen() : new LegionWheelScreen()));
    }

    @Override
    protected KeyMapping key() {
        return RangiKeys.POSTURES;
    }

    @Override
    protected Component header() {
        return Component.translatable("rangi.posture.wheel").withStyle(s -> s.withColor(RangiAbility.ARMS.color));
    }
}
