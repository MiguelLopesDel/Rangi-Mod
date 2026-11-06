package io.github.miguellopesdel.rangi.launch;

import io.github.miguellopesdel.rangi.authority.Exclusion;
import io.github.miguellopesdel.rangi.authority.Supremacy;
import io.github.miguellopesdel.rangi.heart.HeartGuard;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraftforge.entity.PartEntity;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How a Launch hit lands. What it throws is out of the flow of time: nothing can slow, deflect
 * or blunt it, it does not rub against what it meets, it perforates. No resistance can resist it,
 * physically. And it goes through the body it strikes: a hole torn right through is a grave wound
 * for any creature, however tough. So every blow carries two things, landing whole:
 * <pre>
 *   damage = (2 + E)                         its physics, the energy it carries
 *          + PERFORATION * maximum health    the body it perforates
 * </pre>
 * <ul>
 *   <li>armour, enchantments, effects and damage events are already bypassed by the damage type
 *       (see ModDamageTypes.OUT_OF_TIME);</li>
 *   <li>defences that live in the creature's own code, beyond any damage tag or event (a boss
 *       that only takes blows from behind or in a window, energy shields, hit cooldowns, damage
 *       caps per phase), do not hold either: if its hurt() refuses or cuts the blow, the rest of
 *       it is applied to its health directly;</li>
 *   <li>shields kept as a value on the entity (some modded bosses and their crystals)
 *       are broken first;</li>
 *   <li>things that are not creatures but can be struck (crystals, end crystals) are struck too.</li>
 * </ul>
 * It is a blow, not an execution: a creature that survives it survives, and one that would die
 * still gets every way out of death it has (a totem of undying, a mod reviving it through the
 * death event). Two things alone still stand in its way: an excluded entity is out of the world
 * entirely, and superior defence (Supremacy) over the attacker is absolute. The Heart can
 * shield its owner or transfer the blow to its bearers.
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = io.github.miguellopesdel.rangi.Rangi.MOD_ID)
public final class OutOfTime {
    /** Per class: its "setShieldPower(float)", if it has one (a soft link to mods that keep shields). */
    private static final ConcurrentHashMap<Class<?>, Optional<Method>> SHIELDS = new ConcurrentHashMap<>();
    /** The creature being struck right now, and whether death came for it during the blow. */
    private static Entity watching;
    private static boolean deathCame;

    /** Share of a creature's maximum health a perforating blow takes, on top of its physics. */
    public static final float PERFORATION = 0.4F;

    private OutOfTime() {
    }

    /** Whether a Launch hit can strike this (creatures, and things that can be struck such as crystals). */
    public static boolean strikable(Entity e) {
        if (!e.isAlive() || e.isSpectator() || e instanceof LaunchedObjectEntity || e instanceof ItemEntity || e instanceof Projectile) {
            return false;
        }
        return e instanceof LivingEntity || e instanceof PartEntity<?> || e.isPickable() && e.isAttackable();
    }

    /** The creature a hit on this belongs to (a boss's body part is the boss). */
    public static Entity owner(Entity e) {
        return e instanceof PartEntity<?> part && part.getParent() != null ? part.getParent() : e;
    }

    /** The whole blow a creature takes: the physics plus the perforation of its body. */
    public static float blow(LivingEntity target, float physical) {
        return (float) Math.min(Float.MAX_VALUE, (double) physical + PERFORATION * target.getMaxHealth());
    }

    /** Lands an out-of-time hit on {@code hit}. Returns whether it struck. */
    public static boolean strike(Entity hit, DamageSource source, float physical) {
        Entity target = owner(hit);
        if (target == null || !target.isAlive() || target.level().isClientSide() || Exclusion.excluded(target)) {
            return false;
        }
        Entity attacker = source.getEntity();
        if (attacker != null) {
            Supremacy.Bond theirs = Supremacy.bond(target.getUUID(), attacker.getUUID());
            if (theirs != null && theirs.trait == Supremacy.DEFENSE) {
                return false; // superior defence over the attacker is absolute
            }
        }
        breakShield(target);
        if (!(target instanceof LivingEntity living)) {
            target.invulnerableTime = 0;
            hit.hurt(source, physical); // a crystal: with its shield gone, it shatters
            return true;
        }
        boolean heartProtected = living instanceof net.minecraft.server.level.ServerPlayer player
                && io.github.miguellopesdel.rangi.heart.HeartEvents.protects(player);
        float amount = blow(living, physical);
        if (attacker instanceof Player player) {
            living.setLastHurtByPlayer(player);
        }
        float before = living.getHealth();
        living.invulnerableTime = 0;
        Entity outer = watching;
        boolean outerDeath = deathCame;
        watching = living;
        deathCame = false;
        boolean saved;
        try {
            hit.hurt(source, amount); // through the part that was hit: bosses route their own damage
        } finally {
            saved = deathCame;
            watching = outer;
            deathCame = outerDeath;
        }
        // A redirected blow already landed on its bearers; never apply it to the owner again.
        if (heartProtected) return true;
        // Its visible health is only a gauge; hurt() already wounded the actual living seed.
        if (living instanceof io.github.miguellopesdel.rangi.germination.AncestralEntity spirit && spirit.avatar()) return true;
        float left = before - amount;
        if (!living.isAlive() || living.getHealth() <= Math.max(0.0F, left)) {
            return true; // it took the whole blow (or more) the ordinary way
        }
        if (saved) {
            return true; // death came for it, and something saved it (a totem, a revival): so be it
        }
        // its own hurt() refused or cut the blow: nothing alters what is out of time
        if (left > 0.0F) {
            HeartGuard.absolute(() -> living.setHealth(left));
        } else if (!((io.github.miguellopesdel.rangi.mixin.LivingEntityInvoker) living).rangi$checkTotemDeathProtection(source)) {
            // a lethal blow: its totem, if it has one, still saves it; and dying goes through the
            // death event, so whatever revives it there still can
            HeartGuard.absolute(() -> living.setHealth(0.0F));
            living.die(source);
        }
        return true;
    }

    /** A totem used during the blow: death came, and was turned away. */
    @net.minecraftforge.eventbus.api.SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onTotem(net.minecraftforge.event.entity.living.LivingUseTotemEvent event) {
        if (event.getEntity() == watching) {
            deathCame = true;
        }
    }

    /** Death reached it during the blow (whether or not something then revived it). */
    @net.minecraftforge.eventbus.api.SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST, receiveCanceled = true)
    public static void onDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity() == watching) {
            deathCame = true;
        }
    }

    /** Breaks a shield kept as a value on the entity (if its class has one). */
    private static void breakShield(Entity target) {
        Optional<Method> setter = SHIELDS.computeIfAbsent(target.getClass(), OutOfTime::findShield);
        if (setter.isEmpty()) {
            return;
        }
        try {
            setter.get().invoke(target, 0.0F);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // a shield we cannot reach: the blow still lands through hurt() and the fallback
        }
    }

    private static Optional<Method> findShield(Class<?> type) {
        for (Class<?> c = type; c != null && c != Entity.class; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod("setShieldPower", float.class);
                m.setAccessible(true);
                return Optional.of(m);
            } catch (NoSuchMethodException | RuntimeException ignored) {
                // keep looking up the hierarchy
            }
        }
        return Optional.empty();
    }
}
