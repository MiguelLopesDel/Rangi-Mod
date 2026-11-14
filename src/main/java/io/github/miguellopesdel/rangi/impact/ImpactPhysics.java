package io.github.miguellopesdel.rangi.impact;

import net.minecraft.util.Mth;

/**
 * The size of things when something huge strikes the ground: how wide a crater it opens, and how hard the
 * air it drives out strikes at each distance. A block is a metre, a tick a twentieth of a second.
 *
 * <p>The crater follows the scaling impact craters are known to follow (the transient crater grows with the
 * striker's size to the power 0.78 and its speed to 0.44, and shrinks with gravity), widened a quarter as its
 * walls slump. The air blast follows how blasts of a given yield fall off with distance (the same pressure
 * at the same distance divided by the cube root of the yield).
 */
public final class ImpactPhysics {
    /** Gravity (m/s²); a kilogram of TNT (J). */
    static final double G = 9.81, TNT = 4.184e6;
    /** How fast sound goes (blocks a tick); how fast the shaking goes through the ground (blocks a tick). */
    public static final double SOUND = 343.0 / 20, QUAKE = 3000.0 / 20;
    /**
     * Distances at which a ground blast's overpressure falls to so many psi, divided by the cube root of its
     * yield in kilograms of TNT (m / kg^(1/3)): 20 psi (nearly everything flattened), 5 (most buildings),
     * 1 (windows), 0.3 (felt).
     */
    private static final double[] Z = {1.7, 4.6, 11, 25}, PSI = {20, 5, 1, 0.3};

    private ImpactPhysics() {
    }

    /** The final crater's radius (blocks) for a striker of so many cubic metres arriving at so many metres a second. */
    public static double craterRadius(double volume, double speed) {
        if (volume <= 0 || speed <= 0) return 0;
        double size = Math.cbrt(6 * volume / Math.PI); // (as wide as a ball of that volume)
        double opened = 1.161 * Math.pow(size, 0.78) * Math.pow(speed, 0.44) * Math.pow(G, -0.22);
        return 1.25 * opened * 0.5;
    }

    /** How much TNT so much energy is (kg). */
    public static double tnt(double energy) {
        return Math.max(0, energy) / TNT;
    }

    /** The overpressure (psi) at a distance (blocks) from a blast of so much energy (J). */
    public static double overpressure(double energy, double distance) {
        double w = Math.cbrt(tnt(energy));
        if (w <= 0) return 0;
        double z = Math.max(1e-3, distance) / w;
        if (z <= Z[0]) return PSI[0] * Math.pow(Z[0] / z, 2); // (closer in, rising steeply)
        for (int i = 1; i < Z.length; i++)
            if (z <= Z[i]) {
                // between two known distances, along a straight line on logarithmic scales
                double t = Math.log(z / Z[i - 1]) / Math.log(Z[i] / Z[i - 1]);
                return Math.exp(Math.log(PSI[i - 1]) + t * (Math.log(PSI[i]) - Math.log(PSI[i - 1])));
            }
        return PSI[PSI.length - 1] * Math.pow(Z[Z.length - 1] / z, 1.3);
    }

    /**
     * How long (ticks) the air goes on being driven outward at a distance once the front has passed (the blast's
     * positive phase): longer the greater the blast, and the farther out.
     */
    public static double outward(double energy, double distance) {
        double w = Math.cbrt(tnt(energy));
        if (w <= 0) return 0;
        double megatons = Math.cbrt(tnt(energy) / 1e9), z = Math.max(0.5, distance / w);
        double seconds = 2.2 * megatons * Math.pow(z / 4.6, 0.4);
        return Mth.clamp(seconds, 0.2, 8) * 20;
    }

    /** How fast the wind behind the front blows at a distance (m/s): some 70 where the overpressure is 5 psi. */
    public static double wind(double energy, double distance) {
        return 70 * Math.pow(Math.max(0, overpressure(energy, distance)) / 5, 0.8);
    }

    /** How far about the strike the dust and falling debris lie thick (blocks): where the blast was 10 psi or more. */
    public static double dusty(double energy) {
        return reach(energy, 10);
    }

    /** How long (ticks) the dust and debris lie thick about the strike. */
    public static double dustTime(double energy) {
        return (20 + 15 * Math.cbrt(tnt(energy) / 1e9)) * 20;
    }

    /**
     * How long (ticks) a crater so wide takes to open: the ground keeps flowing out of it for about the time
     * something takes to fall its own depth's worth over and over (some ten seconds for a kilometre-wide one).
     */
    public static int formationTicks(double radius) {
        return (int) Mth.clamp(20 * Math.sqrt(2 * radius / 1.25 / G), 10, 600);
    }

    /** How many megatons so much energy is. */
    public static double megatons(double energy) {
        return tnt(energy) / 1e9;
    }

    /** How high the column of dust thrown up rises (blocks): some hundreds for a megaton (the world's sky is lower than a real one). */
    public static double columnHeight(double energy) {
        return Mth.clamp(60 + 130 * Math.cbrt(megatons(energy)), 40, 640);
    }

    /** How far about the strike the dust in the air darkens the sky, once it has spread (blocks). */
    public static double climateRadius(double energy) {
        return Mth.clamp(3500 * Math.cbrt(megatons(energy)), 200, 30000);
    }

    /** How many days the darkened sky takes to clear. */
    public static double climateDays(double energy) {
        return Mth.clamp(1 + 2 * Math.cbrt(megatons(energy)), 0.25, 40);
    }

    /** How many rocks big enough to strike where they land are thrown out (the rest is dust). */
    public static int ejecta(double energy) {
        return (int) Mth.clamp(40 * Math.cbrt(megatons(energy)), 8, 160);
    }

    /** How far (blocks) a blast of so much energy still has this overpressure (psi). */
    public static double reach(double energy, double psi) {
        double lo = 0, hi = 1e6;
        for (int i = 0; i < 60; i++) {
            double mid = (lo + hi) * 0.5;
            if (overpressure(energy, mid) > psi) lo = mid;
            else hi = mid;
        }
        return lo;
    }
}
