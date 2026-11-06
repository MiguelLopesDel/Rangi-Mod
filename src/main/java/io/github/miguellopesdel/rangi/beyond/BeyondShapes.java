package io.github.miguellopesdel.rangi.beyond;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/**
 * Solid shapes laid into a world of the beyond, block by block: each knows its bounds and which
 * block (if any) it puts at a point. They are pure geometry, so a chunk can be stamped with the
 * parts that fall inside it alone, in any order, and the seams match.
 */
final class BeyondShapes {
    private BeyondShapes() {
    }

    abstract static class Shape {
        final BoundingBox box;

        Shape(BoundingBox box) {
            this.box = box;
        }

        /** The block this shape puts at that point, or null where it puts nothing. */
        abstract BlockState at(int x, int y, int z);
    }

    static BoundingBox around(Vec3 a, Vec3 b, double pad) {
        return new BoundingBox((int) Math.floor(Math.min(a.x, b.x) - pad), (int) Math.floor(Math.min(a.y, b.y) - pad), (int) Math.floor(Math.min(a.z, b.z) - pad),
                (int) Math.ceil(Math.max(a.x, b.x) + pad), (int) Math.ceil(Math.max(a.y, b.y) + pad), (int) Math.ceil(Math.max(a.z, b.z) + pad));
    }

    /** A ball; with air, a hollow carved out of whatever is there. */
    static Shape ball(Vec3 c, double r, BlockState state) {
        return new Shape(around(c, c, r)) {
            @Override
            BlockState at(int x, int y, int z) {
                double dx = x + 0.5 - c.x, dy = y + 0.5 - c.y, dz = z + 0.5 - c.z;
                return dx * dx + dy * dy + dz * dz <= r * r ? state : null;
            }
        };
    }

    /** A rod from a to b, ra thick at a and rb at b: trunks, spires, ribs, bones. */
    static Shape rod(Vec3 a, Vec3 b, double ra, double rb, BlockState state) {
        Vec3 ab = b.subtract(a);
        double len2 = Math.max(1.0E-6, ab.lengthSqr());
        return new Shape(around(a, b, Math.max(ra, rb))) {
            @Override
            BlockState at(int x, int y, int z) {
                double px = x + 0.5 - a.x, py = y + 0.5 - a.y, pz = z + 0.5 - a.z;
                double t = Math.max(0, Math.min(1, (px * ab.x + py * ab.y + pz * ab.z) / len2));
                double dx = px - ab.x * t, dy = py - ab.y * t, dz = pz - ab.z * t;
                double r = ra + (rb - ra) * t;
                return dx * dx + dy * dy + dz * dz <= r * r ? state : null;
            }
        };
    }

    /**
     * A rod whose skin carries veins of light winding round it as it goes (four, a turn every
     * so often), its heart solid: the limbs of a tree made of light.
     */
    static Shape veinedRod(Vec3 a, Vec3 b, double ra, double rb, BlockState body, BlockState vein) {
        Vec3 ab = b.subtract(a);
        double len = Math.max(1.0E-3, ab.length());
        Vec3 axis = ab.scale(1 / len);
        Vec3 u = axis.cross(Math.abs(axis.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize(), v = axis.cross(u);
        return new Shape(around(a, b, Math.max(ra, rb))) {
            @Override
            BlockState at(int x, int y, int z) {
                double px = x + 0.5 - a.x, py = y + 0.5 - a.y, pz = z + 0.5 - a.z;
                double along = px * axis.x + py * axis.y + pz * axis.z;
                double t = Math.max(0, Math.min(1, along / len));
                double dx = px - ab.x * t, dy = py - ab.y * t, dz = pz - ab.z * t;
                double d2 = dx * dx + dy * dy + dz * dz, r = ra + (rb - ra) * t;
                if (d2 > r * r) return null;
                if (d2 < (r - 1.6) * (r - 1.6)) return body;
                double angle = Math.atan2(dx * v.x + dy * v.y + dz * v.z, dx * u.x + dy * u.y + dz * u.z);
                double stripe = angle / (Math.PI * 2) * 4 + t * len / 18;
                return stripe - Math.floor(stripe) < 0.14 ? vein : body;
            }
        };
    }

    /** A ring of thickness r around an axis n (unit) through c, its circle R across. */
    static Shape torus(Vec3 c, Vec3 n, double big, double r, BlockState state, BlockState alternate) {
        return new Shape(around(c, c, big + r)) {
            @Override
            BlockState at(int x, int y, int z) {
                double px = x + 0.5 - c.x, py = y + 0.5 - c.y, pz = z + 0.5 - c.z;
                double along = px * n.x + py * n.y + pz * n.z;
                double ix = px - n.x * along, iy = py - n.y * along, iz = pz - n.z * along;
                double out = Math.sqrt(ix * ix + iy * iy + iz * iz) - big;
                if (out * out + along * along > r * r) return null;
                if (alternate == null) return state;
                // banded: slanted stripes of the two
                return Math.floorMod((x + y + z) >> 2, 2) == 0 ? state : alternate;
            }
        };
    }

    /**
     * An upright slab turned by yaw: half sizes hx, hy, hz; on its faces, with windows, lit
     * openings in a grid, every so often.
     */
    static Shape slab(Vec3 c, double hx, double hy, double hz, double yaw, BlockState state, BlockState windows, long seed) {
        double reach = Math.sqrt(hx * hx + hz * hz);
        double cos = Math.cos(yaw), sin = Math.sin(yaw);
        BoundingBox box = new BoundingBox((int) Math.floor(c.x - reach), (int) Math.floor(c.y - hy), (int) Math.floor(c.z - reach),
                (int) Math.ceil(c.x + reach), (int) Math.ceil(c.y + hy), (int) Math.ceil(c.z + reach));
        return new Shape(box) {
            @Override
            BlockState at(int x, int y, int z) {
                double px = x + 0.5 - c.x, py = y + 0.5 - c.y, pz = z + 0.5 - c.z;
                double lx = px * cos + pz * sin, lz = -px * sin + pz * cos;
                if (Math.abs(lx) > hx || Math.abs(py) > hy || Math.abs(lz) > hz) return null;
                if (windows == null) return state;
                boolean face = Math.abs(lx) > hx - 1 || Math.abs(lz) > hz - 1;
                int row = (int) Math.floor(py + hy), col = (int) Math.floor((Math.abs(lx) > hx - 1 ? lz : lx) + 64);
                if (face && row % 4 == 1 && col % 3 == 0 && (BeyondAtlas.mix(seed + row * 31L + col) & 3) != 0) return windows;
                return state;
            }
        };
    }

    /** An eye: white, its iris and its pupil all the way through, looking along gaze (unit). */
    static Shape eye(Vec3 c, double r, Vec3 gaze, BlockState iris) {
        BlockState white = Blocks.WHITE_CONCRETE.defaultBlockState(), pupil = Blocks.BLACK_CONCRETE.defaultBlockState();
        return new Shape(around(c, c, r)) {
            @Override
            BlockState at(int x, int y, int z) {
                double dx = x + 0.5 - c.x, dy = y + 0.5 - c.y, dz = z + 0.5 - c.z;
                double d2 = dx * dx + dy * dy + dz * dz;
                if (d2 > r * r) return null;
                double d = Math.sqrt(Math.max(1.0E-6, d2));
                double look = (dx * gaze.x + dy * gaze.y + dz * gaze.z) / d;
                if (d < r * 0.6) return white; // the inside, never seen
                if (look > 0.93) return pupil;
                if (look > 0.8) return iris;
                return white;
            }
        };
    }
}
