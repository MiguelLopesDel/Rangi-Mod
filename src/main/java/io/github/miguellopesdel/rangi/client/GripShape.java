package io.github.miguellopesdel.rangi.client;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;

/** Shared hand frame: the captive's long axis follows the row of knuckles, like a held cup. */
final class GripShape {
    static final int POINTS = 33;
    static final double ARC = Math.PI * 1.6;

    private GripShape() { }

    static Vec3 direction(Vec3 root, Vec3 tip) {
        double reach = Math.max(2, tip.distanceTo(root));
        Vec3 rise = root.lerp(tip, .3).add(0, Math.min(reach * .3, 8), 0);
        Vec3 along = tip.subtract(rise);
        return along.lengthSqr() < 1e-4 ? new Vec3(0, 1, 0) : along.normalize();
    }

    static Vec3 back(Vec3 dir, int index) {
        Vec3 back = new Vec3(0, 1, 0).subtract(dir.scale(dir.y));
        if (back.lengthSqr() < 1e-3) {
            Vec3 fallback = new Vec3(Math.cos(index), 0, Math.sin(index));
            back = fallback.subtract(dir.scale(fallback.dot(dir)));
        }
        return back.normalize();
    }

    static Quaternionf rotation(Vec3 forward, Vec3 back) {
        Vec3 up = forward.cross(back).normalize();
        return new Quaternionf().setFromNormalized(new Matrix3f(
                (float) forward.x, (float) forward.y, (float) forward.z,
                (float) up.x, (float) up.y, (float) up.z,
                (float) -back.x, (float) -back.y, (float) -back.z));
    }

    static double radius(double width, double height) { return Math.max(width, height) * .6; }
    static double thickness(double width) { return Math.max(.025, width * .105); }
    static double span(double width, double height) { return Math.min(height * .48, width * 1.5); }
}
