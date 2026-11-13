package io.github.miguellopesdel.rangi.ability;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * The variants (modes) of each ability, in one table: how many there are and what each is
 * called. The variant wheel is built from here, so a new variant only needs its entry in the
 * ability's own enum or mode count plus a name (and optionally a {@code .desc}) in the lang files.
 */
public final class AbilityVariants {
    private AbilityVariants() {
    }

    /** How many variants an ability has (0 or 1: nothing to pick). */
    public static int count(RangiAbility ability) {
        return switch (ability) {
            case COSMIC_EYE -> EyeMode.values().length;
            case HEART -> io.github.miguellopesdel.rangi.heart.Hearts.VARIANTS;
            case LAUNCH -> LaunchMode.values().length;
            case LIMBO -> LimboMode.values().length;
            case POCKET -> io.github.miguellopesdel.rangi.pocket.PocketPowers.VARIANTS;
            case BLACK_HOLE -> io.github.miguellopesdel.rangi.authority.BlackHoles.VARIANTS;
            case PETRIFY -> PetrifyMode.values().length;
            case LAW -> LawRule.values().length;
            case WEIGHT -> io.github.miguellopesdel.rangi.authority.Weight.MODES;
            case SUPREMACY -> io.github.miguellopesdel.rangi.authority.Supremacy.TRAITS;
            case DIVISION -> io.github.miguellopesdel.rangi.authority.Division.MODES;
            case APPROACH -> io.github.miguellopesdel.rangi.authority.Approach.MODES;
            case GERMINATION -> io.github.miguellopesdel.rangi.authority.Germination.MODES;
            case REVELATION -> io.github.miguellopesdel.rangi.revelation.Revelation.MODES;
            case FIRMAMENT -> io.github.miguellopesdel.rangi.firmament.Firmament.MODES;
            case ARMS -> io.github.miguellopesdel.rangi.arms.ManifestArms.MODES;
            default -> 0;
        };
    }

    /** Lang key of a variant's name; its description, if any, is the same key + ".desc". */
    public static String key(RangiAbility ability, int index) {
        return switch (ability) {
            case COSMIC_EYE -> "rangi.eye_mode." + EyeMode.byId(index).name().toLowerCase();
            case HEART -> "rangi.heart_variant." + index;
            case LAUNCH -> "rangi.launch_mode." + LaunchMode.byId(index).name().toLowerCase();
            case LIMBO -> "rangi.limbo_mode." + LimboMode.byId(index).name().toLowerCase();
            case POCKET -> "rangi.pocket_mode." + io.github.miguellopesdel.rangi.pocket.PocketPowers.name(index);
            case BLACK_HOLE -> "rangi.black_hole_mode." + io.github.miguellopesdel.rangi.authority.BlackHoles.name(index);
            case PETRIFY -> "rangi.petrify_mode." + PetrifyMode.byId(index).name().toLowerCase();
            case LAW -> "rangi.law." + LawRule.byId(index).name().toLowerCase();
            case WEIGHT -> "rangi.weight_mode." + index;
            default -> "rangi." + ability.id() + "." + index;
        };
    }

    public static Component name(RangiAbility ability, int index) {
        return Component.translatable(key(ability, index));
    }

    /** Accent colour of a variant (laws have their own; the rest use the ability's). */
    public static int color(RangiAbility ability, int index) {
        return ability == RangiAbility.LAW ? LawRule.byId(index).color : ability.color;
    }

    /** The variant a player has chosen for an ability (server side). */
    public static int current(ServerPlayer player, RangiAbility ability) {
        return switch (ability) {
            case COSMIC_EYE -> RangiPowers.eyeMode(player).ordinal();
            case HEART -> io.github.miguellopesdel.rangi.heart.Hearts.variant(player);
            case LAUNCH -> RangiPowers.launchMode(player).ordinal();
            case PETRIFY -> RangiPowers.petrifyMode(player).ordinal();
            case LAW -> RangiPowers.lawRule(player).ordinal();
            default -> RangiPowers.mode(player, ability);
        };
    }

    /**
     * Picks a variant of the selected ability. It steps through the ability's own cycle until it
     * lands there, so whatever switching does (messages, updating a live domain or ray) still runs.
     */
    public static void select(ServerPlayer player, int index) {
        RangiAbility ability = RangiPowers.selected(player);
        int count = count(ability);
        if (index < 0 || index >= count) {
            return;
        }
        if (ability == RangiAbility.HEART) {
            io.github.miguellopesdel.rangi.heart.Hearts.selectVariant(player, index); // picked directly
            return;
        }
        if (ability == RangiAbility.ARMS) {
            // picked directly: stepping there as B does would, with the legion standing or the hands busy, bid
            // the legion or turn a held thing's fate instead, step after step (and never get there)
            io.github.miguellopesdel.rangi.arms.ManifestArms.selectMode(player, index);
            return;
        }
        for (int guard = 0; guard < count && current(player, ability) != index; guard++) {
            cycle(player, ability);
        }
    }

    /** One step of the ability's own mode cycle (the B key). */
    public static void cycle(ServerPlayer player, RangiAbility ability) {
        switch (ability) {
            case COSMIC_EYE -> CosmicEyeAbility.cycleMode(player);
            case HEART -> io.github.miguellopesdel.rangi.heart.Hearts.cycleMode(player);
            case LAUNCH -> io.github.miguellopesdel.rangi.launch.Launch.cycleMode(player);
            case LIMBO -> io.github.miguellopesdel.rangi.limbo.LimboPowers.cycleMode(player);
            case POCKET -> io.github.miguellopesdel.rangi.pocket.PocketPowers.cycleMode(player);
            case BLACK_HOLE -> io.github.miguellopesdel.rangi.authority.BlackHoles.cycleMode(player);
            case PETRIFY -> io.github.miguellopesdel.rangi.petrify.Petrify.cycleMode(player);
            case LAW -> io.github.miguellopesdel.rangi.law.Laws.cycleRule(player);
            case WEIGHT -> io.github.miguellopesdel.rangi.authority.Weight.cycleMode(player);
            case SUPREMACY -> io.github.miguellopesdel.rangi.authority.Supremacy.cycleMode(player);
            case DIVISION -> io.github.miguellopesdel.rangi.authority.Division.cycleMode(player);
            case APPROACH -> io.github.miguellopesdel.rangi.authority.Approach.cycleMode(player);
            case GERMINATION -> io.github.miguellopesdel.rangi.authority.Germination.cycleMode(player);
            case REVELATION -> io.github.miguellopesdel.rangi.revelation.Revelation.cycleMode(player);
            case FIRMAMENT -> io.github.miguellopesdel.rangi.firmament.Firmament.cycleMode(player);
            case ARMS -> {
                // while the hand holds something, B chooses its fate (what the prospecting arms go after is chosen on their screen);
                // while the legion stands, B bids it
                // (each only in its own technique: in any other, B goes on to the next technique, the legion or the hand
                // going on meanwhile, so another can be used with them)
                int mode = Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), io.github.miguellopesdel.rangi.arms.ManifestArms.MODES);
                boolean legionMode = mode == io.github.miguellopesdel.rangi.arms.ManifestArms.LEGION
                        || mode == io.github.miguellopesdel.rangi.arms.ManifestArms.REARGUARD || mode == io.github.miguellopesdel.rangi.arms.ManifestArms.BEATDOWN;
                // and while the hand or the hands that tear up are busy at all (still reaching, still taking it up), B is
                // theirs, whatever technique is chosen: never a change of technique that would leave them holding on
                if (legionMode && io.github.miguellopesdel.rangi.arms.Legion.active(player)) io.github.miguellopesdel.rangi.arms.Legion.cycle(player);
                else if (io.github.miguellopesdel.rangi.arms.Grasp.busy(player)) io.github.miguellopesdel.rangi.arms.Grasp.cycle(player);
                else if (io.github.miguellopesdel.rangi.arms.Uproot.busy(player)) io.github.miguellopesdel.rangi.arms.Uproot.cycle(player);
                else io.github.miguellopesdel.rangi.arms.ManifestArms.cycleMode(player);
            }
            default -> {
            }
        }
    }
}
