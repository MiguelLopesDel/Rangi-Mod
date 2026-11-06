package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.ability.AbilityVariants;
import io.github.miguellopesdel.rangi.ability.AbilityGroup;
import java.util.List;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.SelectVariantPacket;
import net.minecraft.client.KeyMapping;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

/** The B wheel lists all unlocked techniques and modes belonging to the selected group. */
public class VariantWheelScreen extends RadialWheelScreen {
    private final AbilityGroup group;
    private final List<AbilityGroup.Choice> choices;

    public VariantWheelScreen(RangiAbility ability) {
        super(Component.translatable("rangi.wheel.variants", AbilityGroup.of(ability).displayName()), indexOf(ability));
        group = AbilityGroup.of(ability);
        choices = group.choices(ClientAbilityState.grantedMask());
    }

    private static int indexOf(RangiAbility ability) {
        return AbilityGroup.of(ability).choices(ClientAbilityState.grantedMask())
                .indexOf(new AbilityGroup.Choice(ability, currentOf(ability)));
    }

    /** The variant in effect, as the server last told this client. */
    public static int currentOf(RangiAbility ability) {
        return switch (ability) {
            case COSMIC_EYE -> ClientAbilityState.eyeMode().ordinal();
            case HEART -> switch (ClientAbilityState.mode(ability)) {
                case 1 -> 2;
                case 2 -> 3;
                case 3 -> 4;
                default -> ClientAbilityState.heartMode().ordinal();
            };
            case LAUNCH -> ClientAbilityState.launchMode().ordinal();
            case PETRIFY -> ClientAbilityState.petrifyMode().ordinal();
            case LAW -> ClientAbilityState.lawRule().ordinal();
            default -> ClientAbilityState.mode(ability);
        };
    }

    @Override
    protected int size() {
        return choices.size();
    }

    @Override
    protected Component shortLabel(int index) {
        AbilityGroup.Choice choice = choices.get(index);
        RangiAbility ability = choice.ability();
        if (AbilityVariants.count(ability) < 2) return ability.shortName();
        String key = AbilityVariants.key(ability, choice.mode()) + ".short";
        Component variant = Language.getInstance().has(key) ? Component.translatable(key) : AbilityVariants.name(ability, choice.mode());
        // Sectors have only two lines: an ability prefix can hide the technique entirely.
        return variant;
    }

    @Override
    protected Component label(int index) {
        AbilityGroup.Choice choice = choices.get(index);
        Component name = choice.ability().shortName();
        if (AbilityVariants.count(choice.ability()) < 2) return name;
        Component variant = AbilityVariants.name(choice.ability(), choice.mode());
        return group.combined() && choice.ability() != RangiAbility.LAUNCH ? name.copy().append("\n").append(variant) : variant;
    }

    @Override
    protected Component description(int index) {
        AbilityGroup.Choice choice = choices.get(index);
        String key = AbilityVariants.key(choice.ability(), choice.mode()) + ".desc";
        return Language.getInstance().has(key) ? Component.translatable(key) : choice.ability().description();
    }

    @Override
    protected int color(int index) {
        AbilityGroup.Choice choice = choices.get(index);
        return AbilityVariants.color(choice.ability(), choice.mode());
    }

    @Override
    protected int current() {
        RangiAbility selected = ClientAbilityState.selected();
        return choices.indexOf(new AbilityGroup.Choice(selected, currentOf(selected)));
    }

    @Override
    protected void pick(int index) {
        AbilityGroup.Choice choice = choices.get(index);
        RangiNetwork.CHANNEL.sendToServer(new SelectVariantPacket(choice.ability().ordinal(), choice.mode()));
    }

    @Override
    protected KeyMapping key() {
        return RangiKeys.CYCLE_MODE;
    }

    @Override
    protected Component header() {
        return Component.translatable("rangi.wheel.variants", group.displayName()).withStyle(s -> s.withColor(group.color()));
    }
}
