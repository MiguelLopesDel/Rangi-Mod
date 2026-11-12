package io.github.miguellopesdel.rangi.arms;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Shared attack geometry: a straight fist or a flat fan swept by an extended arm. */
public record ArmShape(Vec3 origin, Vec3 forward, Vec3 right, Vec3 normal, int mode) {
    public static ArmShape aimed(Vec3 origin, Vec3 direction, int mode) {
        Vec3 forward = direction.normalize();
        Vec3 right = forward.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() < 1e-8) right = new Vec3(1, 0, 0);
        right = right.normalize();
        return new ArmShape(origin, forward, right, right.cross(forward).normalize(), mode);
    }

    public double reach() { return mode == 2 ? 160 : 48; }
    public double halfHeight() { return mode == 2 ? 4 : 2; }
    public double halfAngle() { return Math.toRadians(mode == 2 ? 80 : 65); }
    public int duration() { return mode == 0 ? 10 : mode == 1 ? 24 : 40; }
    /** Ticks before the swing reaches out at all (a fist is drawn back for a moment, then let fly). */
    public int windUp() { return mode == 0 ? 2 : 4; }
    public float damage() { return mode == 2 ? 600 : mode == 1 ? 100 : 160; }

    /** What it does to something so strong: at least its own, or (a fist) a fifth of all the life it has, if that is more. */
    public float damage(float maxHealth) { return mode == 0 ? Math.max(damage(), maxHealth * 0.2F) : damage(); }

    public Vec3 direction(double angle) {
        return forward.scale(Math.cos(angle)).add(right.scale(Math.sin(angle)));
    }

    public boolean contains(Vec3 point, double margin) {
        return contains(point.x, point.y, point.z, margin);
    }

    /** Allocation-free inner loop for terrain cells. */
    public boolean contains(double x, double y, double z, double margin) {
        double dx = x - origin.x, dy = y - origin.y, dz = z - origin.z;
        double f = dx * forward.x + dy * forward.y + dz * forward.z;
        double r = dx * right.x + dy * right.y + dz * right.z;
        double h = dx * normal.x + dy * normal.y + dz * normal.z;
        if (Math.abs(h) > halfHeight() + margin) return false;
        if (mode == 0) return f >= 1 - margin && f <= reach() + margin && Math.abs(r) <= 2 + margin;
        double radius = Math.hypot(f, r);
        return radius >= 2 - margin && radius <= reach() + margin
                && Math.abs(Math.atan2(r, f)) <= halfAngle() + margin / Math.max(1, radius);
    }

    /** Conservative section culling, also used to skip unloaded terrain without visiting its cells. */
    public boolean intersects(AABB box) {
        return contains(box.getCenter(), box.getSize() * 1.5 + 1)
                || box.contains(origin);
    }

    public AABB bounds() {
        // A sphere's bounds also cover vertical and tilted sweeps.
        return new AABB(origin, origin).inflate(reach() + halfHeight());
    }
}
