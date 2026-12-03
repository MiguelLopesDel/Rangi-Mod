package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * An arm's blow is a share of a creature's life, and it takes that share whatever the creature keeps its life in
 * or lets through. Blows are sized by the game's maximum life, but some creatures keep a far greater life of
 * their own (seen in their health, never in their maximum): the most life a creature was seen with stands for
 * its maximum. And some let through only part of what strikes them: how much of the last blow came off is
 * learnt, and the next is dealt so its share comes off. A creature's own windows of taking no harm, its limits
 * on a single blow and its healing still hold. Players are struck as dealt: their lessons stay as light as meant.
 *
 * <p>A creature that turns aside blows credited to a player (some take no harm whose striker is one) is struck
 * after by the arms' own blow, from no one in particular. And one that is whole again blow after blow (healed
 * to its full life between them) is first tested, then finished, by her (see finish). Server thread only.
 */
public final class ArmToll {
    /** The least share of a blow a creature is believed to let through: no blow is dealt more than a thousandfold. */
    static final float LEAST = 1e-3F;

    private static final Map<LivingEntity, Float> MOST = new WeakHashMap<>(), TAKES = new WeakHashMap<>();
    private static final Map<LivingEntity, Boolean> REFUSES_CREDIT = new WeakHashMap<>();
    private static final Map<LivingEntity, Whole> WHOLE = new WeakHashMap<>();
    private static final Map<LivingEntity, Measure> MEASURE = new WeakHashMap<>();

    /** How long a creature takes to fall, at the rate it is brought down now, below which it is no danger, or a dire one (ticks). */
    static final double TOUGH = 200, DIRE = 1200;
    /** How much a new reading counts against what was learnt (the rest is what was learnt). */
    static final float LEARN = .5F;

    /**
     * What is learnt of a creature, blow after blow: its life after the last blow and when; how much it heals in a
     * tick; how long between the blows it lets take life (its windows of taking none); and how much one takes.
     */
    static final class Measure {
        float after = Float.NaN, regen, bite;
        long at = Long.MIN_VALUE, bitAt = Long.MIN_VALUE;
        float window = 1;
        int readings;
    }

    /** Blows in a row it is found whole again after before she tests it. */
    static final int RESTORES = 5;

    /** What her next blow on a creature that will not stay hurt is: none, a test (98%), or the end (110%). */
    enum Finish {
        NONE(0), TEST(.98F), END(1.10F);

        /** The share of its life the blow takes. */
        final float share;

        Finish(float share) {
            this.share = share;
        }
    }

    /** How often a creature was found whole again after a blow of hers landed, and whether she has tested it. */
    static final class Whole {
        int restores;
        boolean tested, hurt, unending;
        long struckAt = Long.MIN_VALUE;
    }

    private ArmToll() {
    }

    /** What to deal so this blow (sized by the game's maximum life) takes its share; life: its health now. */
    static float dealt(LivingEntity victim, float blow, float life) {
        float most = Math.max(victim.getMaxHealth(), Math.max(life, MOST.getOrDefault(victim, 0F)));
        MOST.put(victim, most);
        float share = share(blow, victim.getMaxHealth(), most);
        return victim instanceof Player ? share : share / TAKES.getOrDefault(victim, 1F);
    }

    /** Before a blow, a later tick than the last: how much it healed since (life: its health now). */
    static void observe(LivingEntity victim, float life, long now) {
        Measure m = MEASURE.computeIfAbsent(victim, v -> new Measure());
        if (Float.isNaN(m.after) || now <= m.at) return;
        float healed = Math.max(0, life - m.after) / (now - m.at);
        m.regen = m.readings == 0 ? healed : m.regen + (healed - m.regen) * LEARN;
        m.readings++;
    }

    /** After a blow: what came off it, and the life left. */
    static void record(LivingEntity victim, float lost, long now) {
        Measure m = MEASURE.computeIfAbsent(victim, v -> new Measure());
        if (lost > 0) {
            if (m.bitAt != Long.MIN_VALUE && now > m.bitAt) m.window += ((now - m.bitAt) - m.window) * LEARN;
            m.bite = m.bite == 0 ? lost : m.bite + (lost - m.bite) * LEARN;
            m.bitAt = now;
        }
        m.after = victim.getHealth();
        m.at = now;
    }

    /** How long until it falls, at the rate it is brought down now (ticks); infinite if it heals as fast or faster. */
    static double fallsIn(float life, float bite, float window, float regen) {
        double rate = bite / Math.max(1, window) - regen;
        return rate <= 0 ? Double.POSITIVE_INFINITY : life / rate;
    }

    /**
     * How dangerous a creature is to bring down, from what was learnt of it: 0 (it falls soon), 1 (tough), 2 (dire:
     * slow to fall, or healing as fast as it is struck). Nothing is known before a few blows: 0.
     */
    public static int danger(LivingEntity victim) {
        Measure m = MEASURE.get(victim);
        if (m == null || m.readings < 2) return 0;
        return dangerOf(fallsIn(victim.getHealth(), m.bite, m.window, m.regen));
    }

    static int dangerOf(double fallsIn) {
        return fallsIn < TOUGH ? 0 : fallsIn < DIRE ? 1 : 2;
    }

    /** The most life it was seen with (its true maximum, for what keeps a greater life of its own). */
    public static float most(LivingEntity victim) {
        return Math.max(victim.getMaxHealth(), MOST.getOrDefault(victim, 0F));
    }

    /** What came off a blow dealt (before: life and extra life before it), for the next; and how much that was. */
    static float learn(LivingEntity victim, float dealt, float before, boolean accepted) {
        if (!accepted || !victim.isAlive()) return 0;
        float lost = before - (victim.getHealth() + victim.getAbsorptionAmount());
        // (nothing off: a window it takes no harm in, which says nothing of how much it lets through)
        if (!(victim instanceof Player) && lost > 0 && dealt > 0) TAKES.put(victim, takes(lost, dealt));
        return Math.max(0, lost);
    }

    /** Whether this creature turned aside an ordinary blow, so the arms' own blow is dealt it instead. */
    static boolean refusesCredit(LivingEntity victim) {
        return REFUSES_CREDIT.containsKey(victim);
    }

    /** It took an ordinary blow after all: its refusal was passing. */
    static void forgiveCredit(LivingEntity victim) {
        REFUSES_CREDIT.remove(victim);
    }

    /** It turned aside an ordinary blow while it could have been harmed. */
    static void refusedCredit(LivingEntity victim) {
        REFUSES_CREDIT.put(victim, Boolean.TRUE);
    }

    /**
     * What her next blow on this creature is: once it is found whole again RESTORES times in a row after blows of
     * hers landed (a later tick each time: several arms striking at once count once), a test; if it is whole again
     * after that too, the end. One that stays hurt starts over; before any blow landed, nothing is counted.
     * life: its health now.
     */
    static Finish finish(LivingEntity victim, float life, long now) {
        Whole w = WHOLE.computeIfAbsent(victim, v -> new Whole());
        if (now == w.struckAt || !w.hurt) return Finish.NONE;
        float most = Math.max(victim.getMaxHealth(), MOST.getOrDefault(victim, 0F));
        w.hurt = false;
        return step(w, life >= most * .999F);
    }

    /** The next step for a creature found whole again (or not) after a blow that hurt it. */
    static Finish step(Whole w, boolean whole) {
        if (!whole) {
            w.restores = 0;
            w.tested = false;
            return Finish.NONE;
        }
        if (w.tested) {
            w.restores = 0;
            w.tested = false;
            return Finish.END;
        }
        if (++w.restores < RESTORES) return Finish.NONE;
        w.tested = true;
        return Finish.TEST;
    }

    /** Whether she still says what she thinks before the test and the end: not once her end has failed on it. */
    static boolean taunts(LivingEntity victim) {
        Whole w = WHOLE.get(victim);
        return w == null || !w.unending;
    }

    /** Her end did not end it: she tries again as it comes round, without a word. */
    static void unending(LivingEntity victim) {
        WHOLE.computeIfAbsent(victim, v -> new Whole()).unending = true;
    }

    /** Her blow fell on it now: whether it was taken (whatever came off). */
    static void struck(LivingEntity victim, boolean landed, long now) {
        Whole w = WHOLE.computeIfAbsent(victim, v -> new Whole());
        w.struckAt = now;
        w.hurt |= landed;
    }

    /** A blow sized by the game's maximum life, sized again by the life the creature truly has at most. */
    static float share(float blow, float max, float most) {
        return max > 0 && most > max ? blow * (most / max) : blow;
    }

    /** How much of a blow comes off, as last seen. */
    static float takes(float lost, float dealt) {
        return Math.max(LEAST, Math.min(1F, lost / dealt));
    }
}
