package io.github.miguellopesdel.rangi.arms;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The last blow recorded on each player, and when. Some attacks never come as a blow at all: they write the
 * player's health down themselves (having only recorded the blow, for the death message); what they
 * recorded is how the arms can tell where such a blow came from, and stand in its way as for any other.
 */
public final class LastBlow {
    private record Blow(DamageSource source, long at) { }

    private static final Map<UUID, Blow> BLOWS = new ConcurrentHashMap<>();

    private LastBlow() {
    }

    public static void note(LivingEntity victim, DamageSource source) {
        if (victim instanceof ServerPlayer player && !player.level().isClientSide)
            BLOWS.put(player.getUUID(), new Blow(source, player.level().getGameTime()));
    }

    /** The blow recorded on them this very tick (null if none). */
    static DamageSource now(ServerPlayer player) {
        Blow b = BLOWS.get(player.getUUID());
        return b != null && b.at() == player.level().getGameTime() ? b.source() : null;
    }

    static void forget(ServerPlayer player) {
        BLOWS.remove(player.getUUID());
    }

    /**
     * A loss of health written straight down, past every blow: true if the arms keep it off (they stand shut
     * about them, or a parrying hand takes the blow it came with), and the write must not happen.
     */
    public static boolean keptOff(ServerPlayer player, float amount) {
        DamageSource source = now(player);
        boolean kept = Legion.shut(player) || source != null && Parry.blocks(player, source, amount);
        if (kept) Warded.blocked(player);
        return kept;
    }
}
