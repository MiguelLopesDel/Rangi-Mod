package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.SelectVariantPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;

/** The gestures, from the postures' wheel: a giant hand over one's shoulder, a few seconds, for others to see. */
public class GestureWheelScreen extends RadialWheelScreen {
    private static final String[] GESTURES = {"rangi.gesture.wave", "rangi.gesture.point", "rangi.gesture.fist"};
    private static final int COLOR = 0xE0A040;

    public GestureWheelScreen() {
        super(Component.translatable("rangi.posture.gestures"), -1);
    }

    @Override
    protected int size() {
        return GESTURES.length;
    }

    @Override
    protected Component shortLabel(int index) {
        return Component.translatable(GESTURES[index]);
    }

    @Override
    protected Component label(int index) {
        return Component.translatable("rangi.gesture", shortLabel(index));
    }

    @Override
    protected Component description(int index) {
        return Component.translatable(GESTURES[index] + ".desc");
    }

    @Override
    protected int color(int index) {
        return COLOR;
    }

    @Override
    protected int current() {
        return -1;
    }

    @Override
    protected void pick(int index) {
        // (past the postures, at 10 on)
        RangiNetwork.CHANNEL.sendToServer(new SelectVariantPacket(RangiAbility.ARMS.ordinal(), SelectVariantPacket.POSTURES + 10 + index));
    }

    @Override
    protected KeyMapping key() {
        return RangiKeys.POSTURES;
    }

    @Override
    protected Component header() {
        return Component.translatable("rangi.posture.gestures").withStyle(s -> s.withColor(COLOR));
    }
}
