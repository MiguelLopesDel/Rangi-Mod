package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.arms.Prospect;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.SelectVariantPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;

/** While the prospecting hand is at work, holding B shows what it can go after: what one looks at, or an ore. */
public class ProspectWheelScreen extends RadialWheelScreen {
    public ProspectWheelScreen() {
        super(Component.translatable("rangi.prospect.wheel"), ClientProspect.chosen());
    }

    @Override
    protected int size() {
        return 1 + Prospect.PRESETS.size();
    }

    @Override
    protected Component shortLabel(int index) {
        return label(index);
    }

    @Override
    protected Component label(int index) {
        return index == 0 ? Component.translatable("rangi.prospect.look") : Prospect.FACES.get(index - 1).getName();
    }

    @Override
    protected Component description(int index) {
        return index == 0 ? Component.translatable("rangi.prospect.look.desc") : Component.translatable("rangi.prospect.ore.desc", label(index));
    }

    @Override
    protected int color(int index) {
        return RangiAbility.ARMS.color;
    }

    @Override
    protected int current() {
        return ClientProspect.chosen();
    }

    @Override
    protected void pick(int index) {
        RangiNetwork.CHANNEL.sendToServer(new SelectVariantPacket(RangiAbility.ARMS.ordinal(), 300 + index));
    }

    @Override
    protected KeyMapping key() {
        return RangiKeys.CYCLE_MODE;
    }

    @Override
    protected Component header() {
        return Component.translatable("rangi.prospect.wheel").withStyle(s -> s.withColor(RangiAbility.ARMS.color));
    }
}
