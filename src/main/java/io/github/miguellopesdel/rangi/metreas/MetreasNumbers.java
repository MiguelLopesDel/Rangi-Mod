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

    public static final double LIFE = 1000, SPEED = 0.4, KNOCKBACK_RESISTANCE = 0.9, FOLLOW = 40;

    /**
     * Looking for a place to see a foe hidden behind a wall: rings this far apart round her, this many of them, this
     * many directions on each, the ground sought this far up and down, how far along a wall she looks for its end,
     * and how long she keeps to the place found.
     */
    public static final double WINDOW_STEP = 3, WINDOW_HEIGHT = 3, WINDOW_REACH = 24;
    public static final int WINDOW_RINGS = 3, WINDOW_DIRECTIONS = 16, WINDOW_HOLD = 40;
    /** How much wider than a common mob's her path search may go (to find the way round a wall). */
    public static final float PATH_SEARCH = 4;
    public static final int PATH_INTERVAL = 8, STUCK_WINDOW = 24, THREAT_INTERVAL = 5, TARGET_INTERVAL = 10;
    public static final double STEP_HEIGHT = 1.1, STUCK_PROGRESS = .55, SAFE_DROP = 2.5, DASH_LOOKAHEAD = 2;
    public static final int HORDE_SIZE = 3, REPEAT_LIMIT = 2, ECHO_DELAY = 12, MEASURE_ECHO_PERIOD = 3;
    public static final int RETREAT_WINDOW = 45, MOB_PERILOUS_COOLDOWN = 38;
    public static final double ORBIT_SPEED = .72, MOB_WINDUP = .65, HOSTILE_RANGE = 12;
    public static final float MOB_BLADE_POWER = 3;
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
    /**
     * Her ward, in place of armour (see MetreasWard): this share of a blow is taken away up to a blow this large, then
     * the share falls by this much for every thousand of damage more, until a blow this large; beyond, it stays.
     */
    public static final double WARD_FULL = .99, WARD_FULL_UNTIL = 10_000, WARD_FALL_PER_THOUSAND = .0101, WARD_FALL_UNTIL = 100_000;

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

    // ------------------------------------------------------------------ weighing her choices (see MetreasTactics)

    /** How much less a move is worth each time she has just opened with it, and how much chance sways the weights. */
    public static final double HABIT = .35, VARIETY = .2;
    /** What each move is worth to begin with, when it can be made at all. */
    public static final double W_COMBO = 1, W_PERILOUS = 1.1, W_VAULT = .6, W_THRUST = .9, W_RISING = 2, W_WAVE = .8,
            W_BACKSTEP = .9;
    /** A crowd in reach: the wide cuts are worth more. */
    public static final double W_SWEEP_CROWD = .5;
    /** The full Oath on the foe: the quickest blow to land is worth more. */
    public static final double W_FAST_PAYMENT = .5;
    /** Her blessing would turn the foe's next blow: trading blows costs her nothing. */
    public static final double W_TRADE_BLESSED = .3;
    /** A shield up: cutting into it is worth less, the unblockable blow and the leap over it more. */
    public static final double W_INTO_SHIELD = .7, W_BREAK_SHIELD = 1, W_OVER_SHIELD = .4;
    /** The foe backing away: the moves that cover ground are worth more. */
    public static final double W_CHASE = .6;
    /** After a combo, the leap from another angle catches one braced for more cuts. */
    public static final double W_MIXUP = .6;
    /** A leap from too close, with no reason for it, wastes its reach. */
    public static final double W_VAULT_POINT_BLANK = .5;
    /** One eating or drinking is punished with the rush. */
    public static final double W_PUNISH_HEALING = 1;
    /** One who fights from afar is closed on (rush, wave) rather than given room. */
    public static final double W_CLOSE_ON_RANGED = .5;
    /** No path to the foe: the wave reaches what her feet cannot. */
    public static final double W_WAVE_UNREACHABLE = .8;
    /** Posture this full (share of it) makes stepping back to let it settle worth more, by this much. */
    public static final double POSTURE_WARY = .6, W_SPARE_POSTURE = .9;

    /** Each foe a wide move would end is worth this much more to it. */
    public static final double W_KILL = .45;
    /** The perilous blow's long tell spent on a crowd it would only wound is worth this much less. */
    public static final double W_SLOW_ON_TANKS = .8;
    /** How many times creatures are struck by each of her cuts (the echo repeats it). */
    public static final float ECHO_FACTOR = 2;

    // ------------------------------------------------------------------ getting out of a ring of foes

    /** Foes within this of her count for being ringed; this many of them, leaving no opening wider than this (degrees). */
    public static final double ENCIRCLE_RADIUS = 5, ENCIRCLE_GAP = 100;
    public static final int ENCIRCLE_MIN = 4;
    /** Backed into a corner: a step this long blocked in this many of eight ways. */
    public static final double CORNER_REACH = 1.5;
    public static final int CORNER_WALLS = 3;
    /** Lanes tried, how long each, how much room beside her body it must leave, how much a crowded end counts against it. */
    public static final int ESCAPE_DIRECTIONS = 16;
    public static final double ESCAPE_LANE = 7, ESCAPE_MARGIN = .3, ESCAPE_CROWD_WEIGHT = .5;
    /** Running a lane: speed (blocks a tick), for how long, and the small hop that starts it. */
    public static final double ESCAPE_SPEED = 1.1, ESCAPE_HOP = .2;
    public static final int ESCAPE_TICKS = 6;
    /** Leaping over them: how far, how clear the landing must be of foes, the room above her heads, the lift and airtime. */
    public static final double ESCAPE_LEAP = 8, ESCAPE_LANDING = 2, ESCAPE_HEADROOM = 2.5, ESCAPE_LIFT = .85, ESCAPE_AIR = 20;
    /** How long before she looks for a way out again. */
    public static final int ESCAPE_COOLDOWN = 40;

    // ------------------------------------------------------------------ choosing whom to fight

    /** What a foe's blows are taken to be worth when it has no attack damage of its own, and when it shoots. */
    public static final double THREAT_FLOOR = 3, THREAT_RANGED = 5;
    /** What a creeper about to burst is taken to be worth. */
    public static final double THREAT_FUSE = 25;
    /** A foe set on her counts this many times one that is not; the one that struck her last, this much more. */
    public static final double THREAT_ON_HER = 2, THREAT_STRUCK_HER = 1.5;
    /** How fast threat falls off with distance (blocks for it to halve). */
    public static final double THREAT_DISTANCE = 8;
    /** How much a nearly dead foe is worth more (all of this at no life left): ending it ends its blows soonest. */
    public static final double THREAT_FINISH = 1;
    /** A new foe must be this many times more dangerous than the one she fights for her to turn to it. */
    public static final double TARGET_STICKINESS = 1.4;

    // ------------------------------------------------------------------ turning to a challenger during a tell

    /** How fast she turns to a challenger while winding up (degrees a tick), and how many ticks before the blade
     *  moves she stops turning (committed). Against creatures she turns at once. */
    public static final float TRACK_TURN = 15;
    public static final int TRACK_COMMIT = 4;

    // ------------------------------------------------------------------ the second phase

    /** Below this share of her life she fights harder. */
    public static final double SECOND_PHASE = 0.5;
    /** Her windups then take this share of the time, and her combos one cut more. */
    public static final double SECOND_PACE = 0.75;
}
