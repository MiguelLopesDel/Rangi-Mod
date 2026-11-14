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
    /** Abilities taken from the Rangi one by one (who is the Rangi still, holding the rest). */
    private static final String WITHHELD = "withheld";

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
        return full(player) ? ((1 << RangiAbility.values().length) - 1) & ~read(player).getInt(WITHHELD) : read(player).getInt(GRANTED);
    }

    /**
     * Why this ability may not be granted to this player on its own (null if it may): it is the Rangi's alone,
     * or the arms already have their one bearer.
     */
    public static net.minecraft.network.chat.Component refusal(Player player, RangiAbility ability) {
        if (full(player) || !(player instanceof net.minecraft.server.level.ServerPlayer sp)) return null;
        if (Holders.rangiOnly(ability)) return net.minecraft.network.chat.Component.translatable("rangi.command.rangi_only", ability.displayName());
        if (ability == RangiAbility.ARMS) {
            java.util.UUID bearer = Holders.get(sp.server).arms();
            if (bearer != null && !bearer.equals(sp.getUUID()))
                return net.minecraft.network.chat.Component.translatable("rangi.command.arms_taken", Holders.name(sp.server, bearer));
        }
        return null;
    }

    /** Grants these abilities (without the rest of the power); returns whether any was new. */
    public static boolean grant(Player player, RangiAbility... abilities) {
        CompoundTag tag = read(player);
        if (full(player)) { // (to the Rangi: given back what was taken)
            int withheld = tag.getInt(WITHHELD), now = withheld;
            for (RangiAbility a : abilities) now &= ~(1 << a.ordinal());
            tag.putInt(WITHHELD, now);
            write(player, tag);
            return now != withheld;
        }
        int before = tag.getInt(GRANTED), mask = before;
        for (RangiAbility a : abilities) {
            if (refusal(player, a) != null) continue; // (the Rangi's alone, or the arms another's)
            mask |= 1 << a.ordinal();
        }
        tag.putInt(GRANTED, mask);
        write(player, tag);
        if ((mask & ~before & 1 << RangiAbility.ARMS.ordinal()) != 0 && player instanceof net.minecraft.server.level.ServerPlayer sp)
            Holders.get(sp.server).setArms(sp.getUUID());
        return mask != before;
    }

    /**
     * Takes these abilities away, leaving the rest (one who held the whole power keeps every other ability,
     * one by one); returns whether any was held. What guards them through an ability taken ends with it.
     */
    public static boolean revoke(Player player, RangiAbility... abilities) {
        int before = grantedMask(player), mask = before;
        for (RangiAbility a : abilities) mask &= ~(1 << a.ordinal());
        if (mask == before) return false;
        CompoundTag tag = read(player);
        if (tag.getBoolean(HAS_POWER)) { // (from the Rangi: withheld, who is the Rangi still)
            int withheld = tag.getInt(WITHHELD);
            for (RangiAbility a : abilities) withheld |= 1 << a.ordinal();
            tag.putInt(WITHHELD, withheld);
        } else {
            if (mask == 0) tag.remove(GRANTED);
            else tag.putInt(GRANTED, mask);
            if ((before & ~mask & 1 << RangiAbility.ARMS.ordinal()) != 0 && player instanceof net.minecraft.server.level.ServerPlayer sp
                    && sp.getUUID().equals(Holders.get(sp.server).arms())) Holders.get(sp.server).setArms(null);
        }
        write(player, tag);
        if (player instanceof net.minecraft.server.level.ServerPlayer sp) {
            java.util.List<RangiAbility> gone = java.util.List.of(abilities);
            if (gone.contains(RangiAbility.LAUNCH)) io.github.miguellopesdel.rangi.launch.BodyLock.release(sp);
            if (gone.contains(RangiAbility.LAW)) io.github.miguellopesdel.rangi.law.Laws.forget(sp);
            if (gone.contains(RangiAbility.HIERARCHY)) io.github.miguellopesdel.rangi.authority.Hierarchy.forget(sp.getUUID());
            if (gone.contains(RangiAbility.SUPREMACY)) io.github.miguellopesdel.rangi.authority.Supremacy.forget(sp.getUUID());
        }
        return true;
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

    /**
     * The whole power given or taken. There is one Rangi: given while another is, nothing changes (false).
     * Taking it takes all of it (arms held on one's own too).
     */
    public static boolean set(Player player, boolean value) {
        if (player instanceof net.minecraft.server.level.ServerPlayer sp) {
            Holders h = Holders.get(sp.server);
            java.util.UUID id = sp.getUUID();
            if (value && h.rangi() != null && !h.rangi().equals(id)) return false;
            if (value) {
                h.setRangi(id);
                io.github.miguellopesdel.rangi.limbo.LimboRealmData.passTo(sp);
                // (the bearer of the arms become the Rangi: the arms' place is free for another)
                if (id.equals(h.arms())) h.setArms(null);
            } else {
                if (id.equals(h.rangi())) h.setRangi(null);
                if (id.equals(h.arms())) h.setArms(null);
            }
        }
        CompoundTag tag = read(player);
        tag.putBoolean(HAS_POWER, value);
        tag.remove(WITHHELD);
        if (!value) {
            tag.remove(GRANTED); // taking the power takes all of it
        }
        write(player, tag);
        if (!value && player instanceof net.minecraft.server.level.ServerPlayer sp) {
            lost(sp);
        }
        return true;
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
