package io.github.miguellopesdel.rangi.limbo;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The colossal gothic cathedral-necropolis standing on a Citadel's platform. Original design:
 * a cruciform cathedral (nave with aisles, transept, crossing tower, apse with a golden
 * reredos and Rangi's throne, twin-towered west front with a giant portal and rose window,
 * flying buttresses) and a plaza with an army of statues in formation.
 *
 * <p>Pure voxel function of local (x, z) and absolute y. The nave runs along z: the west front
 * (entrance) faces +z, the apse is at -z.
 */
final class LimboCathedral {
    private static final int F = LimboArchitecture.PLATFORM_Y;   // floor level (64)

    // nave
    private static final int NAVE_HW = 44;            // interior half width
    private static final int WALL = 3;
    private static final int NAVE_Z0 = -180;
    private static final int NAVE_Z1 = 180;
    private static final int SPRING = F + 90;         // vault springline
    private static final double VAULT_K = 0.8;
    private static final int BAY = 24;
    private static final int PIER = 6;
    private static final int ARCADE_SPRING = F + 34;
    // aisles
    private static final int AISLE_IN = NAVE_HW + WALL;   // 47
    private static final int AISLE_OUT = 75;
    private static final int AISLE_CENTER = 61;
    private static final int AISLE_HW = 14;
    // buttresses
    private static final int BUTTRESS_IN = AISLE_OUT + WALL;  // 78
    private static final int BUTTRESS_OUT = 100;
    // transept (runs along x)
    private static final int TRANSEPT_X = 150;
    // crossing tower
    private static final int LANTERN_BASE = F + 240;   // square tower -> octagonal lantern
    private static final int LANTERN_TOP = F + 300;
    private static final int CROSSING_TOP = LANTERN_TOP - 4;
    private static final int SPIRE_TOP = F + 430;
    private static final double LANTERN_R = 40.0;
    // radiating chapels around the apse (chevet)
    private static final double CHAPEL_RING = 57.0;
    private static final double CHAPEL_R = 13.0;
    private static final double[] CHAPEL_ANGLES = {-62, -31, 0, 31, 62};
    // west front
    private static final int FRONT_Z = NAVE_Z1;          // 180
    private static final int TOWER_Z1 = 222;
    private static final int TOWER_X0 = 38;
    private static final int TOWER_X1 = 80;
    private static final int TOWER_TOP = F + 250;
    private static final int TOWER_SPIRE = F + 360;
    // plaza
    private static final int PLAZA_Z0 = 230;
    private static final int PLAZA_Z1 = 288;

    // palette
    private static final BlockState MAIN = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
    private static final BlockState TRIM = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
    private static final BlockState PIER_STONE = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
    private static final BlockState ROOF = Blocks.DEEPSLATE_TILES.defaultBlockState();
    private static final BlockState CHISELED = Blocks.CHISELED_DEEPSLATE.defaultBlockState();
    private static final BlockState GILDED = Blocks.GILDED_BLACKSTONE.defaultBlockState();
    private static final BlockState GOLD = Blocks.GOLD_BLOCK.defaultBlockState();
    private static final BlockState OBSIDIAN = Blocks.OBSIDIAN.defaultBlockState();
    private static final BlockState FLOOR_A = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
    private static final BlockState FLOOR_B = Blocks.POLISHED_BLACKSTONE.defaultBlockState();
    private static final BlockState CARPET = Blocks.PURPLE_CARPET.defaultBlockState();
    private static final BlockState GLASS_PURPLE = Blocks.PURPLE_STAINED_GLASS.defaultBlockState();
    private static final BlockState GLASS_MAGENTA = Blocks.MAGENTA_STAINED_GLASS.defaultBlockState();
    private static final BlockState GLASS_YELLOW = Blocks.YELLOW_STAINED_GLASS.defaultBlockState();
    private static final BlockState GLASS_ORANGE = Blocks.ORANGE_STAINED_GLASS.defaultBlockState();
    private static final BlockState GLASS_LIME = Blocks.LIME_STAINED_GLASS.defaultBlockState();
    private static final BlockState SHROOMLIGHT = Blocks.SHROOMLIGHT.defaultBlockState();
    private static final BlockState PURPLE_LIGHT = Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState();
    private static final BlockState GREEN_LIGHT = Blocks.VERDANT_FROGLIGHT.defaultBlockState();
    private static final BlockState CHAIN = Blocks.CHAIN.defaultBlockState();
    private static final BlockState SOUL_LANTERN = Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
    private static final BlockState CANDLES = Blocks.CANDLE.defaultBlockState()
            .setValue(CandleBlock.CANDLES, 4).setValue(CandleBlock.LIT, true);
    private static final BlockState CRACKED = Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState();
    private static final BlockState TERRACOTTA = Blocks.TERRACOTTA.defaultBlockState();
    private static final BlockState TERRACOTTA_DARK = Blocks.BROWN_TERRACOTTA.defaultBlockState();
    private static final BlockState HEAD = Blocks.PACKED_MUD.defaultBlockState();
    private static final BlockState STAIRS_UP = Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState();

    private LimboCathedral() {
    }

    /** Footprint test: does this column hold any of the cathedral? */
    static boolean covers(int x, int z) {
        int ax = Math.abs(x);
        if (z >= NAVE_Z0 - 75 && z <= TOWER_Z1 && ax <= BUTTRESS_OUT) {
            return true;
        }
        if (Math.abs(z) <= NAVE_HW + WALL + 6 && ax <= TRANSEPT_X + 3) {
            return true;
        }
        return z >= PLAZA_Z0 - 8 && z <= PLAZA_Z1 && ax <= 110;
    }

    /** Writes the column. Floor y ({@link #F}) and above only; the platform supplies the rest. */
    static void column(int x, int z, LimboArchitecture.Writer w) {
        int top = maxY(x, z);
        for (int y = F; y <= top; y++) {
            BlockState s = at(x, y, z);
            if (s != null) {
                w.set(y, s);
            }
        }
    }

    private static int maxY(int x, int z) {
        int ax = Math.abs(x);
        if (ax <= NAVE_HW + WALL + 4 && Math.abs(z) <= NAVE_HW + WALL + 4) {
            return SPIRE_TOP + 14;
        }
        if (z >= FRONT_Z && z <= TOWER_Z1 && ax >= TOWER_X0 - 2 && ax <= TOWER_X1 + 2) {
            return TOWER_SPIRE + 4;
        }
        return F + 200;
    }

    // ------------------------------------------------------------------ voxel

    private static BlockState at(int x, int y, int z) {
        int ax = Math.abs(x);
        int az = Math.abs(z);

        // ---- open spaces (interiors) take priority over shells, decorations over spaces
        boolean naveZone = z >= NAVE_Z0 && z <= FRONT_Z;
        boolean transeptZone = ax <= TRANSEPT_X - WALL && az <= NAVE_HW + WALL;
        boolean crossing = ax <= NAVE_HW + WALL && az <= NAVE_HW + WALL;
        double apseR = Math.hypot(x, z - NAVE_Z0);
        boolean apseZone = z < NAVE_Z0 && apseR <= NAVE_HW + WALL;

        boolean inside = (naveZone && insideHall(ax, y)) || (transeptZone && insideHall(az, y))
                || (apseZone && insideHall(apseR, y)) || (crossing && insideCrossing(ax, az, y))
                || (naveZone && insideAisle(ax, y, z));

        if (inside) {
            return interiorDetail(x, y, z, ax, az, naveZone, transeptZone, apseZone);
        }

        // ---- floor of everything under a roof
        if (y == F && ((naveZone && ax <= AISLE_OUT) || transeptZone || apseZone)) {
            return floor(x, z, ax);
        }

        // ---- crossing tower and central spire
        BlockState tower = crossingTower(ax, az, y);
        if (tower != null) {
            return tower;
        }
        // ---- west front: twin towers, façade, portal, rose window
        BlockState front = westFront(x, y, z, ax);
        if (front != null) {
            return front;
        }
        // ---- radiating chapels around the apse
        if (z < NAVE_Z0) {
            BlockState s = chapels(x, y, z);
            if (s != null) {
                return s.isAir() ? null : s;
            }
        }
        // ---- pinnacles crowning the nave walls and the aisle walls at every pier
        if (naveZone && z > NAVE_Z0 + 4 && z < FRONT_Z - 4 && !(az <= NAVE_HW + WALL + 6)) {
            BlockState s = wallPinnacle(ax, y, z);
            if (s != null) {
                return s;
            }
        }
        // ---- hall shells
        if (naveZone && ax <= AISLE_OUT + WALL) {
            BlockState s = hallShell(ax, y, z, true);
            if (s != null) {
                return s;
            }
        }
        if (transeptZone || (ax <= TRANSEPT_X + WALL && az <= NAVE_HW + WALL)) {
            BlockState s = transeptShell(ax, az, x, y, z);
            if (s != null) {
                return s;
            }
        }
        if (z < NAVE_Z0 && apseR <= NAVE_HW + WALL) {
            BlockState s = apseShell(apseR, x, y, z);
            if (s != null) {
                return s;
            }
        }
        // ---- flying buttresses along the nave
        if (z > NAVE_Z0 + 10 && z < FRONT_Z - 10 && !(az <= NAVE_HW + WALL + 6)) {
            BlockState s = buttress(ax, y, z);
            if (s != null) {
                return s;
            }
        }
        // ---- plaza: the army of statues
        if (z >= PLAZA_Z0 && z <= PLAZA_Z1 && ax <= 104) {
            return statue(x, y, z);
        }
        return null;
    }

    // ------------------------------------------------------------------ halls

    /** Pointed (equilateral) arch: height above the springline at offset u from the centre. */
    private static double arch(double u, double halfWidth) {
        double a = Math.abs(u) + halfWidth;
        double r2 = 4.0 * halfWidth * halfWidth - a * a;
        return r2 <= 0 ? 0 : Math.sqrt(r2);
    }

    private static double vaultUnder(double u) {
        return SPRING + VAULT_K * arch(u, NAVE_HW);
    }

    private static boolean insideHall(double u, int y) {
        return u < NAVE_HW && y > F && y < vaultUnder(u);
    }

    private static boolean insideAisle(int ax, int y, int z) {
        if (ax <= AISLE_IN || ax >= AISLE_OUT || y <= F) {
            return false;
        }
        double aisleVault = ARCADE_SPRING + 0.9 * arch(ax - AISLE_CENTER, AISLE_HW);
        if (y < aisleVault) {
            return true;
        }
        return false;
    }

    private static boolean insideCrossing(int ax, int az, int y) {
        if (ax >= NAVE_HW || az >= NAVE_HW || y <= F || y >= CROSSING_TOP) {
            return false;
        }
        return y < LANTERN_BASE || Math.max(Math.max(ax, az), (ax + az) * 0.7071) < LANTERN_R - 3;
    }

    /** Steep gothic roof: ridge high above the vault, eaves just over the clerestory. */
    private static double naveRoof(double u) {
        return F + 188 - u * 1.8;
    }

    /** Nave wall with arcade, clerestory, attic; aisle vault, outer wall and lean-to roof. */
    private static BlockState hallShell(int ax, int y, int z, boolean withAisles) {
        int bay = Math.floorMod(z, BAY);
        boolean pier = bay < PIER;
        // nave vault shell and roof
        if (ax < NAVE_HW) {
            double vu = vaultUnder(ax);
            if (y >= vu && y < vu + WALL) {
                return rib(ax, z) ? TRIM : MAIN;
            }
            double roof = naveRoof(ax);
            if (y >= roof - 2 && y <= roof) {
                return roofTile(ax, z);
            }
            if (ax <= 1 && y > roof && y <= roof + 3 && Math.floorMod(z, 6) < 2) {
                return TRIM; // ridge cresting
            }
            return null;
        }
        // nave walls (arcade below, clerestory, attic up to the roof)
        if (ax <= AISLE_IN) {
            double roof = naveRoof(ax);
            if (y > roof) {
                return null;
            }
            if (y >= roof - 2) {
                return ROOF;
            }
            if (y < F + 58 && !pier) {
                double open = ARCADE_SPRING + arch(bay - (PIER + BAY) / 2.0, (BAY - PIER) / 2.0);
                if (y < open) {
                    return null; // arcade opening into the aisle
                }
            }
            if (!pier && bay >= 9 && bay <= 21 && y >= F + 62) {
                double top = F + 80 + arch(bay - 15, 6);
                if (y < top) {
                    return ax == NAVE_HW + 1 ? clerestoryGlass(y, bay) : null;
                }
            }
            return pier ? PIER_STONE : wall(ax, y, z);
        }
        if (!withAisles) {
            return null;
        }
        // aisle vault shell
        if (ax < AISLE_OUT) {
            double av = ARCADE_SPRING + 0.9 * arch(ax - AISLE_CENTER, AISLE_HW);
            if (y >= av && y < av + 2) {
                return MAIN;
            }
            double lean = F + 66 - (ax - AISLE_IN) * 0.6;
            if (y >= lean - 1 && y <= lean) {
                return ROOF;
            }
            return null;
        }
        // aisle outer wall with lancet windows
        if (ax <= AISLE_OUT + WALL) {
            double lean = F + 66 - (ax - AISLE_IN) * 0.6;
            if (y > lean) {
                return null;
            }
            if (!pier && bay >= 9 && bay <= 21 && y > F + 8) {
                double top = F + 22 + arch(bay - 15, 6);
                if (y < top) {
                    return ax == AISLE_OUT + 1 ? (bay % 2 == 0 ? GLASS_MAGENTA : GLASS_PURPLE) : null;
                }
            }
            return pier ? PIER_STONE : MAIN;
        }
        return null;
    }

    /** Wall stone with string courses every 16 and a little weathering. */
    private static BlockState wall(int u, int y, int along) {
        if (y % 16 == 0) {
            return TRIM;
        }
        long h = (long) u * 73856093L ^ (long) y * 19349663L ^ (long) along * 83492791L;
        int r = (int) Math.floorMod(h, 23);
        return r == 0 ? CRACKED : r == 1 ? CHISELED : MAIN;
    }

    /** Roof tiles with darker bands running down the slope. */
    private static BlockState roofTile(int u, int along) {
        return Math.floorMod(along, 12) < 2 ? TRIM : ROOF;
    }

    /** Transverse ribs every bay plus diagonal ribs crossing in each bay. */
    private static boolean rib(int u, int along) {
        int m = Math.floorMod(along, BAY);
        if (m < 2) {
            return true;
        }
        double diag = Math.abs(u / (double) NAVE_HW * (BAY / 2.0) - Math.abs(m - BAY / 2.0));
        return diag < 1.0;
    }

    private static BlockState clerestoryGlass(int y, int bay) {
        if (Math.floorMod(y, 7) == 0 || bay == 15) {
            return TRIM; // tracery
        }
        return (y / 7 + bay) % 3 == 0 ? GLASS_MAGENTA : GLASS_PURPLE;
    }

    private static BlockState transeptShell(int ax, int az, int x, int y, int z) {
        // end walls with rose windows
        if (ax > TRANSEPT_X - WALL && ax <= TRANSEPT_X + WALL && az <= NAVE_HW + WALL) {
            double roof = naveRoof(az);
            if (y > roof) {
                return null;
            }
            double r = Math.hypot(az, y - (F + 78));
            if (r < 24) {
                if (ax == TRANSEPT_X + WALL) {
                    return r > 22.5 ? TRIM : null; // deep reveal around the rose
                }
                return ax == TRANSEPT_X ? roseWindow(r, Math.atan2(y - (F + 78), z)) : (r > 22.5 ? TRIM : null);
            }
            if (y < F + 30 + arch(az, 10) && az < 10) {
                return null; // side door
            }
            return MAIN;
        }
        if (ax > TRANSEPT_X) {
            return null;
        }
        // reuse the nave section rotated: across = az, along = x
        return hallShell(az, y, x, false);
    }

    private static BlockState roseWindow(double r, double angle) {
        if (r < 4) {
            return GILDED;
        }
        if ((r > 11 && r < 13) || r > 22) {
            return TRIM;
        }
        double spoke = Math.abs(((angle + Math.PI) / (Math.PI / 8.0)) % 1.0 - 0.5);
        if (spoke > 0.42) {
            return TRIM;
        }
        return r < 12 ? GLASS_YELLOW : (r < 18 ? GLASS_PURPLE : GLASS_MAGENTA);
    }

    /** A slim pinnacle (2x2 shaft, gilded tip) above the wall tops at each pier. */
    private static BlockState wallPinnacle(int ax, int y, int z) {
        int bay = Math.floorMod(z, BAY);
        if (bay < 2 || bay > 3) {
            return null;
        }
        if (ax >= AISLE_IN - 1 && ax <= AISLE_IN) {
            int base = (int) naveRoof(AISLE_IN) + 1;
            if (y >= base && y <= base + 18) {
                return y >= base + 16 ? GILDED : TRIM;
            }
        }
        if (ax >= AISLE_OUT + 1 && ax <= AISLE_OUT + 2) {
            int base = (int) (F + 66 - (AISLE_OUT + 1 - AISLE_IN) * 0.6) + 1;
            if (y >= base && y <= base + 10) {
                return y >= base + 9 ? GILDED : TRIM;
            }
        }
        return null;
    }

    /** Chevet: five round chapels with conical roofs and golden lancets around the apse. */
    private static BlockState chapels(int x, int y, int z) {
        for (double deg : CHAPEL_ANGLES) {
            double a = Math.toRadians(deg);
            double cx = Math.sin(a) * CHAPEL_RING;
            double cz = NAVE_Z0 - Math.cos(a) * CHAPEL_RING;
            double d = Math.hypot(x - cx, z - cz);
            if (d > CHAPEL_R) {
                continue;
            }
            int h = y - F;
            if (h == 0) {
                return FLOOR_A;
            }
            if (h < 56) {
                if (d < CHAPEL_R - 2) {
                    return h == 1 && d < 2 ? GREEN_LIGHT : Blocks.AIR.defaultBlockState();
                }
                double ang = Math.atan2(x - cx, z - cz);
                double cell = ((ang + Math.PI) / (Math.PI / 6.0)) % 1.0;
                if (cell > 0.35 && cell < 0.65 && h > 8 && h < 40 && d < CHAPEL_R - 0.8) {
                    return h % 5 == 0 ? TRIM : GLASS_ORANGE;
                }
                return h % 14 == 0 ? TRIM : MAIN;
            }
            double rr = CHAPEL_R * (1.0 - (h - 56) / 34.0);
            if (d <= rr && d > rr - 2) {
                return roofTile((int) d, z);
            }
            if (d < 1 && h >= 90 && h <= 96) {
                return h >= 95 ? GILDED : TRIM;
            }
            return Blocks.AIR.defaultBlockState();
        }
        return null;
    }

    // ------------------------------------------------------------------ apse

    private static BlockState apseShell(double r, int x, int y, int z) {
        if (r >= NAVE_HW && r <= NAVE_HW + WALL) {
            double roof = naveRoof(r);
            if (y > roof) {
                return null;
            }
            if (y >= roof - 2) {
                return ROOF;
            }
            double ang = Math.atan2(x, -(z - NAVE_Z0));
            for (double deg : CHAPEL_ANGLES) {
                double off = Math.abs(Math.toDegrees(ang) - deg);
                if (off < 7.5 && y > F && y < F + 22 + arch(off / 7.5 * 6, 6)) {
                    return null; // arch into a radiating chapel
                }
            }
            double cell = ((ang + Math.PI) / (Math.PI / 9.0)) % 1.0;
            if (cell > 0.3 && cell < 0.7 && y > F + 20 && y < F + 75 + arch((cell - 0.5) * 16, 4)
                    && r < NAVE_HW + 1.5) {
                return y % 6 == 0 ? TRIM : ((int) (y / 6) % 2 == 0 ? GLASS_YELLOW : GLASS_ORANGE); // golden lancets
            }
            return MAIN;
        }
        if (r < NAVE_HW) {
            double vu = vaultUnder(r);
            if (y >= vu && y < vu + WALL) {
                return TRIM;
            }
            double roof = naveRoof(r);
            if (y >= roof - 2 && y <= roof) {
                return ROOF;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ interiors

    private static BlockState floor(int x, int z, int ax) {
        if (ax <= 3 && z > NAVE_Z0 + 20 && z < FRONT_Z) {
            return FLOOR_B;
        }
        return ((x >> 2) + (z >> 2) & 1) == 0 ? FLOOR_A : FLOOR_B;
    }

    private static BlockState interiorDetail(int x, int y, int z, int ax, int az, boolean nave, boolean transept, boolean apse) {
        // purple carpet down the nave
        if (y == F + 1 && ax <= 2 && z > NAVE_Z0 + 25 && z < FRONT_Z - 2) {
            return CARPET;
        }
        // candle ledges on the nave piers (facing the nave)
        int bay = Math.floorMod(z, BAY);
        if (nave && ax == NAVE_HW - 1 && bay >= 2 && bay <= 3 && z < NAVE_Z1 - 6) {
            int level = y - F;
            if (level == 11 || level == 27 || level == 43 || level == 59) {
                return TRIM;
            }
            if (level == 12 || level == 28 || level == 44 || level == 60) {
                return CANDLES;
            }
        }
        // hanging soul lanterns on chains from the vault, three per bay
        if (nave && bay == 12 && (ax == 0 || ax == 22) && y >= F + 96) {
            return y == F + 96 ? SOUL_LANTERN : CHAIN;
        }
        // the crossing: a lantern of light falling from the tower, a great chandelier ring
        if (ax < NAVE_HW && az < NAVE_HW && Math.abs(Math.hypot(x, z) - 18) < 0.8 && y == F + 140) {
            return GREEN_LIGHT;
        }
        // apse: golden reredos and Rangi's throne
        if (z < NAVE_Z0 + 6) {
            BlockState s = sanctuary(x, y, z, ax);
            if (s != null) {
                return s;
            }
        }
        return Blocks.AIR.defaultBlockState();
    }

    /** The golden screen behind the throne, the throne and its steps. */
    private static BlockState sanctuary(int x, int y, int z, int ax) {
        // golden reredos (screen) across the apse
        if (z >= NAVE_Z0 - 18 && z <= NAVE_Z0 - 16 && ax <= 26 && y > F && y < F + 70 + arch(ax, 26) * 0.6) {
            int lx = Math.floorMod(x, 6);
            int ly = Math.floorMod(y - F, 8);
            if (lx == 0 || ly == 0) {
                return GOLD;
            }
            if (lx == 3 && ly == 4) {
                return SHROOMLIGHT;
            }
            return z == NAVE_Z0 - 16 ? GLASS_YELLOW : SHROOMLIGHT;
        }
        // three steps up to the dais
        int dz = z - (NAVE_Z0 - 15);
        if (ax <= 18 && dz >= 0 && dz <= 20) {
            int step = dz >= 14 ? 1 : dz >= 7 ? 2 : 3;
            if (y <= F + step) {
                return y == F + step && dz % 7 == 6 ? STAIRS_UP : TRIM;
            }
        }
        // the throne
        if (ax <= 3 && z >= NAVE_Z0 - 14 && z <= NAVE_Z0 - 10 && y > F + 3) {
            boolean back = z <= NAVE_Z0 - 13;
            boolean arm = ax == 3 && y <= F + 6;
            if ((back && y <= F + 14) || arm || y == F + 4) {
                if (back && y >= F + 12) {
                    return ax <= 1 ? PURPLE_LIGHT : GILDED;
                }
                return y == F + 4 ? OBSIDIAN : GILDED;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ towers

    private static BlockState crossingTower(int ax, int az, int y) {
        int m = Math.max(ax, az);
        if (m > NAVE_HW + WALL + 4) {
            return null;
        }
        double o = Math.max(m, (ax + az) * 0.7071);
        // octagonal lantern on top of the square stage, with 8 corner pinnacles
        if (y >= LANTERN_BASE && y < LANTERN_TOP + 34) {
            double vx = LANTERN_R;
            double vz = LANTERN_R * (Math.sqrt(2) - 1);
            double pin = Math.min(Math.hypot(ax - vx, az - vz), Math.hypot(ax - vz, az - vx));
            if (pin <= 3.5) {
                double taper = y < LANTERN_TOP ? 3.5 : 3.5 * (1 - (y - LANTERN_TOP) / 34.0);
                if (pin <= taper) {
                    return y >= LANTERN_TOP + 28 ? GILDED : PIER_STONE;
                }
                return null;
            }
            if (y >= LANTERN_TOP) {
                return spire(ax, az, m, y);
            }
            if (y == LANTERN_BASE && m <= NAVE_HW + WALL && o >= LANTERN_R - 3) {
                return TRIM; // gallery around the lantern
            }
            if (o >= LANTERN_R - 3 && o <= LANTERN_R) {
                double ang = Math.atan2(az, ax);
                double cell = ((ang + Math.PI) / (Math.PI / 16.0)) % 1.0;
                int h = y - LANTERN_BASE;
                if (cell > 0.25 && cell < 0.75 && h > 6 && h < 50 && o < LANTERN_R - 1.5) {
                    return h % 11 == 0 ? TRIM : GLASS_LIME;
                }
                return h % 20 == 0 ? TRIM : MAIN;
            }
            if (y >= CROSSING_TOP && o < LANTERN_R - 3) {
                return TRIM; // lantern ceiling
            }
            return null;
        }
        // square stage walls above the roofs, with tall lancets and corner pinnacles
        if (y >= F + 150 && y < LANTERN_BASE) {
            boolean corner = ax > NAVE_HW - 2 && az > NAVE_HW - 2;
            if (m >= NAVE_HW && m <= NAVE_HW + WALL) {
                int along = ax >= az ? az : ax;
                boolean lancet = along % 16 > 4 && along % 16 < 12 && (y - F) % 40 > 8 && (y - F) % 40 < 34;
                if (lancet && m == NAVE_HW + 1 && !corner) {
                    return GLASS_LIME;
                }
                return (y - F) % 40 == 0 ? TRIM : MAIN;
            }
            if (y >= CROSSING_TOP && y < CROSSING_TOP + 4 && m < NAVE_HW) {
                return TRIM; // lantern ceiling
            }
            if (corner && m > NAVE_HW + WALL && m <= NAVE_HW + WALL + 4) {
                return PIER_STONE;
            }
            return null;
        }
        if (y >= LANTERN_TOP + 34) {
            return spire(ax, az, m, y);
        }
        return null;
    }

    /** The central spire: octagonal, tapering from the lantern to the gold finial. */
    private static BlockState spire(int ax, int az, int m, int y) {
        if (y > SPIRE_TOP + 14) {
            return null;
        }
        double o = Math.max(m, (ax + az) * 0.7071);
        double f = (double) (y - LANTERN_TOP) / (SPIRE_TOP - LANTERN_TOP);
        double radius = 3 + (LANTERN_R - 5) * Math.pow(Math.max(0, 1 - f), 1.4);
        if (y > SPIRE_TOP) {
            return o <= 1 ? (y > SPIRE_TOP + 9 ? Blocks.END_ROD.defaultBlockState() : GOLD) : null;
        }
        if (o <= radius && o > radius - 2.5) {
            return (y - F) % 24 == 0 ? GILDED : roofTile((int) o, y);
        }
        return null;
    }

    /** West front between and including the twin towers. */
    private static BlockState westFront(int x, int y, int z, int ax) {
        if (z < FRONT_Z || z > TOWER_Z1) {
            return null;
        }
        // twin towers
        if (ax >= TOWER_X0 && ax <= TOWER_X1) {
            int cx = (TOWER_X0 + TOWER_X1) / 2;
            int cz = (FRONT_Z + TOWER_Z1) / 2;
            int lx = ax - cx;
            int lz = z - cz;
            int half = (TOWER_X1 - TOWER_X0) / 2;
            int m = Math.max(Math.abs(lx), Math.abs(lz));
            if (y <= TOWER_TOP) {
                // stepped clasping buttresses on the four corners, shrinking with height
                int step = (y - F) / 60;
                int reach = Math.max(0, 4 - step);
                if (m > half && m <= half + reach && Math.abs(lx) > half - 6 && Math.abs(lz) > half - 6) {
                    return (y - F) % 60 == 0 ? TRIM : PIER_STONE;
                }
                if (m > half) {
                    return null;
                }
                // belfry: tall open arches in the top stage
                if (y > TOWER_TOP - 60 && m > half - WALL) {
                    int along = Math.abs(lx) > Math.abs(lz) ? lz : lx;
                    if (Math.abs(along) < 9 && y < TOWER_TOP - 60 + 14 + arch(along, 9) && y > TOWER_TOP - 52) {
                        return Math.abs(along) == 0 || Math.abs(along) == 1 ? TRIM : null; // paired openings
                    }
                }
                if (m > half - WALL) {
                    boolean faceZ = Math.abs(lz) > half - WALL && Math.abs(lx) <= half - WALL;
                    if (faceZ && Math.abs(lx) < 7 && y < F + 18 + arch(lx, 7)) {
                        return null; // side portals through the towers into the aisles
                    }
                    int along = Math.abs(lx) > Math.abs(lz) ? lz : lx;
                    boolean lancet = Math.abs(along) < 4 && (y - F) % 50 > 14 && (y - F) % 50 < 44 && m == half - 1;
                    if (lancet) {
                        return GLASS_PURPLE;
                    }
                    return (y - F) % 50 == 0 ? TRIM : MAIN;
                }
                if ((y - F) % 25 == 0) {
                    return MAIN; // floors
                }
                return y == F + 1 && m < 3 ? GREEN_LIGHT : null;
            }
            // corner pinnacles and octagonal spire
            if (y <= TOWER_TOP + 30 && Math.abs(lx) > half - 4 && Math.abs(lz) > half - 4) {
                return y > TOWER_TOP + 26 ? GILDED : PIER_STONE;
            }
            double o = Math.max(m, (Math.abs(lx) + Math.abs(lz)) * 0.7071);
            double f = (double) (y - TOWER_TOP) / (TOWER_SPIRE - TOWER_TOP);
            double radius = 2 + (half - 3) * Math.pow(Math.max(0, 1 - f), 1.3);
            if (y <= TOWER_SPIRE && o <= radius && o > radius - 2) {
                return (y - F) % 20 == 0 ? GILDED : ROOF;
            }
            if (y > TOWER_SPIRE && y <= TOWER_SPIRE + 4 && o <= 0.8) {
                return GOLD;
            }
            return null;
        }
        // façade wall between the towers with portal and rose window
        if (ax < TOWER_X0 && z > FRONT_Z && z <= FRONT_Z + 9) {
            double gable = F + 205 - ax * 1.1;
            if (y > gable && !(ax <= 1 && y <= F + 238)) {
                return null;
            }
            int depth = z - FRONT_Z - 1;                   // 0 = inner face (z 180 is the nave itself)
            double portalHw = 14 + depth;                  // stepped archivolts
            if (ax < portalHw && y < F + 32 + arch(ax, portalHw)) {
                if (ax > portalHw - 1.5 && depth > 0) {
                    return TRIM;
                }
                return depth == 0 && y > F + 46 && ax < 8 ? GLASS_YELLOW : null; // tympanum glow
            }
            if (y >= F + 64 && y <= F + 78 && depth >= 1) {
                int nx = Math.floorMod(x, 6);
                if (y == F + 64 || y == F + 78) {
                    return TRIM;
                }
                if (nx >= 2 && nx <= 4) {
                    if (depth == 1 && nx == 3 && y <= F + 70) {
                        return y == F + 70 ? GILDED : (y >= F + 67 ? CHISELED : PIER_STONE); // a crowned statue
                    }
                    return depth == 1 ? null : (y >= F + 76 ? TRIM : null);
                }
            }
            if (ax <= 1 && y > gable - 2 && y <= F + 238) {
                return y >= F + 234 ? GILDED : TRIM; // finial on the gable
            }
            double r = Math.hypot(x, y - (F + 118));
            if (r < 26) {
                return depth == 0 ? roseWindow(r, Math.atan2(y - (F + 118), x)) : (r > 24 ? TRIM : null);
            }
            if (depth >= 2) {
                return y > gable - 2 ? ROOF : null;
            }
            return (y - F) % 20 == 0 ? TRIM : MAIN;
        }
        return null;
    }

    /** Flying buttresses from the aisle roofs to outer piers topped by pinnacles. */
    private static BlockState buttress(int ax, int y, int z) {
        int bay = Math.floorMod(z, BAY);
        if (bay > PIER - 1 || ax <= BUTTRESS_IN - 2) {
            return null;
        }
        boolean core = bay >= 1 && bay <= 4;
        // outer pier with pinnacle
        if (ax >= BUTTRESS_OUT - 6 && ax <= BUTTRESS_OUT) {
            if (y <= F + 84) {
                return core ? PIER_STONE : (y % 20 == 0 ? TRIM : null);
            }
            int tip = F + 84 + (BUTTRESS_OUT - ax) * 6;
            if (core && y <= tip && ax >= BUTTRESS_OUT - 4) {
                return y >= tip - 1 ? GILDED : TRIM;
            }
            return null;
        }
        // the flying arch: from the nave attic down to the outer pier
        if (core && ax > AISLE_OUT && ax < BUTTRESS_OUT - 6) {
            double t = (ax - (double) AISLE_OUT) / (BUTTRESS_OUT - 6 - AISLE_OUT);
            double top = F + 96 - t * 14;
            double under = top - 4 - Math.sin(t * Math.PI) * 6;
            if (y <= top && y >= under) {
                return y == (int) top ? TRIM : MAIN;
            }
        }
        // arch struts across the aisle roof to the nave wall
        if (core && ax > AISLE_IN && ax <= AISLE_OUT) {
            double top = F + 96 + (AISLE_OUT - ax) * 0.2;
            if (y <= top && y >= top - 4) {
                return MAIN;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ plaza

    /** Ranks of statues in formation (an army guarding the cathedral). */
    private static BlockState statue(int x, int y, int z) {
        if (y == F) {
            return ((x + z) & 7) == 0 ? CHISELED : FLOOR_A;
        }
        int ax = Math.abs(x);
        if (ax < 10) {
            return null; // processional way to the portal
        }
        int gx = Math.floorMod(x, 5);
        int gz = Math.floorMod(z - PLAZA_Z0, 6);
        if (gx != 2 || gz != 2) {
            return null;
        }
        int h = y - F;
        return switch (h) {
            case 1 -> TERRACOTTA_DARK;
            case 2 -> TERRACOTTA;
            case 3 -> HEAD;
            default -> null;
        };
    }
}
