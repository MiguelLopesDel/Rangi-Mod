package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.arms.Crush;
import io.github.miguellopesdel.rangi.arms.HandShape;
import io.github.miguellopesdel.rangi.network.UprootMovePacket;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrushHandsTest {
    /** A box of blocks, or (hollow) a little house: walls and a roof, nothing inside. */
    private static List<BlockPos> blocks(int w, int h, int d, boolean hollow) {
        List<BlockPos> out = new ArrayList<>();
        for (int x = 0; x < w; x++)
            for (int y = 0; y < h; y++)
                for (int z = 0; z < d; z++) {
                    boolean shell = x == 0 || x == w - 1 || z == 0 || z == d - 1 || y == h - 1;
                    if (!hollow || shell) out.add(new BlockPos(x - w / 2, y, z - d / 2));
                }
        return out;
    }

    private static ClientUproot.Piece piece(int packed, List<BlockPos> blocks) {
        ClientUproot.Piece p = new ClientUproot.Piece();
        p.cells = blocks.toArray(new BlockPos[0]);
        p.minX = p.minY = p.minZ = Integer.MAX_VALUE;
        p.maxX = p.maxY = p.maxZ = Integer.MIN_VALUE;
        for (BlockPos b : blocks) {
            p.minX = Math.min(p.minX, b.getX()); p.maxX = Math.max(p.maxX, b.getX());
            p.minY = Math.min(p.minY, b.getY()); p.maxY = Math.max(p.maxY, b.getY());
            p.minZ = Math.min(p.minZ, b.getZ()); p.maxZ = Math.max(p.maxZ, b.getZ());
        }
        p.last = new UprootMovePacket(0, Vec3.ZERO, 0, 0, 0, 1, 0, -1, 8, 1, false, packed, 0);
        return p;
    }

    @Test
    void everyWayBreaksItAllByTheTimeItIsGoneAndNeverMendsIt() {
        for (int style = 0; style < Crush.STYLES; style++) {
            double last = 0;
            for (int i = 0; i <= 200; i++) {
                double t = i / 200.0, b = Crush.broken(style, t);
                assertTrue(b >= last - 1e-9, "style " + style + " mends at " + t);
                assertTrue(b >= 0 && b <= 1);
                last = b;
            }
            assertEquals(1, Crush.broken(style, Crush.GONE), 1e-9);
            assertEquals(0, Crush.broken(style, 0.15), 1e-9, "style " + style + " breaks before it is struck");
        }
    }

    @Test
    void itIsCrushedAcrossTheWayItsOwnerSeesItAndBreaksFromWhereItIsStruck() {
        // looking along +z (its right is -x): crushed across its x, its z away
        int packed = Crush.packFor(Crush.CLAP, 0, 0);
        assertEquals(0, Crush.axis(packed));
        assertEquals(-1, Crush.side(packed));
        assertEquals(1, Crush.away(packed));
        // looking along -x: across its z
        packed = Crush.packFor(Crush.CLAP, 0, 90);
        assertEquals(2, Crush.axis(packed));
        assertEquals(-1, Crush.away(packed));
        // the same order every time; each block once
        List<BlockPos> box = blocks(7, 5, 6, false);
        int n = box.size();
        int[] xs = new int[n], ys = new int[n], zs = new int[n];
        for (int i = 0; i < n; i++) { xs[i] = box.get(i).getX(); ys[i] = box.get(i).getY(); zs[i] = box.get(i).getZ(); }
        for (int style = 0; style < Crush.STYLES; style++) {
            int[] order = Crush.order(Crush.pack(style, 0, 1, 1), xs, ys, zs);
            assertArrayEquals(order, Crush.order(Crush.pack(style, 0, 1, 1), xs, ys, zs));
            assertEquals(n, java.util.Arrays.stream(order).distinct().count());
        }
        // pounded: the top first (give or take a little crumbling); clapped: its two sides first
        int[] pounded = Crush.order(Crush.pack(Crush.POUND, 0, 1, 1), xs, ys, zs);
        for (int k = 0; k < n / 5; k++) assertTrue(ys[pounded[k]] >= 3, "pounded from below");
        int[] clapped = Crush.order(Crush.pack(Crush.CLAP, 0, 1, 1), xs, ys, zs);
        for (int k = 0; k < n / 5; k++) assertTrue(Math.abs(xs[clapped[k]]) >= 2, "clapped from its middle");
    }

    @Test
    void handsBearOnWhatIsLeftOfItButNeverGoIntoIt() {
        ClientUproot.Pose at = new ClientUproot.Pose(new Vec3(10, 70, 10), 0.7F, 0, 0, 1);
        for (int axis : new int[]{0, 2})
            for (boolean hollow : new boolean[]{false, true})
                for (int[] size : new int[][]{{1, 1, 1}, {5, 9, 4}, {14, 6, 20}}) {
                    List<BlockPos> blocks = blocks(size[0], size[1], size[2], hollow);
                    for (int style = 0; style < Crush.STYLES; style++) {
                        ClientUproot.Piece p = piece(Crush.pack(style, axis, -1, 1), blocks);
                        String what = "style " + style + " axis " + axis + (hollow ? " hollow " : " ") + java.util.Arrays.toString(size);
                        boolean touched = false;
                        for (int i = 0; i <= 160; i++) {
                            double t = i / 200.0;
                            // (as it is as the hands come: what a blow breaks breaks as they get there)
                            CrushHands.breakTo(p, t - 1e-6);
                            List<BlockPos> left = new ArrayList<>();
                            for (int k = 0; k < p.cells.length; k++) if (!p.crushGone.get(k)) left.add(p.cells[k]);
                            if (left.isEmpty()) continue;
                            HandShape.Pose[] hands = CrushHands.hands(p, at, t);
                            for (HandShape.Pose hand : hands) {
                                HandShape.Palm palm = HandShape.palm(hand);
                                Vec3 c = at.local(palm.centre());
                                double thick = palm.thick().length();
                                // the palm's slab (its middle, out to either face): none of what is left in it
                                Vec3 normal = at.unturn(palm.thick()).normalize();
                                for (BlockPos b : left) {
                                    Vec3 bc = new Vec3(b.getX(), b.getY() + 0.5, b.getZ());
                                    Vec3 rel = bc.subtract(c);
                                    double along = Math.abs(rel.dot(normal));
                                    double inPlane = rel.subtract(normal.scale(rel.dot(normal))).length();
                                    // (a block whose middle is within the palm's breadth, and whose near face is within its thickness)
                                    if (inPlane < 0.3 * hand.len() && along - 0.5 < thick - 1e-6)
                                        throw new AssertionError(what + ": a palm into what is left at " + t);
                                    if (inPlane < 0.3 * hand.len() && along - 0.5 < thick + 0.1) touched = true;
                                }
                            }
                        }
                        assertTrue(touched, what + ": the hands never bear on it");
                    }
                }
    }
}
