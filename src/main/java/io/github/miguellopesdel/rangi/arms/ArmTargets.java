package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the arms may and may not strike as they strike anything else, told by data (entity type tags), not by
 * name in the code:
 *
 * <ul>
 * <li>{@code rangi:arm_breaks_through}: creatures whose guard turns ordinary blows aside (armour that only
 * gives from behind, at a moment; a body that shrugs off what is not overwhelming) but not the blow of a
 * giant's hand: the arms' blows reach them as blows nothing turns aside, still their owner's kill.</li>
 * <li>{@code rangi:arm_shield_crystals}: things that shield another while they stand. The arms go for them
 * first, and strike them as they are (shaken loose of whatever only lets them be harmed at certain
 * moments): what they shield is left alone while any stands, as its shield holds against them.</li>
 * <li>{@code rangi:arm_crystal_shielded}: what those shield. Once none stands, it is struck as anything
 * is, and whatever shield of its own it has holds as it would.</li>
 * </ul>
 *
 * The arms are not weapons that pass through everything: only what is in these is treated so.
 */
public final class ArmTargets {
    public static final TagKey<EntityType<?>> BREAKS_THROUGH = TagKey.create(Registries.ENTITY_TYPE, Rangi.id("arm_breaks_through"));
    public static final TagKey<EntityType<?>> SHIELD_CRYSTALS = TagKey.create(Registries.ENTITY_TYPE, Rangi.id("arm_shield_crystals"));
    public static final TagKey<EntityType<?>> CRYSTAL_SHIELDED = TagKey.create(Registries.ENTITY_TYPE, Rangi.id("arm_crystal_shielded"));
    /** A blow of the arms that nothing turns aside (for those that turn ordinary blows aside, and only them). */
    public static final ResourceKey<DamageType> ARM_BLOW = ResourceKey.create(Registries.DAMAGE_TYPE, Rangi.id("arm_blow"));
    /** How far about one the shielding things are looked for, when what they shield is near. */
    public static final double CRYSTALS = 160;

    private static final Map<Class<?>, Method> SHAKE_LOOSE = new ConcurrentHashMap<>();

    private ArmTargets() {
    }

    public static boolean breaksThrough(Entity e) {
        return e.getType().is(BREAKS_THROUGH);
    }

    public static boolean crystal(Entity e) {
        return e.getType().is(SHIELD_CRYSTALS);
    }

    public static boolean shielded(Entity e) {
        return e.getType().is(CRYSTAL_SHIELDED);
    }

    /** The blow that reaches what turns ordinary blows aside: from no one in particular (so no guard turns it by where it came from). */
    public static DamageSource blow(ServerLevel level) {
        return new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ARM_BLOW));
    }

    /** Readies a creature for such a blow from an owner: their kill if it dies of it, and set on them for it. */
    public static void credit(ArmsWielder wielder, LivingEntity victim) {
        wielder.creditor().ifPresent(victim::setLastHurtByPlayer);
        if (victim instanceof Mob mob && mob.getTarget() == null) mob.setTarget(wielder.body());
    }

    /** The shielding things standing about a place (none unless what they shield is near too). */
    public static List<Entity> crystalsAbout(ServerLevel level, Vec3 at) {
        AABB near = new AABB(at, at).inflate(CRYSTALS);
        if (level.getEntities((Entity) null, near, ArmTargets::shielded).isEmpty()) return List.of();
        return level.getEntities((Entity) null, near, e -> crystal(e) && e.isAlive() && !e.isRemoved());
    }

    /**
     * A shielding thing struck by a hand: shaken loose first (it may only be harmed at certain moments: the
     * hand makes it one), then struck by its owner.
     */
    public static boolean strikeCrystal(ServerPlayer player, Entity crystal, float amount) {
        return strikeCrystal(new PlayerWielder(player), crystal, amount);
    }

    /** The same, struck by a wielder's arms. */
    public static boolean strikeCrystal(ArmsWielder wielder, Entity crystal, float amount) {
        Method loose = SHAKE_LOOSE.computeIfAbsent(crystal.getClass(), ArmTargets::looseOf);
        if (loose != NO_METHOD) {
            try {
                loose.invoke(crystal);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // (it is struck as it is)
            }
        }
        crystal.invulnerableTime = 0;
        return crystal.hurt(wielder.attack(), amount);
    }

    private static final Method NO_METHOD;

    static {
        try {
            NO_METHOD = Object.class.getMethod("hashCode");
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    /** What makes such a thing open to harm for a moment (a public method taking nothing, named for it), if it has one. */
    private static Method looseOf(Class<?> type) {
        for (Class<?> c = type; c != null && c != Entity.class; c = c.getSuperclass())
            for (String name : new String[]{"destabilize", "destabilise"})
                try {
                    Method m = c.getMethod(name);
                    if (m.getParameterCount() == 0) return m;
                } catch (NoSuchMethodException ignored) {
                    // (not this one)
                }
        return NO_METHOD;
    }
}
