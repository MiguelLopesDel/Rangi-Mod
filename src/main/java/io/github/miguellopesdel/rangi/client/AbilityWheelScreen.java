package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.AbilityGroup;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.SelectAbilityPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;

/** The ability wheel (G): built from the abilities the player holds. */
public class AbilityWheelScreen extends RadialWheelScreen {
    public AbilityWheelScreen() {
        super(Component.translatable("rangi.wheel.title"), ClientAbilityState.groups().indexOf(AbilityGroup.of(ClientAbilityState.selected())));
    }

    private static AbilityGroup at(int index) {
        return ClientAbilityState.groups().get(index);
    }

    @Override
    protected int size() {
        return ClientAbilityState.groups().size();
    }

    @Override
    protected Component shortLabel(int index) {
        return at(index).shortName();
    }

    @Override
    protected Component label(int index) {
        return at(index).displayName();
    }

    @Override
    protected Component description(int index) {
        return at(index).description();
    }

    @Override
    protected int color(int index) {
        return at(index).color();
    }

    @Override
    protected int current() {
        return ClientAbilityState.groups().indexOf(AbilityGroup.of(ClientAbilityState.selected()));
    }

    @Override
    protected void pick(int index) {
        RangiNetwork.CHANNEL.sendToServer(new SelectAbilityPacket(ClientAbilityState.preferred(at(index)).ordinal()));
    }

    @Override
    protected KeyMapping key() {
        return RangiKeys.ABILITY_WHEEL;
    }

    @Override
    protected io.github.miguellopesdel.rangi.ability.RangiAbility guideFor(int index) {
        var groups = ClientAbilityState.groups();
        if (index < 0 || index >= groups.size()) return super.guideFor(index);
        var g = groups.get(index);
        return g.members().contains(ClientAbilityState.selected()) ? ClientAbilityState.selected() : g.members().get(0);
    }
}
