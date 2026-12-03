package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;

import java.util.Optional;

/** Amaya wielding the arms: they come out of her, keep her owner, and win for them. */
public record MistressWielder(ArmsMistress mistress) implements ArmsWielder {
    /** Her legion: more arms than a player's. */
    public static final int ARMS = 180;

    @Override
    public LivingEntity body() {
        return mistress;
    }

    /** Her owner while they are about; else the one she keeps in her vale; herself otherwise. */
    @Override
    public LivingEntity guarded() {
        ServerPlayer owner = mistress.owner();
        if (owner != null) return owner;
        ServerPlayer ward = mistress.ward();
        return ward != null ? ward : mistress;
    }

    @Override
    public Optional<ServerPlayer> creditor() {
        return Optional.ofNullable(mistress.owner());
    }

    /**
     * Never herself nor another like her, nor her owner, what is theirs, who rides with them, or a fight of theirs
     * they are winning; nor their team or a creature they named that is no threat, unless it wronged her owner.
     */
    @Override
    public boolean spares(LivingEntity target) {
        if (target == mistress || target instanceof ArmsMistress) return true;
        ServerPlayer owner = mistress.owner();
        if (owner == null) {
            // in her vale, the one she chose to keep, and what is theirs, while she keeps them
            ServerPlayer ward = mistress.ward();
            return ward != null && mistress.bidden() != null && (target == ward
                    || target instanceof OwnableEntity pet && ward.getUUID().equals(pet.getOwnerUUID()));
        }
        if (target == owner || target instanceof OwnableEntity pet && owner.getUUID().equals(pet.getOwnerUUID())
                || target.isPassengerOfSameVehicle(owner) || owner.hasPassenger(target) || mistress.leftToOwner(target)) return true;
        // (their team, and a creature her owner named themselves while it is no threat to them, unless they wronged
        // her owner; a name alone spares nothing, since some foes come into the world named)
        return (owner.isAlliedTo(target) || namedBy(target, owner) && !Legion.threat(this, target)) && !mistress.holdsGrudge(target);
    }

    /** Whether this player named this creature (with a name tag: see Mistress.naming). */
    private static boolean namedBy(LivingEntity target, ServerPlayer owner) {
        var data = target.getPersistentData();
        return target.hasCustomName() && data.hasUUID(io.github.miguellopesdel.rangi.mistress.Mistress.NAMED_BY)
                && owner.getUUID().equals(data.getUUID(io.github.miguellopesdel.rangi.mistress.Mistress.NAMED_BY));
    }

    /** She is told nothing: she sees for herself. */
    @Override
    public void tell(Component message) {
    }

    /** She holds nothing in her own hands while her arms fight. */
    @Override
    public boolean grasps(Entity e) {
        return false;
    }

    @Override
    public int arms() {
        return ARMS;
    }

    /** Hers pass through the world without breaking it; only her blows do. */
    @Override
    public boolean tearsInPassing() {
        return false;
    }

    /** She keeps her owner from every side, not only their back. */
    @Override
    public double guardsAllRound() {
        return Ranges.MISTRESS_GUARD;
    }

    /** How far round her owner she keeps guard (blocks). */

    /** As much as she means to hurt them (one she is only teaching a lesson is never brought low). */
    /** Whatever she has found hard to bring down (see ArmToll.danger); never a player: her lessons stay as they are. */
    @Override
    public boolean relentless(LivingEntity e) {
        return !(e instanceof net.minecraft.world.entity.player.Player) && ArmToll.danger(e) > 0;
    }

    /** Whatever keeps trying to harm her (see ArmsMistress.assailant). */
    @Override
    public boolean marked(LivingEntity e) {
        // in her vale, while she keeps someone, a being in a person's shape is a foe like any monster
        return mistress.assailant(e) || mistress.owner() == null && mistress.bidden() != null
                && (e instanceof net.minecraft.world.entity.player.Player p ? !io.github.miguellopesdel.rangi.mistress.Mistress.person(p)
                : io.github.miguellopesdel.rangi.mistress.mind.Foes.hostile(e));
    }

    @Override
    public float temper(LivingEntity victim, float damage) {
        return mistress.temper(victim, damage);
    }
}
