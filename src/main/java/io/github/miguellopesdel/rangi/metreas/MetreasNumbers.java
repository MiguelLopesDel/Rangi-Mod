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

    public static final int PATH_INTERVAL = 8, STUCK_WINDOW = 24, THREAT_INTERVAL = 5, TARGET_INTERVAL = 10;
    public static final double STEP_HEIGHT = 1.1, STUCK_PROGRESS = .55, SAFE_DROP = 2.5, DASH_LOOKAHEAD = 2;
    public static final int HORDE_SIZE = 3, REPEAT_LIMIT = 2, ECHO_DELAY = 12, MEASURE_ECHO_PERIOD = 3;
    public static final int RETREAT_WINDOW = 45, MOB_PERILOUS_COOLDOWN = 38;
    public static final double ORBIT_SPEED = .72, MOB_WINDUP = .65, HOSTILE_RANGE = 12;
    public static final float PRESSURE_DAMAGE = 6;
    public static final int DETOUR_RADIUS = 7, DETOUR_HEIGHT = 3;
    public static final int FLANK_ACTIVE = 5, FLANK_RECOVER = 12, VAULT_ACTIVE = 9, VAULT_RECOVER = 20;
    public static final double FLANK_LIFT = .18, VAULT_LIFT = .45, BACKSTEP_LIFT = .35, AIR_TARGET_HEIGHT = 1;
    public static final double PROJECTILE_MISS_SQR = 2, MELEE_FACING = .4, BLADE_PADDING = .25;
    public static final int FORMATION_SCAN = 3, COUNTERSTEP_COOLDOWN = 5, COUNTERSTEP_COMMIT = 3, MOB_WAVE_COOLDOWN = 16;
    public static final double COUNTERSTEP_SPEED = 1.35, FORMATION_RADIUS = 9, BLAST_CLEARANCE = 4;
    public static final double MOB_RECOVERY = .32;
    public static final int ORBIT_PERIOD = 32, HONOR_RETREAT = 2, HONOR_MASTERY = 3;

    public static final float REJECTED_CUT_STEP = 4, RESISTANCE_THRESHOLD = .2F, MAX_COMMITTED_FORCE = 1024, HEAVY_IMPACT = 16, HEAVY_GUARD = .9F;
    public static final double NPC_PURSUIT_RANGE = 192;
    public static final double ARMOR = 20, ARMOR_TOUGHNESS = 8;

    // ------------------------------------------------------------------ choosing what to do

    /** Near enough for her sword (to the body of what she fights). */
    public static final double CLOSE = 3.2;
    /** So near she steps back before she strikes. */
    public static final double CROWDED = 1.6;
    /** Between these she closes the distance with a thrust. */
    public static final double THRUST_FROM = 4.5, THRUST_TO = 12;
    /** How long she waits between one move and the next, at least and at most. */
    public static final int REST_MIN = 5, REST_MAX = 14;

    // ------------------------------------------------------------------ the combo: two to four cuts, the last one held back

    public static final int COMBO_HITS_MIN = 2, COMBO_HITS_MAX = 4;
    public static final int FLANK_WINDUP = 7, VAULT_WINDUP = 12;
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
    public static final double MAX_LEAD_TICKS = 5, WAVE_RANGE = 36, WAVE_STEP = WAVE_RANGE / THRUST_ACTIVE;
    public static final int WAVE_LOCK_TICKS = 4, WAVE_COOLDOWN = 68, EVADE_COOLDOWN = 28;
    public static final double VAULT_DISTANCE = 6.5, VAULT_SPEED = 1.15, PURSUIT_SPEED = 1.55, CUT_STEP = .42;
    public static final float THRUST_DAMAGE = 14, RISING_DAMAGE = 23;
    public static final double EVADE_SCAN = 7, EVADE_LOOKAHEAD = 7, EVADE_STEP = .95;

    // ------------------------------------------------------------------ the backstep: a leap back, then a cut

    public static final int BACKSTEP_WINDUP = 10, BACKSTEP_ACTIVE = 5, BACKSTEP_RECOVER = 16;
    /** How hard she leaps back. */
    public static final double BACKSTEP_LEAP = 0.9;

    // ------------------------------------------------------------------ the perilous blow: wide, slow, never blocked

    public static final int PERILOUS_WINDUP = 26, PERILOUS_ACTIVE = 6, PERILOUS_RECOVER = 30;
    public static final double PERILOUS_REACH = 4.2, PERILOUS_ARC = 220;
    public static final float PERILOUS_DAMAGE = 20;
    /** How often she chooses it when near, and how long before she may again. */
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
