package io.github.miguellopesdel.rangi.mistress.wild;

import java.util.EnumMap;
import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * The rules of winning Amaya over. The language model only names what each thing said was (a {@link Judgement});
 * here that becomes fondness, respect and irritation, capped so that no single meeting or day can win her, and
 * here it is decided when she grows cold, drives someone out, sets a trial, or chooses them. Pure: tested alone.
 */
public final class Courtship {
    /** Fondness gained per meeting and per game day, at most; respect per meeting, at most. */
    static final double PER_MEETING = 8, PER_DAY = 12, RESPECT_PER_MEETING = 6;
    /** Irritation fades by this much per game minute (1200 ticks). */
    static final double FADES = 1;
    /** Irritation at which she grows cold, drives them out, or turns on them. */
    static final double COLD = 40, EXPEL = 70, ATTACK = 90;
    /** When she sets a trial, and what the bond needs. */
    static final double TRIAL_FONDNESS = 40, TRIAL_RESPECT = 20;
    static final double BOND_FONDNESS = 80, BOND_RESPECT = 40, BOND_CALM = 20;
    static final int BOND_DAYS = 5;
    static final long DAY = 24000, MINUTE = 1200;

    public enum Outcome { NONE, COLD, EXPEL, ATTACK, BOND }

    /** One meeting's tally of what was said, so the same thing twice is worth less. */
    public static final class Meeting {
        final Map<Judgement.Kind, Integer> said = new EnumMap<>(Judgement.Kind.class);
        public int turns;
        /** Blows struck at her in this meeting, and when the last one counted. */
        int strikes;
        long lastStrike = Long.MIN_VALUE;
    }

    /**
     * A blow at her does her no harm, so she tolerates the first fairly well; each further blow in the same meeting
     * weighs more (irritation, then fondness and respect lost), and a few of them see the striker sent away or worse.
     */
    static double strikeIrritation(int blow) {
        return blow == 0 ? 5 : blow == 1 ? 15 : 25;
    }

    static double strikeFondness(int blow) {
        return blow == 0 ? 1 : blow == 1 ? 3 : 5;
    }

    static double strikeRespect(int blow) {
        return blow == 0 ? 0 : blow == 1 ? 2 : 3;
    }
    /** Blows closer together than this (ticks) are one flurry, counted once. */
    static final long STRIKE_GAP = 10;

    private Courtship() {
    }

    /** A meeting begins: a new day counts, the meeting's gains start from nothing, irritation has faded meanwhile. */
    public static void meet(Regard r, long now) {
        long day = Math.floorDiv(now, DAY);
        if (day != r.lastDay) {
            r.days++;
            r.lastDay = day;
        }
        r.gainedThisMeeting = 0;
        r.respectThisMeeting = 0;
        fade(r, now);
    }

    static void fade(Regard r, long now) {
        if (r.irritatedAt != Long.MIN_VALUE && now > r.irritatedAt) {
            r.irritation = Math.max(0, r.irritation - FADES * (now - r.irritatedAt) / (double) MINUTE);
        }
        r.irritatedAt = now;
    }

    /** What one judged thing does to her regard, and what follows from it. */
    public static Outcome judge(Regard r, Judgement j, Meeting m, long now) {
        fade(r, now);
        m.turns++;
        int times = m.said.merge(j.kind(), 1, Integer::sum);
        double steps = j.intensity();
        Judgement.Kind k = j.kind();

        double fond = k.fondness * steps;
        if (fond > 0) {
            fond /= times; // the same kindness twice in a meeting is worth half, three times a third
            long day = Math.floorDiv(now, DAY);
            if (r.gainDay != day) {
                r.gainDay = day;
                r.gainedToday = 0;
            }
            fond = Math.max(0, Math.min(fond, Math.min(PER_MEETING - r.gainedThisMeeting, PER_DAY - r.gainedToday)));
            r.gainedThisMeeting += fond;
            r.gainedToday += fond;
        }
        r.feeling = clamp(r.feeling + fond, -100, 100);

        double respect = k.respect * steps;
        if (respect > 0) {
            respect = Math.max(0, Math.min(respect / times, RESPECT_PER_MEETING - r.respectThisMeeting));
            r.respectThisMeeting += respect;
        }
        r.respect = clamp(r.respect + respect, -100, 100);

        // empty praise and begging grate more each time
        double grate = k.irritation * steps * (k == Judgement.Kind.FLATTERY || k == Judgement.Kind.DEMAND ? 1 + .5 * (times - 1) : 1);
        // the fonder she is, the more she lets pass
        grate *= Warmth.patience(r.feeling);
        r.irritation = clamp(r.irritation + grate, 0, 100);

        // she turns on someone only for menace or abuse; begging and flattery, however tiresome, get them sent away
        boolean hostile = k == Judgement.Kind.THREAT || k == Judgement.Kind.INSULT;
        if (k == Judgement.Kind.THREAT && j.intensity() == 3 || hostile && r.irritation >= ATTACK) return Outcome.ATTACK;
        // only a turn that grated sends them away: a plain greeting from one she is still cross with is answered coldly
        if (grate > 0 && r.irritation >= EXPEL) return Outcome.EXPEL;
        if (bondReady(r)) return Outcome.BOND;
        if (r.irritation >= COLD) return Outcome.COLD;
        return Outcome.NONE;
    }

    /** A blow at her; null when it was part of a flurry already counted. */
    public static Outcome struck(Regard r, Meeting m, long now) {
        if (m.lastStrike != Long.MIN_VALUE && now - m.lastStrike < STRIKE_GAP) return null;
        m.lastStrike = now;
        fade(r, now);
        double before = r.irritation;
        int i = m.strikes++;
        r.irritation = clamp(r.irritation + strikeIrritation(i), 0, 100);
        r.feeling = clamp(r.feeling - strikeFondness(i), -100, 100);
        r.respect = clamp(r.respect - strikeRespect(i), -100, 100);
        // the first time blows carry her past sending them away, she sends them away; she turns on one who comes back to it
        if (r.irritation >= ATTACK && before >= EXPEL) return Outcome.ATTACK;
        if (r.irritation >= EXPEL) return Outcome.EXPEL;
        if (r.irritation >= COLD) return Outcome.COLD;
        return Outcome.NONE;
    }

    /** After she kills someone, she leaves them be this long (ticks), so a bed inside her vale is not a loop of deaths. */
    static final long SPARED_AFTER_KILLING = 2400;

    private static boolean spared(Regard r, long now) {
        return r.lastKilled != Long.MIN_VALUE && now - r.lastKilled < SPARED_AFTER_KILLING;
    }

    /** They came back into her vale while she still keeps them out. */
    public static boolean trespassing(Regard r, long now) {
        return r.banishedUntil != Long.MIN_VALUE && now < r.banishedUntil && !spared(r, now);
    }

    /** She faces them to decide what becomes of them: a trespasser, or one she hates and drove out before. */
    public static boolean confronts(Regard r, long now) {
        return trespassing(r, now) || r.hated() && r.expulsions > 0 && !spared(r, now);
    }

    /** Without a language model to decide, the chance she kills one she confronts: higher each expulsion, the less she likes them, the angrier she is. */
    public static double killChance(Regard r) {
        double chance = .25 + .2 * Math.max(0, r.expulsions - 1) + Math.max(0, -r.feeling) / 200 + r.irritation / 400;
        return Math.max(.1, Math.min(.95, chance));
    }

    /**
     * What the model is told when she faces one she drove out. {@code leansToKill} is drawn by the caller with
     * {@link #killChance}, so how often and how badly they wronged her sways a choice the model still makes.
     */
    public static String confrontation(Regard r, String name, boolean leansToKill) {
        String why = r.expulsions == 0 ? name + " has been striking at you."
                : name + " came back after you told them to stay away.";
        return why + " Decide what to do using the action field: kill (action kill), drive them out (action expel), "
                + "or let them speak (action none). Respond to what they are saying now. "
                + "A specific request for a moment or a concrete plan can give you a reason to hear them out. "
                + (leansToKill ? "Tonight you lean towards killing them; it takes something real from them to change your mind."
                        : "Tonight you lean towards sparing their life, though they have earned being driven out.");
    }

    /** Everything the bond needs, at once. */
    public static boolean bondReady(Regard r) {
        return r.feeling >= BOND_FONDNESS && r.respect >= BOND_RESPECT && r.days >= BOND_DAYS
                && r.trial != null && r.trialMet && r.irritation < BOND_CALM;
    }

    /** Whether she sets them a trial now (once, when she has come to respect them). */
    public static boolean trialDue(Regard r) {
        return r.trial == null && r.feeling >= TRIAL_FONDNESS && r.respect >= TRIAL_RESPECT;
    }

    /** Where they stand with her, in words for the prompt. */
    public static String standing(Regard r) {
        if (r.meetings <= 1 && r.feeling == 0) return "a stranger: you have never met them before";
        if (r.hated()) return "hated: you want them gone from your vale";
        if (r.feeling < -20) return "disliked: they have earned your contempt";
        if (r.feeling < 0) return "on thin ice: they have annoyed you";
        if (r.feeling < 20) return "getting acquainted: you wonder what brought them here";
        if (r.feeling < TRIAL_FONDNESS) return "curious: something about them has caught your interest";
        if (r.feeling < 60) return "respected: you begin to look forward to their visits, though you would not say so";
        if (r.feeling < BOND_FONDNESS) return "fond: you like them more than you let show";
        return "deeply fond: you would miss them, and you know it";
    }

    public static String mood(Regard r) {
        if (r.irritation >= COLD) return "cold: they have irritated you, and one more misstep sends them away";
        if (r.irritation >= 15) return "wary";
        return "calm";
    }

    /** A trial she can set, which the game itself can tell has been met. */
    public static String chooseTrial(RandomGenerator random) {
        String[] flowers = {"minecraft:blue_orchid", "minecraft:lily_of_the_valley", "minecraft:cornflower",
                "minecraft:allium", "minecraft:pink_tulip", "minecraft:oxeye_daisy"};
        return switch (random.nextInt(3)) {
            case 0 -> "flower:" + flowers[random.nextInt(flowers.length)];
            case 1 -> "rain_night";
            default -> "great_foe";
        };
    }

    /** The trial in words for the prompt (what she asked of them). */
    public static String describe(String trial) {
        if (trial == null) return "";
        if (trial.startsWith("flower:")) {
            String name = trial.substring(trial.indexOf(':', 7) + 1).replace('_', ' ');
            return "to bring you a " + name + " with their own hands";
        }
        return switch (trial) {
            case "rain_night" -> "to stand with you under the rain at night for a while, without being asked twice";
            case "great_foe" -> "to bring down a great foe, a creature of legend, and come back alive";
            default -> trial;
        };
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
