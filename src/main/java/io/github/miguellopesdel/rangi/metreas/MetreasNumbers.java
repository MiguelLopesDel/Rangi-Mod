package io.github.miguellopesdel.rangi.metreas;

/**
 * Every number of Metreas's fight, in one place: timings in ticks (20 a second), reach in blocks, damage in half
 * hearts. Each of her moves runs in three parts: the windup (the tell, where she can be read), the active part (the
 * blade moving, the only time it hurts) and the recovery (where she is open to be punished).
 */
public final class MetreasNumbers {
    private MetreasNumbers() {
    }

    // ------------------------------------------------------------------ her body

    public static final double LIFE = 600, SPEED = 0.32, KNOCKBACK_RESISTANCE = 0.9, FOLLOW = 40;

    // ------------------------------------------------------------------ choosing what to do

    /** Near enough for her sword (to the body of what she fights). */
    public static final double CLOSE = 3.2;
    /** So near she steps back before she strikes. */
    public static final double CROWDED = 1.6;
    /** Between these she closes the distance with a thrust. */
    public static final double THRUST_FROM = 4.5, THRUST_TO = 12;
    /** How long she waits between one move and the next, at least and at most. */
    public static final int REST_MIN = 10, REST_MAX = 28;

    // ------------------------------------------------------------------ the combo: two to four cuts, the last one held back

    public static final int COMBO_HITS_MIN = 2, COMBO_HITS_MAX = 4;
    public static final int COMBO_WINDUP = 12, COMBO_ACTIVE = 5, COMBO_BETWEEN = 6, COMBO_RECOVER = 22;
    /** How much longer the last cut may be held back, at most (the delayed blow that catches an early dodge). */
    public static final int COMBO_DELAY_MAX = 14;
    public static final double COMBO_REACH = 3.6;
    /** The arc each cut sweeps (degrees). */
    public static final double COMBO_ARC = 140;
    public static final float COMBO_DAMAGE = 12;

    // ------------------------------------------------------------------ the thrust: a rush and a stab

    public static final int THRUST_WINDUP = 16, THRUST_ACTIVE = 8, THRUST_RECOVER = 26;
    /** How fast she rushes while stabbing (blocks a tick). */
    public static final double THRUST_RUSH = 1.25;
    public static final double THRUST_REACH = 2.6;
    public static final float THRUST_DAMAGE = 14;

    // ------------------------------------------------------------------ the backstep: a leap back, then a cut

    public static final int BACKSTEP_WINDUP = 10, BACKSTEP_ACTIVE = 5, BACKSTEP_RECOVER = 16;
    /** How hard she leaps back. */
    public static final double BACKSTEP_LEAP = 0.9;

    // ------------------------------------------------------------------ the perilous blow: wide, slow, never blocked

    public static final int PERILOUS_WINDUP = 26, PERILOUS_ACTIVE = 6, PERILOUS_RECOVER = 30;
    public static final double PERILOUS_REACH = 4.2, PERILOUS_ARC = 220;
    public static final float PERILOUS_DAMAGE = 20;
    /** How often she chooses it when near, and how long before she may again. */
    public static final double PERILOUS_CHANCE = 0.15;
    public static final int PERILOUS_COOLDOWN = 200;

    // ------------------------------------------------------------------ posture

    /** Her posture: full, she breaks and staggers. */
    public static final float POSTURE_MAX = 100;
    /** Posture filled by a blow on her, for each point of its damage (even a blow her armour turns aside). */
    public static final float HIT_POSTURE = 0.6F;
    /** Posture filled by a blow of hers turned aside by a shield raised just in time. */
    public static final float DEFLECT_POSTURE = 22;
    /** How recently the shield must have been raised for a block to turn her blow aside (ticks). */
    public static final int DEFLECT_WINDOW = 6;
    /** How long after the last gain her posture starts to settle, and how fast it settles (a tick). */
    public static final int POSTURE_GRACE = 60;
    public static final float POSTURE_SETTLE = 0.35F;
    /** How long she staggers once broken, and how many times the blow that finds her open strikes. */
    public static final int STAGGER = 60;
    public static final float CRITICAL = 3;

    // ------------------------------------------------------------------ the Blessing of the First Blow

    /** How long with no blow landing on her before the next one is the first of a new sequence (turned aside). */
    public static final int BLESSING_RESET = 200;

    // ------------------------------------------------------------------ the Oath (her curse)

    /** Marks of the Oath that make her next blow on one fall the harder, and how much harder. */
    public static final int OATH_MARKS = 3;
    public static final float OATH_MULTIPLIER = 3;
    /** Fleeing her: further than this, for this long, gives a mark (once each time). */
    public static final double OATH_FLEE = 30;
    public static final int OATH_FLEE_TIME = 80;
    /** Healing within this of her, while she fights one, gives a mark. */
    public static final double OATH_NEAR = 40;

    // ------------------------------------------------------------------ the second phase

    /** Below this share of her life she fights harder. */
    public static final double SECOND_PHASE = 0.5;
    /** Her windups then take this share of the time, and her combos one cut more. */
    public static final double SECOND_PACE = 0.75;
}
