package io.github.miguellopesdel.rangi.ability;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Presentation groups keep the existing ability IDs, grants and saved modes intact. */
public enum AbilityGroup {
    COSMIC_EYE(RangiAbility.COSMIC_EYE),
    HEART(RangiAbility.HEART),
    TIME_STOP(RangiAbility.LAUNCH, RangiAbility.PERSISTENCE),
    LIMBO(RangiAbility.LIMBO),
    PETRIFY(RangiAbility.PETRIFY),
    POCKET(RangiAbility.POCKET),
    LAW(RangiAbility.LAW),
    SPACE(RangiAbility.APPROACH, RangiAbility.PASSAGE, RangiAbility.PRISON, RangiAbility.PATH),
    JUDGMENT(RangiAbility.HIERARCHY, RangiAbility.SUPREMACY, RangiAbility.SENTENCE, RangiAbility.EXCLUSION),
    MATTER(RangiAbility.WEIGHT, RangiAbility.DIVISION, RangiAbility.GERMINATION),
    BLACK_HOLE(RangiAbility.BLACK_HOLE),
    REVELATION(RangiAbility.REVELATION),
    FIRMAMENT(RangiAbility.FIRMAMENT),
    ARMS(RangiAbility.ARMS);

    private final List<RangiAbility> members;

    AbilityGroup(RangiAbility... members) {
        this.members = List.of(members);
    }

    public List<RangiAbility> members() { return members; }
    public boolean combined() { return members.size() > 1; }
    public int color() { return members.get(0).color; }
    public String id() { return name().toLowerCase(Locale.ROOT); }
    public Component displayName() {
        return combined() ? Component.translatable("rangi.group." + id()) : members.get(0).displayName();
    }
    public Component shortName() { return combined() ? displayName() : members.get(0).shortName(); }
    public Component description() {
        return combined() ? Component.translatable("rangi.group." + id() + ".desc") : members.get(0).description();
    }
    public static AbilityGroup of(RangiAbility ability) {
        return switch (ability) {
            case COSMIC_EYE -> COSMIC_EYE;
            case HEART -> HEART;
            case LAUNCH, PERSISTENCE -> TIME_STOP;
            case LIMBO -> LIMBO;
            case PETRIFY -> PETRIFY;
            case POCKET -> POCKET;
            case LAW -> LAW;
            case APPROACH, PASSAGE, PRISON, PATH -> SPACE;
            case HIERARCHY, SUPREMACY, SENTENCE, EXCLUSION -> JUDGMENT;
            case WEIGHT, DIVISION, GERMINATION -> MATTER;
            case BLACK_HOLE -> BLACK_HOLE;
            case REVELATION -> REVELATION;
            case FIRMAMENT -> FIRMAMENT;
            case ARMS -> ARMS;
        };
    }
    public static boolean granted(int mask, RangiAbility ability) {
        return (mask & (1 << ability.ordinal())) != 0;
    }
    public static List<AbilityGroup> available(int mask) {
        return Arrays.stream(values()).filter(g -> g.members.stream().anyMatch(a -> granted(mask, a))).toList();
    }

    /** A concrete executable ability and its own mode, never a new persisted ability ID. */
    public record Choice(RangiAbility ability, int mode) { }

    public List<Choice> choices(int mask) {
        List<Choice> choices = new ArrayList<>();
        for (RangiAbility ability : members) if (granted(mask, ability)) {
            for (int mode = 0; mode < Math.max(1, AbilityVariants.count(ability)); mode++) {
                choices.add(new Choice(ability, mode));
            }
        }
        return List.copyOf(choices);
    }

    /** Validate the whole request before changing either the selected ability or its mode. */
    public static boolean validChoice(int mask, int abilityId, int mode) {
        if (abilityId < 0 || abilityId >= RangiAbility.values().length) return false;
        RangiAbility ability = RangiAbility.values()[abilityId];
        return granted(mask, ability) && mode >= 0 && mode < Math.max(1, AbilityVariants.count(ability));
    }

    public static boolean select(ServerPlayer player, int abilityId, int mode) {
        if (!validChoice(RangiPowers.grantedMask(player), abilityId, mode)) return false;
        RangiAbility ability = RangiAbility.values()[abilityId];
        RangiPowers.select(player, ability);
        if (AbilityVariants.count(ability) > 0) AbilityVariants.select(player, mode);
        return true;
    }

    /** A short B tap advances through every unlocked technique in the current group. */
    public static void cycle(ServerPlayer player) {
        RangiAbility selected = RangiPowers.selected(player);
        AbilityGroup group = of(selected);
        if (!group.combined()) {
            AbilityVariants.cycle(player, selected);
            return;
        }
        List<Choice> choices = group.choices(RangiPowers.grantedMask(player));
        if (choices.isEmpty()) return;
        int current = choices.indexOf(new Choice(selected, AbilityVariants.current(player, selected)));
        Choice next = choices.get((current + 1) % choices.size());
        select(player, next.ability.ordinal(), next.mode);
        player.displayClientMessage(next.ability.displayName(), true);
    }
}
