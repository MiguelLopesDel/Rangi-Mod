package io.github.miguellopesdel.rangi.entity;

import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * Smoothly follows a look direction (yaw/elevation) with a short delay and inertia: the
 * target is taken from {@link #DELAY} seconds ago and chased by a critically damped spring,
 * so the eye drifts after the gaze instead of snapping to it.
 */
public final class GazeFollower {
    /** How far behind the real gaze the eye aims (seconds). */
    public static final double DELAY = 0.18;
    /** Spring stiffness (rad/s): lower = heavier, slower eye. */
    public static final double OMEGA = 2.4;

    private final ArrayDeque<double[]> history = new ArrayDeque<>();
    private double time;
    private boolean init;
    private double yaw;
    private double elevation;
    private double yawVelocity;
    private double elevationVelocity;

    public void update(double targetYaw, double targetElevation, double dt) {
        if (!init) {
            init = true;
            yaw = targetYaw;
            elevation = targetElevation;
        }
        time += dt;
        history.addLast(new double[]{time, targetYaw, targetElevation});
        // Drop samples older than the delay, keeping the newest one that is old enough
        while (history.size() > 1) {
            Iterator<double[]> it = history.iterator();
            it.next();
            if (it.next()[0] <= time - DELAY) {
                history.pollFirst();
            } else {
                break;
            }
        }
        double[] target = history.peekFirst();
        double dYaw = Math.atan2(Math.sin(target[1] - yaw), Math.cos(target[1] - yaw));
        // Sub-step so long frames stay stable
        int steps = Math.max(1, (int) Math.ceil(dt / 0.02));
        double h = dt / steps;
        for (int i = 0; i < steps; i++) {
            yawVelocity += (OMEGA * OMEGA * dYaw - 2.0 * OMEGA * yawVelocity) * h;
            double moved = yawVelocity * h;
            yaw += moved;
            dYaw -= moved;
            elevationVelocity += (OMEGA * OMEGA * (target[2] - elevation) - 2.0 * OMEGA * elevationVelocity) * h;
            elevation += elevationVelocity * h;
        }
    }

    public double yaw() {
        return yaw;
    }

    public double elevation() {
        return elevation;
    }
}
