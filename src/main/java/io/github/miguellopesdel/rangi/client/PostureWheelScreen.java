package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.arms.BorneHands;
import io.github.miguellopesdel.rangi.arms.Legion;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.SelectVariantPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * The arms' postures: what they keep up, beside anything else they do, and never in its way (the legion
 * standing, parrying, lifting their owner). Each turned on or off here, whatever technique (or power) is
 * chosen; and, the legion standing, its orders too.
 */
public class PostureWheelScreen extends RadialWheelScreen {
    /** The postures, as the server knows them (see SelectVariantPacket.POSTURES). */
    public static final int LEGION = 0, PARRY = 1, LIFT = 2, SHIELD = 3, MAGNET = 4, PLATFORM = 5, COUNT = 6;
    private static final String[] NAMES = {"rangi.arms.3", "rangi.arms.8", "rangi.arms.5", "rangi.posture.shield", "rangi.posture.magnet",
            "rangi.posture.platform"};
    /** Gestures, past the postures: done once, not kept (told to the server past the postures, at 10 on). */
    private static final String[] GESTURES = {"rangi.gesture.wave", "rangi.gesture.point", "rangi.gesture.fist"};
    private static final int FIRST_ORDER = COUNT + 3;
    private static final Legion.Behavior[] ORDERS = Legion.Behavior.values();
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

    /** The legion's orders, past the postures, while it stands. */
    private static int orders() {
        return ClientLegion.ownActive() ? ORDERS.length : 0;
    }

    @Override
    protected int size() {
        return FIRST_ORDER + orders();
    }

    private static boolean gesture(int index) {
        return index >= COUNT && index < FIRST_ORDER;
    }

    @Override
    protected Component shortLabel(int index) {
        if (index >= FIRST_ORDER) return Component.translatable("rangi.legion." + ORDERS[index - FIRST_ORDER].name().toLowerCase(Locale.ROOT));
        if (gesture(index)) return Component.translatable(GESTURES[index - COUNT]);
        return Component.translatable(NAMES[index]);
    }

    @Override
    protected Component label(int index) {
        if (index >= FIRST_ORDER) return Component.translatable("rangi.posture.order", shortLabel(index));
        if (gesture(index)) return Component.translatable("rangi.gesture", shortLabel(index));
        return Component.translatable(on(index) ? "rangi.posture.on" : "rangi.posture.off", shortLabel(index));
    }

    @Override
    protected Component description(int index) {
        if (index >= FIRST_ORDER) return Component.translatable("rangi.legion." + ORDERS[index - FIRST_ORDER].name().toLowerCase(Locale.ROOT) + ".desc");
        if (gesture(index)) return Component.translatable(GESTURES[index - COUNT] + ".desc");
        if (index >= SHIELD) return Component.translatable(NAMES[index] + ".desc");
        return Component.translatable(on(index) ? "rangi.posture.turn_off" : "rangi.posture.turn_on");
    }

    @Override
    protected int color(int index) {
        // (what is up shown in the arms' own colour; what is down, dimmed; gestures always lit)
        return index >= COUNT || on(index) ? RangiAbility.ARMS.color : 0x6A5A7A;
    }

    @Override
    protected int current() {
        return ClientLegion.ownActive() ? FIRST_ORDER + ClientLegion.ownBehavior() : -1;
    }

    @Override
    protected void pick(int index) {
        if (index >= FIRST_ORDER)
            RangiNetwork.CHANNEL.sendToServer(new SelectVariantPacket(RangiAbility.ARMS.ordinal(), SelectVariantPacket.LEGION_ORDERS + index - FIRST_ORDER));
        else if (gesture(index))
            RangiNetwork.CHANNEL.sendToServer(new SelectVariantPacket(RangiAbility.ARMS.ordinal(), SelectVariantPacket.POSTURES + 10 + index - COUNT));
        else toggle(index);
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
