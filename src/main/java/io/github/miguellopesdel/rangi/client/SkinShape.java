package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/**
 * A player's skin as the game draws it: every box of the player model (the outer layer
 * included, as thick as the game draws it), in the pose of the frame, in the model's own space
 * (as a layer of the player renderer draws in: sixteen pixels to one, y down, the front -z).
 */
public final class SkinShape {
    /** The player renderer draws players at fifteen sixteenths. */
    static final float SCALE = 0.9375F;

    /** A box: the model's box (pixels, grown as drawn) and the ways into and out of its frame. */
    private record Box(Matrix4f toBody, Matrix4f toBox, float x0, float y0, float z0, float x1, float y1, float z1) { }

    /** Where a point meets the skin: the place on it, which way it faces there, and how far off (below zero: inside). */
    public record Contact(Vec3 point, Vec3 normal, double distance) { }

    private final List<Box> boxes;
    /** One model pixel, in the units points are given in. */
    private final float unit;

    private SkinShape(List<Box> boxes, float unit) {
        this.boxes = boxes;
        this.unit = unit;
    }

    /** The skin of a model in its present pose, in the model's own space (sixteen pixels to one). */
    public static SkinShape inModel(PlayerModel<?> model) {
        return new SkinShape(boxes(model, new PoseStack()), 1.0F / 16.0F);
    }

    private static List<Box> boxes(PlayerModel<?> model, PoseStack pose) {
        List<Box> boxes = new ArrayList<>();
        // each part and how far the game grows its boxes when drawing them
        add(boxes, pose, model.head, 0.0F);
        add(boxes, pose, model.hat, 0.5F);
        add(boxes, pose, model.body, 0.0F);
        add(boxes, pose, model.jacket, 0.25F);
        add(boxes, pose, model.rightArm, 0.0F);
        add(boxes, pose, model.rightSleeve, 0.25F);
        add(boxes, pose, model.leftArm, 0.0F);
        add(boxes, pose, model.leftSleeve, 0.25F);
        add(boxes, pose, model.rightLeg, 0.0F);
        add(boxes, pose, model.rightPants, 0.25F);
        add(boxes, pose, model.leftLeg, 0.0F);
        add(boxes, pose, model.leftPants, 0.25F);
        return boxes;
    }

    private static void add(List<Box> boxes, PoseStack pose, ModelPart part, float grow) {
        if (!part.visible || part.skipDraw) return;
        part.visit(pose, (at, path, index, cube) -> {
            Matrix4f toBody = new Matrix4f(at.pose()).scale(1.0F / 16.0F);
            boxes.add(new Box(toBody, new Matrix4f(toBody).invert(),
                    cube.minX - grow, cube.minY - grow, cube.minZ - grow, cube.maxX + grow, cube.maxY + grow, cube.maxZ + grow));
        });
    }

    private static PlayerModel<?> standing, standingSlim;

    /** The model at rest, for when a player's own pose is not known (and for checking the shapes). */
    public static synchronized PlayerModel<?> restingModel(boolean slim) {
        if (slim ? standingSlim == null : standing == null) {
            ModelPart root = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot();
            PlayerModel<?> model = new PlayerModel<>(root, slim);
            if (slim) standingSlim = model;
            else standing = model;
        }
        return slim ? standingSlim : standing;
    }

    /**
     * The nearest place outside the whole body for something of that thickness at that point.
     * Boxes touch and overlap (an arm against the trunk), so leaving one through its nearest
     * face can land inside the next: the ways out of every box the point is in are tried, and
     * the ways out of those, until one is clear of all of them; the nearest such wins.
     */
    public Vec3 outside(Vec3 rel, double thickness) {
        return outside(rel, thickness, null);
    }

    /**
     * As above; with a hint (the point before it along a chain, already out), the way out
     * nearest the hint is taken rather than the one nearest the point, so a chain going round
     * something keeps to one side of it instead of being split across it.
     */
    public Vec3 outside(Vec3 rel, double thickness, Vec3 hint) {
        if (nearest(rel, thickness).distance() >= 0) return rel;
        Vec3 toward = hint == null ? rel : hint;
        List<Vec3> frontier = exits(rel, thickness);
        for (int round = 0; round < 3 && !frontier.isEmpty(); round++) {
            Vec3 best = null;
            double bestD = Double.MAX_VALUE;
            for (Vec3 c : frontier) {
                if (nearest(c, thickness).distance() < -1.0E-5) continue;
                double d = c.distanceToSqr(toward);
                if (d < bestD) {
                    bestD = d;
                    best = c;
                }
            }
            if (best != null) return settle(best, thickness);
            List<Vec3> next = new ArrayList<>();
            for (Vec3 c : frontier) {
                next.addAll(exits(c, thickness));
                if (next.size() > 400) break;
            }
            frontier = next;
        }
        // a last resort that never fails: straight out from the body's middle until clear
        Vec3 out = new Vec3(rel.x, 0, rel.z);
        out = out.lengthSqr() < 1.0E-8 ? new Vec3(0, 0, 1) : out.normalize();
        Vec3 p = rel;
        for (int i = 0; i < 64 && nearest(p, thickness).distance() < 0; i++) p = p.add(out.scale(0.02));
        return p;
    }

    /**
     * A way out lands on a box's square offset; where that is a corner, it stands farther off than
     * the thickness. Drawn back onto the rounded offset, as long as that stays clear of every box.
     */
    private Vec3 settle(Vec3 out, double thickness) {
        Contact c = nearest(out, thickness);
        if (c.distance() > 0 && nearest(c.point(), thickness).distance() >= -1.0E-5) return c.point();
        return out;
    }

    /** The ways straight out of each box the point is in: onto each of its six faces, a hair beyond. */
    private List<Vec3> exits(Vec3 rel, double thickness) {
        List<Vec3> out = new ArrayList<>();
        float pad = (float) (thickness / unit) + 1.0E-3F;
        Vector4f q = new Vector4f();
        for (Box b : boxes) {
            b.toBox().transform(q.set((float) rel.x, (float) rel.y, (float) rel.z, 1.0F));
            float x0 = b.x0() - pad, y0 = b.y0() - pad, z0 = b.z0() - pad, x1 = b.x1() + pad, y1 = b.y1() + pad, z1 = b.z1() + pad;
            // within thickness of the box (the rounded offset is inside this square one)
            if (!(q.x > x0 && q.x < x1 && q.y > y0 && q.y < y1 && q.z > z0 && q.z < z1)) continue;
            float[][] faces = {{x0, q.y, q.z}, {x1, q.y, q.z}, {q.x, y0, q.z}, {q.x, y1, q.z}, {q.x, q.y, z0}, {q.x, q.y, z1}};
            for (float[] f : faces) {
                Vector3f w = b.toBody().transformPosition(new Vector3f(f[0], f[1], f[2]));
                out.add(new Vec3(w.x, w.y, w.z));
            }
        }
        return out;
    }

    /**
     * The nearest skin to a point (relative to the feet), for something of that thickness
     * lying on it: the hit is where its middle goes.
     */
    public Contact nearest(Vec3 rel, double thickness) {
        Vector3f bestPoint = null, bestNormal = null;
        double best = Double.MAX_VALUE;
        float pad = (float) (thickness / unit);
        Vector4f q = new Vector4f();
        for (Box b : boxes) {
            b.toBox().transform(q.set((float) rel.x, (float) rel.y, (float) rel.z, 1.0F));
            // measured to the box itself, then stood off by the thickness along the way out: the
            // offset surface is rounded at edges and corners, as it should be
            Vector3f surface, normal;
            double dist;
            if (q.x > b.x0() && q.x < b.x1() && q.y > b.y0() && q.y < b.y1() && q.z > b.z0() && q.z < b.z1()) {
                float[] depth = {q.x - b.x0(), b.x1() - q.x, q.y - b.y0(), b.y1() - q.y, q.z - b.z0(), b.z1() - q.z};
                int face = 0;
                for (int i = 1; i < 6; i++) if (depth[i] < depth[face]) face = i;
                surface = new Vector3f(q.x, q.y, q.z);
                normal = new Vector3f();
                switch (face) {
                    case 0 -> { surface.x = b.x0(); normal.x = -1; }
                    case 1 -> { surface.x = b.x1(); normal.x = 1; }
                    case 2 -> { surface.y = b.y0(); normal.y = -1; }
                    case 3 -> { surface.y = b.y1(); normal.y = 1; }
                    case 4 -> { surface.z = b.z0(); normal.z = -1; }
                    default -> { surface.z = b.z1(); normal.z = 1; }
                }
                dist = (-depth[face] - pad) * unit;
            } else {
                surface = new Vector3f(Mth.clamp(q.x, b.x0(), b.x1()), Mth.clamp(q.y, b.y0(), b.y1()), Mth.clamp(q.z, b.z0(), b.z1()));
                normal = new Vector3f(q.x - surface.x, q.y - surface.y, q.z - surface.z);
                float len = normal.length();
                if (len < 1.0E-6F) normal.set(0, 0, -1); // right on the box: any way out of it will do
                else normal.div(len);
                dist = (len - pad) * unit;
            }
            if (dist < best) {
                best = dist;
                Vector3f point = new Vector3f(surface).add(new Vector3f(normal).mul(pad));
                bestPoint = b.toBody().transformPosition(point);
                bestNormal = b.toBody().transformDirection(normal).normalize();
            }
        }
        if (bestPoint == null) return new Contact(rel, new Vec3(0, 1, 0), Double.MAX_VALUE);
        return new Contact(new Vec3(bestPoint.x, bestPoint.y, bestPoint.z), new Vec3(bestNormal.x, bestNormal.y, bestNormal.z), best);
    }
}
