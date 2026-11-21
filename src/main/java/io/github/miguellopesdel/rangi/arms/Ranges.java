package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Every distance the arms and their mistress fight and keep by (blocks), in one place: what each one decides, and
 * how the ones that go together are made from each other. A creature's distance is always measured to its body
 * (see gap), never to its feet.
 */
public final class Ranges {
    private Ranges() {
    }

    /**
     * How far a creature's body is from a place: to the nearest of it, not to its feet (the huge stand far off by
     * their feet while their body looms close; for anything of a common size it is the same within a step).
     */
    public static double gap(Entity e, Vec3 from) {
        return Math.sqrt(e.getBoundingBox().distanceToSqr(from));
    }

    // ------------------------------------------------------------------ the arms, whoever wields them

    /** Keeping their owner's back: how far about them they fight, and how near before them still counts. */
    public static final double REAR = 18, REAR_NEAR = 7;
    /** Keeping their owner's back: how much further than they keep guard a foe fought may get before it is let go. */
    public static final double REAR_SLACK = 6;
    /** How far from their owner they hunt. */
    public static final double HUNT = 64;
    /** How close a hostile may come before they strike in guarding. */
    public static final double GUARD = 16;
    /** How far a foe fought is chased, fleeing (and how far off anything held is let go). */
    public static final double CHASE = 300;
    /** How far from every arm fighting it a foe has got away (beyond its own width), when nothing holds it. */
    public static final double SLIP = 12;
    /** Screening: how far out foes coming at the owner are watched for, and how near one weak must come before any arm goes for it. */
    public static final double WATCH = 24, WATCH_NEAR = 12;
    /** Screening: how far off a foe an arm went for may get before it gives up. */
    public static final double WATCH_LOST = WATCH * 1.6;
    /**
     * How many times further than usual the arms keep after a foe their wielder finds hard to bring down (it heals
     * fast, lets little through, or takes long to fall: see ArmToll.danger), and how much further she keeps it.
     */
    public static final double PURSUIT = 2;
    /** Screening: how near foes count as crowding the owner. */
    public static final double CROWD = 10;
    /** How near a hand reaching for a creature gets hold of it (beyond the creature's own width). */
    public static final double GRAB_TOUCH = 2.5;
    /** How near a fist lands its punch (beyond the creature's own width). */
    public static final double PUNCH_TOUCH = 2.4;
    /** Screening: how near a hand throws off a foe coming at the owner (and that much of the foe's width besides). */
    public static final double SCREEN_TOUCH = 1.2, SCREEN_TOUCH_WIDTH = .6;
    /** How near where a heavy blow lands the others standing there are thrown aside too. */
    public static final double SHOCK = 3.5;
    /**
     * The biggest a hand takes up (blocks, wide and high): anything bigger is struck where it stands, never seized,
     * carried or thrown (a hand that carries a creature a hundred blocks big takes it wherever the hand goes).
     */
    public static final double HOLDABLE_WIDE = 8, HOLDABLE_HIGH = 16;

    /** Whether a hand can take this up: carry it, hold it up, throw it. */
    public static boolean holdable(Entity e) {
        return e.getBbWidth() <= HOLDABLE_WIDE && e.getBbHeight() <= HOLDABLE_HIGH;
    }

    // ------------------------------------------------------------------ her, and her arms

    /** How far all round her owner her arms keep guard (keeping their back, all round). */
    public static final double MISTRESS_GUARD = 24;
    /** How far about her she looks for foes (half as far up and down). */
    public static final double MISTRESS_REACH = 24;
    /** How far off a foe of hers may get before she lets it be. */
    public static final double MISTRESS_KEEP = MISTRESS_REACH * Math.sqrt(2);
    /** How near the nearest hostile thing in sight she turns to, when nothing is set on her owner or her. */
    public static final double MISTRESS_SPOT = 16;
    /** How near her owner a foe of theirs is their own close fight, left to them. */
    public static final double OWNER_FIGHT = 6;
    /** How near her owner a player who wronged them must be for her to go after them. */
    public static final double GRUDGE_HUNT = 32;
    /** A player who wronged her owner: how near she watches them, and how near before she steps between. */
    public static final double GRUDGE_WATCH = 24, GRUDGE_BETWEEN = 8;
    /** How near her owner she warns of a creeper. */
    public static final double CREEPER_WARN = 12;
    /** How near her owner foes make her shelter them, when they are low. */
    public static final double SHELTER = 10;

    // ------------------------------------------------------------------ keeping by her owner

    /** How far from her owner she may be before she is brought beside them again. */
    public static final double LEASH = 48;
    /** The same, while she goes after a foe hard to bring down, away from her owner. */
    public static final double PURSUIT_LEASH = LEASH * PURSUIT;
    /** Going after a foe hard to bring down: how near its body she keeps, for her arms to reach it. */
    public static final double PURSUIT_NEAR = 12;
    /**
     * Following her owner (each times how close she keeps: nearer at night or below ground): beyond CLOSE she walks
     * up, beyond RUN she hurries, beyond BLINK she steps through the dark; within STOP she stops (never nearer than
     * STOP_LEAST).
     */
    public static final double FOLLOW_CLOSE = 4, FOLLOW_RUN = 10, FOLLOW_BLINK = 16, FOLLOW_STOP = 2.5, FOLLOW_STOP_LEAST = 1.5;
    /** How near her owner counts as back with her (she bows when they come back after a while). */
    public static final double BOW_NEAR = 12;
    /** How near her owner she stops walking to point at something. */
    public static final double POINT_NEAR = 12;
    /** How near her sleeping owner she dozes too. */
    public static final double DOZE = 16;
    /** How near her, still and passive, her owner must be for her to sit and rest. */
    public static final double REST = 6;
    /** How near her rest spot she must be to sit in it. */
    public static final double SEAT = .6;
    /** How little her owner may move in a tick and still count as standing still. */
    public static final double STILL = .04;
    /** How far her owner's fishing hook may be for her to keep them company at it. */
    public static final double FISH = 16;
    /** What she picks up for her owner: how far about them (and up and down), and never what is already at their feet. */
    public static final double PICKUP = 10, PICKUP_HIGH = 4, PICKUP_LEAST = 1.5;
    /** Her game of snow: how near her owner she starts one, how far before she gives up seeking snow, and before she drops the ball. */
    public static final double SNOW_NEAR = 10, SNOW_STRAY = 14, SNOW_HOLD = 12;
    /** Her game of snow: how far from her owner snow is sought, how near a spot she is when she reaches it, and how near one is taken with no path. */
    public static final double SNOW_SPOT = 14, SNOW_ARRIVE = 1.4, SNOW_BESIDE = 2;
    /** Her game of snow: how far out from its middle the snow she heaps up goes (and up to as much again, by chance). */
    public static final double SNOW_HEAP = 2.6, SNOW_HEAP_RAGGED = 1.5;
}
