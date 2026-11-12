package io.github.miguellopesdel.rangi.arms;

/** Shared timings keep the pickup visible before the server starts moving its cargo. */
public final class ArmLootMotion {
    public static final int PICKUP_TICKS = 16, MIN_DELIVERY_TICKS = 32, RELEASE_TICKS = 12;
    private ArmLootMotion() { }
    private static double smooth(double t) { t=Math.max(0,Math.min(1,t));return t*t*(3-2*t); }
    public static double growth(double age) { return smooth(age/6); }
    public static double reach(double age) { return smooth(age/12); }
    public static double curl(double age) { return .05 + smooth((age-8)/8); }
    public static double handoff(double releaseAge) { return smooth(releaseAge/4); }
    public static double fade(double releaseAge) { return 1-smooth((releaseAge-4)/8); }
    public static double opening(double releaseAge) { return .05+1-smooth((releaseAge-4)/4); }
    public static boolean travelling(int age) { return age > PICKUP_TICKS; }
    public static boolean deliverable(int age) { return age >= MIN_DELIVERY_TICKS; }
}
