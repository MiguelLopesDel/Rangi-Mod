package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.arms.Uproot;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.SelectVariantPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/** While the arms hold a piece of the world, holding B shows what can be done with it; picking one does it at once. */
public class UprootWheelScreen extends RadialWheelScreen {
    private static final Uproot.Fate[] FATES = Uproot.Fate.values();

    public UprootWheelScreen() {
        super(Component.translatable("rangi.uproot.wheel"), ClientUproot.fate());
    }

    private static String key(int index) {
        // (past what can be done with it, a way back to the arms' techniques)
        return index >= FATES.length ? "rangi.legion.techniques" : "rangi.uproot." + FATES[index].name().toLowerCase(Locale.ROOT);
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
        return ClientUproot.fate();
    }

    @Override
    protected void pick(int index) {
        if (index >= FATES.length) {
            // (once this wheel has closed)
            var mc = net.minecraft.client.Minecraft.getInstance();
            mc.tell(() -> mc.setScreen(new VariantWheelScreen(io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS)));
            return;
        }
        RangiNetwork.CHANNEL.sendToServer(new SelectVariantPacket(RangiAbility.ARMS.ordinal(), 400 + index));
    }

    @Override
    protected KeyMapping key() {
        return RangiKeys.CYCLE_MODE;
    }

    @Override
    protected Component header() {
        return Component.translatable("rangi.uproot.wheel").withStyle(s -> s.withColor(RangiAbility.ARMS.color));
    }
}
