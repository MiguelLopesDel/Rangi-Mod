package io.github.miguellopesdel.rangi.arms;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;

import java.util.Optional;

/** A player wielding the arms: they come out of them, keep them, and win for them. */
public record PlayerWielder(ServerPlayer player) implements ArmsWielder {
    @Override
    public LivingEntity body() {
        return player;
    }

    @Override
    public LivingEntity guarded() {
        return player;
    }

    @Override
    public Optional<ServerPlayer> creditor() {
        return Optional.of(player);
    }

    /** Never the player themselves, nor what is theirs. */
    @Override
    public boolean spares(LivingEntity target) {
        return target == player || target instanceof OwnableEntity own && player.getUUID().equals(own.getOwnerUUID());
    }

    @Override
    public void tell(Component message) {
        player.displayClientMessage(message, true);
    }

    @Override
    public boolean grasps(Entity e) {
        return Grasp.holds(player, e);
    }

    @Override
    public int arms() {
        return Legion.COUNT;
    }

    @Override
    public boolean tearsInPassing() {
        return true;
    }

    /** A player's arms keep their back only. */
    @Override
    public double guardsAllRound() {
        return 0;
    }

    /** Every blow lands whole. */
    @Override
    public float temper(LivingEntity victim, float damage) {
        return damage;
    }
}
