package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.arms.Legion;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.SelectVariantPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * While the legion stands, holding B shows its orders in place of the arms' techniques: the same
 * wheel, so one goes straight to the order wanted, past none of the others.
 */
public class LegionWheelScreen extends RadialWheelScreen {
    private static final Legion.Behavior[] ORDERS = Legion.Behavior.values();

    public LegionWheelScreen() {
        super(Component.translatable("rangi.legion.wheel"), ClientLegion.ownBehavior());
    }

    /** Past the orders, a way back to the arms' techniques (another one used with the legion standing). */
    private static String key(int index) {
        return index >= ORDERS.length ? "rangi.legion.techniques" : "rangi.legion." + ORDERS[index].name().toLowerCase(Locale.ROOT);
    }

    @Override
    protected int size() {
        return ORDERS.length + 1;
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
        return ClientLegion.ownBehavior();
    }

    @Override
    protected void pick(int index) {
        if (index >= ORDERS.length) {
            // (once this wheel has closed)
            var mc = net.minecraft.client.Minecraft.getInstance();
            mc.tell(() -> mc.setScreen(new VariantWheelScreen(io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS)));
            return;
        }
        RangiNetwork.CHANNEL.sendToServer(new SelectVariantPacket(RangiAbility.ARMS.ordinal(), SelectVariantPacket.LEGION_ORDERS + index));
    }

    @Override
    protected KeyMapping key() {
        return RangiKeys.CYCLE_MODE;
    }

    @Override
    protected Component header() {
        return Component.translatable("rangi.legion.wheel").withStyle(s -> s.withColor(RangiAbility.ARMS.color));
    }
}
