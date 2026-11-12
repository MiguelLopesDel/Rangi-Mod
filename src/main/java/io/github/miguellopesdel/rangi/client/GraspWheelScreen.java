package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.arms.Grasp;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.SelectVariantPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/** While the hand holds a creature, holding B shows what it can do with it; picking one does it at once. */
public class GraspWheelScreen extends RadialWheelScreen {
    private static final Grasp.Fate[] FATES = Grasp.Fate.values();

    public GraspWheelScreen() {
        super(Component.translatable("rangi.grasp.wheel"), ClientGrasp.fate());
    }

    private static String key(int index) {
        // (past what can be done with it, a way back to the arms' techniques)
        return index >= FATES.length ? "rangi.legion.techniques" : "rangi.grasp." + FATES[index].name().toLowerCase(Locale.ROOT);
    }

    @Override
    protected int size() {
        return FATES.length + 1;
    }

    @Override
    protected Component shortLabel(int index) {
        return Component.translatable(key(index));
    }

    @Override
    protected Component label(int index) {
        return Component.translatable(key(index));
    }

    @Override
    protected Component description(int index) {
        return Component.translatable(key(index) + ".desc");
    }

    @Override
    protected int color(int index) {
        return RangiAbility.ARMS.color;
    }

    @Override
    protected int current() {
        return ClientGrasp.fate();
    }

    @Override
    protected void pick(int index) {
        if (index >= FATES.length) {
            // (once this wheel has closed)
            var mc = net.minecraft.client.Minecraft.getInstance();
            mc.tell(() -> mc.setScreen(new VariantWheelScreen(io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS)));
            return;
        }
        RangiNetwork.CHANNEL.sendToServer(new SelectVariantPacket(RangiAbility.ARMS.ordinal(), 200 + index));
    }

    @Override
    protected KeyMapping key() {
        return RangiKeys.CYCLE_MODE;
    }

    @Override
    protected Component header() {
        return Component.translatable("rangi.grasp.wheel").withStyle(s -> s.withColor(RangiAbility.ARMS.color));
    }
}
