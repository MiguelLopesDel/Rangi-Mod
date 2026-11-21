package io.github.miguellopesdel.rangi.arms;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.Optional;
import java.util.UUID;

/**
 * Whoever the arms of shadow belong to: where they come out of, whom they keep, whose the kills are.
 * The arms themselves (the legion, the screen, the blows and what is won by them) are the same for
 * every wielder; only what differs between wielders is asked of it here.
 */
public sealed interface ArmsWielder permits PlayerWielder, MistressWielder {
    /** The one the arms come out of: they stand behind it, turn with it and keep about it. */
    LivingEntity body();

    /** The one the arms keep: what comes at them is thrown off, and their back is kept. */
    LivingEntity guarded();

    /** The player a kill counts for (and the loot goes to), if any: absent, the blows are the body's own. */
    Optional<ServerPlayer> creditor();

    /** Whether the arms must never harm this one. */
    boolean spares(LivingEntity target);

    /** Something the wielder is told, if they can be told anything. */
    void tell(Component message);

    /** Whether the wielder's own hand (not one of the arms) holds this. */
    boolean grasps(Entity e);

    /** How many arms their legion has. */
    int arms();

    /**
     * Whether their arms break whatever they pass through, just by being out and moving. Blows that break the
     * ground on purpose (a slam, a pit, tearing the world apart) break it whatever this says.
     */
    boolean tearsInPassing();

    /**
     * How far round the one they keep their arms keep guard (blocks), keeping their back: only behind them (0), or
     * all round them, that far.
     */
    double guardsAllRound();

    /** How much of a blow of so much their arms let land on this one (less, to spare a life they will not take). */
    float temper(LivingEntity victim, float damage);

    /** Whether they have marked this one a foe of their own, though it is neither hostile nor set on them. */
    default boolean marked(LivingEntity e) {
        return false;
    }

    /**
     * Whether they are relentless with this one: hard to bring down, so it is fought as fiercely as they can, never
     * let be for taking no harm a while, and kept after further.
     */
    default boolean relentless(LivingEntity e) {
        return false;
    }

    default ServerLevel level() {
        return (ServerLevel) body().level();
    }

    default UUID id() {
        return body().getUUID();
    }

    /** What an arm's blow is: the creditor's own attack when there is one, the body's otherwise. */
    default DamageSource attack() {
        return creditor().map(p -> p.damageSources().playerAttack(p))
                .orElseGet(() -> body().damageSources().mobAttack(body()));
    }
}
