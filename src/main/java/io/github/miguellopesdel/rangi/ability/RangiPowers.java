package io.github.miguellopesdel.rangi.ability;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;

/**
 * Stores Rangi's abilities on the player. Lives under Forge's "PlayerPersisted" tag,
 * so it survives death and respawn.
 */
public final class RangiPowers {
    private static final String ROOT = "rangi";
    private static final String HAS_POWER = "power";
    private static final String EYE_MODE = "eyeMode";
    private static final String SELECTED = "selected";
    private static final String HEART_MODE = "heartMode";
    private static final String LAUNCH_MODE = "launchMode";
    private static final String TIME_FLIGHT = "timeFlight";
    private static final String PETRIFY_MODE = "petrifyMode";
    private static final String LAW_RULE = "lawRule";
    /** Bit mask of abilities granted one by one (e.g. by a Black Heart), apart from the full power. */
    private static final String GRANTED = "granted";
    private static final String FRAGMENTS = "soulFragments";

    private RangiPowers() {
    }

    /** Holds any of Rangi's power: all of it, or some abilities granted one by one. */
    public static boolean has(Player player) {
        return full(player) || read(player).getInt(GRANTED) != 0;
    }

    /** Holds the whole power (every ability). */
    public static boolean full(Player player) {
        return read(player).getBoolean(HAS_POWER);
    }

    /** May use this ability. */
    public static boolean can(Player player, RangiAbility ability) {
        return (grantedMask(player) & (1 << ability.ordinal())) != 0;
    }

    /** Abilities the player may use, as a bit mask over {@link RangiAbility} ordinals. */
    public static int grantedMask(Player player) {
        return full(player) ? (1 << RangiAbility.values().length) - 1 : read(player).getInt(GRANTED);
    }

    /** Grants these abilities (without the rest of the power); returns whether any was new. */
    public static boolean grant(Player player, RangiAbility... abilities) {
        CompoundTag tag = read(player);
        int before = tag.getInt(GRANTED), mask = before;
        for (RangiAbility a : abilities) {
            mask |= 1 << a.ordinal();
        }
        tag.putInt(GRANTED, mask);
        write(player, tag);
        return mask != before && !full(player);
    }

    /** Black soul fragments this player has taken from black-hearted creatures. */
    public static int fragments(Player player) {
        return read(player).getInt(FRAGMENTS);
    }

    public static void addFragment(Player player) {
        CompoundTag tag = read(player);
        tag.putInt(FRAGMENTS, tag.getInt(FRAGMENTS) + 1);
        write(player, tag);
    }

    /**
     * The power is gone: whatever of it still guards this player ends with it (a body held in
     * time, a domain of laws, ranks and superiorities claimed). Hearts planted in others are not
     * pulled out: they lie dormant, guarding no one, until the Heart comes back.
     */
    private static void lost(net.minecraft.server.level.ServerPlayer player) {
        io.github.miguellopesdel.rangi.launch.BodyLock.release(player);
        io.github.miguellopesdel.rangi.law.Laws.forget(player);
        io.github.miguellopesdel.rangi.authority.Hierarchy.forget(player.getUUID());
        io.github.miguellopesdel.rangi.authority.Supremacy.forget(player.getUUID());
    }

    public static void set(Player player, boolean value) {
        CompoundTag tag = read(player);
        tag.putBoolean(HAS_POWER, value);
        if (!value) {
            tag.remove(GRANTED); // taking the power takes all of it
        }
        write(player, tag);
        if (!value && player instanceof net.minecraft.server.level.ServerPlayer sp) {
            lost(sp);
        }
    }

    public static EyeMode eyeMode(Player player) {
        return EyeMode.byId(read(player).getInt(EYE_MODE));
    }

    public static void setEyeMode(Player player, EyeMode mode) {
        CompoundTag tag = read(player);
        tag.putInt(EYE_MODE, mode.ordinal());
        write(player, tag);
    }

    public static RangiAbility selected(Player player) {
        return RangiAbility.byId(read(player).getInt(SELECTED));
    }

    public static void select(Player player, RangiAbility ability) {
        CompoundTag tag = read(player);
        tag.putInt(SELECTED, ability.ordinal());
        write(player, tag);
    }

    public static HeartMode heartMode(Player player) {
        return HeartMode.byId(read(player).getInt(HEART_MODE));
    }

    public static void setHeartMode(Player player, HeartMode mode) {
        CompoundTag tag = read(player);
        tag.putInt(HEART_MODE, mode.ordinal());
        write(player, tag);
    }

    public static LaunchMode launchMode(Player player) {
        return LaunchMode.byId(read(player).getInt(LAUNCH_MODE));
    }

    public static void setLaunchMode(Player player, LaunchMode mode) {
        CompoundTag tag = read(player);
        tag.putInt(LAUNCH_MODE, mode.ordinal());
        write(player, tag);
    }

    public static PetrifyMode petrifyMode(Player player) {
        return PetrifyMode.byId(read(player).getInt(PETRIFY_MODE));
    }

    public static void setPetrifyMode(Player player, PetrifyMode mode) {
        CompoundTag tag = read(player);
        tag.putInt(PETRIFY_MODE, mode.ordinal());
        write(player, tag);
    }

    public static LawRule lawRule(Player player) {
        return LawRule.byId(read(player).getInt(LAW_RULE));
    }

    public static void setLawRule(Player player, LawRule rule) {
        CompoundTag tag = read(player);
        tag.putInt(LAW_RULE, rule.ordinal());
        write(player, tag);
    }

    /** Generic mode of an ability that has one (newer abilities keep theirs here). */
    public static int mode(Player player, RangiAbility ability) {
        return read(player).getInt("mode_" + ability.id());
    }

    public static void setMode(Player player, RangiAbility ability, int mode) {
        CompoundTag tag = read(player);
        tag.putInt("mode_" + ability.id(), mode);
        write(player, tag);
    }

    /** Flight granted by the Launch ability (so we only ever take back what we gave). */
    public static boolean timeFlight(Player player) {
        return read(player).getBoolean(TIME_FLIGHT);
    }

    public static void setTimeFlight(Player player, boolean on) {
        CompoundTag tag = read(player);
        tag.putBoolean(TIME_FLIGHT, on);
        write(player, tag);
    }

    private static CompoundTag read(Player player) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound(ROOT);
    }

    private static void write(Player player, CompoundTag tag) {
        CompoundTag persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        persisted.put(ROOT, tag);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }
}
