package io.github.miguellopesdel.rangi.arms;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UprootTest {
    @BeforeAll
    static void registries() {
        io.github.miguellopesdel.rangi.limbo.VanillaTestBootstrap.initialize();
        // the ground's tags, as the game loads them (what is the ground and not built)
        Map<net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block>, List<net.minecraft.core.Holder<net.minecraft.world.level.block.Block>>> tags = new HashMap<>();
        tags.put(net.minecraft.tags.BlockTags.DIRT, List.of(Blocks.DIRT.builtInRegistryHolder(), Blocks.GRASS_BLOCK.builtInRegistryHolder()));
        tags.put(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD, List.of(Blocks.STONE.builtInRegistryHolder()));
        net.minecraft.core.registries.BuiltInRegistries.BLOCK.bindTags(tags);
    }

    /** Ground of dirt and stone below 64, and whatever is put on it. */
    private static final class World implements BlockGetter {
        final Map<BlockPos, BlockState> put = new HashMap<>();
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) {
            BlockState s = put.get(pos);
            if (s != null) return s;
            return pos.getY() < 60 ? Blocks.STONE.defaultBlockState() : pos.getY() < 64 ? Blocks.DIRT.defaultBlockState() : Blocks.AIR.defaultBlockState();
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
    }

    /** A little house of planks on the ground, a glass window, a stone pillar beside it touching nothing built. */
    private static World village() {
        World w = new World();
        for (int x = 0; x < 5; x++)
            for (int z = 0; z < 5; z++)
                for (int y = 64; y < 68; y++) {
                    boolean wall = x == 0 || x == 4 || z == 0 || z == 4 || y == 67;
                    if (wall) w.put.put(new BlockPos(x, y, z), Blocks.OAK_PLANKS.defaultBlockState());
                }
        w.put.put(new BlockPos(2, 65, 0), Blocks.GLASS.defaultBlockState());
        w.put.put(new BlockPos(10, 64, 10), Blocks.COBBLESTONE.defaultBlockState());
        return w;
    }

    @Test
    void aBlockIsTakenAloneASetByItsKindAStructureWholeWithoutTheGround() {
        World w = village();
        BlockPos wall = new BlockPos(0, 65, 2);
        assertEquals(List.of(wall), Uproot.select(w, wall, Uproot.Scope.BLOCK, Uproot.MOST));
        List<BlockPos> set = Uproot.select(w, wall, Uproot.Scope.SET, Uproot.MOST);
        assertTrue(set.stream().allMatch(p -> w.getBlockState(p).is(Blocks.OAK_PLANKS)), "a set of more than one kind");
        assertTrue(!set.contains(new BlockPos(2, 65, 0)), "the glass is not of the set");
        List<BlockPos> house = Uproot.select(w, wall, Uproot.Scope.STRUCTURE, Uproot.MOST);
        assertTrue(house.contains(new BlockPos(2, 65, 0)), "the window was left");
        assertEquals(set.size() + 1, house.size(), "the house is its planks and its window");
        assertTrue(house.stream().noneMatch(p -> p.getY() < 64), "the ground went with the house");
        assertTrue(!house.contains(new BlockPos(10, 64, 10)), "something not touching it went with it");
    }

    @Test
    void onBareGroundAStructureIsALumpOfIt() {
        World w = new World();
        List<BlockPos> lump = Uproot.select(w, new BlockPos(30, 63, 30), Uproot.Scope.STRUCTURE, Uproot.MOST);
        assertTrue(lump.size() > 60, "a lump of " + lump.size());
        assertTrue(lump.stream().allMatch(p -> Math.abs(p.getX() - 30) <= 4 && Math.abs(p.getZ() - 30) <= 4 && p.getY() >= 63 - 6), "a lump too wide or deep");
        assertTrue(Uproot.select(w, new BlockPos(30, 70, 30), Uproot.Scope.STRUCTURE, Uproot.MOST).isEmpty(), "air taken");
    }

    @Test
    void turnedAQuarterAPieceLandsAsItsBlocksTurn() {
        // a block east of the origin, turned once, lands north of it, and a stair facing east then faces north
        BlockPos at = new BlockPos(100, 70, -20);
        assertEquals(at.north(), Uproot.landing(at, new BlockPos(1, 0, 0), 1));
        assertEquals(at.offset(-1, 3, 0), Uproot.landing(at, new BlockPos(1, 3, 0), 2));
        BlockState stair = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, net.minecraft.core.Direction.EAST);
        assertEquals(net.minecraft.core.Direction.NORTH, stair.rotate(Rotation.COUNTERCLOCKWISE_90).getValue(StairBlock.FACING));
        for (int turns = 0; turns < 4; turns++) assertEquals(at, Uproot.landing(at, BlockPos.ZERO, turns));
    }
    @Test
    void theRotatedPiecesCentreFollowsUpwardAndDownwardAim() {
        var eye=new net.minecraft.world.phys.Vec3(20,70,-3);
        var centre=new net.minecraft.world.phys.Vec3(.5,3,.5);
        var up=new net.minecraft.world.phys.Vec3(0,1,0);
        var down=new net.minecraft.world.phys.Vec3(0,-1,0);
        var a=Uproot.heldPosition(eye,up,4,centre,Math.PI/2,0,0,1,0);
        var b=Uproot.heldPosition(eye,down,4,centre,Math.PI/2,0,0,1,0);
        var rotated=new net.minecraft.world.phys.Vec3(.5,3,-.5);
        assertEquals(0,a.add(rotated).distanceTo(eye.add(up.scale(10.2))),1e-8);
        assertEquals(0,b.add(rotated).distanceTo(eye.add(down.scale(10.2))),1e-8);
    }

    @Test
    void wheeledFartherOrNearerAPieceStaysOnTheAimAndNeverInItsOwner() {
        Vec3 eye = new Vec3(0, 80, 0), look = new Vec3(0.3, 0.8, 0.52).normalize(), centre = new Vec3(0, 1.5, 0);
        for (double ahead : new double[]{3, 12, 40, Uproot.FARTHEST}) {
            Vec3 held = Uproot.heldPosition(eye, look, 3, centre, 0, 0, 0, 1, 0, ahead).add(centre);
            // its middle on the aim, so far out (give or take its little sway)
            assertEquals(ahead, held.subtract(eye).dot(look), 0.3);
            assertTrue(held.subtract(eye).subtract(look.scale(held.subtract(eye).dot(look))).length() < 0.3, "off the aim at " + ahead);
        }
        // never nearer than its own size from its owner
        for (double radius : new double[]{0.9, 4, 20}) assertTrue(Uproot.nearest(radius) > radius * 0.75, "held inside its owner");
    }

    @Test
    void anyBlockCanBeTornUpUnbreakableOrNot() {
        World w = new World();
        for (var block : new net.minecraft.world.level.block.Block[]{Blocks.BEDROCK, Blocks.COMMAND_BLOCK, Blocks.BARRIER, Blocks.END_PORTAL_FRAME}) {
            BlockPos at = new BlockPos(5, 70, 5);
            w.put.put(at, block.defaultBlockState());
            assertEquals(List.of(at), Uproot.select(w, at, Uproot.Scope.BLOCK, Uproot.MOST), block + " cannot be taken");
        }
        // but not nothing, and not a liquid
        assertTrue(Uproot.select(w, new BlockPos(5, 90, 5), Uproot.Scope.BLOCK, Uproot.MOST).isEmpty(), "air taken");
        w.put.put(new BlockPos(6, 70, 5), Blocks.WATER.defaultBlockState());
        assertTrue(Uproot.select(w, new BlockPos(6, 70, 5), Uproot.Scope.BLOCK, Uproot.MOST).isEmpty(), "water taken");
    }

    @Test
    void whatCannotBeBrokenGoesOnlyWhenItIsWhatIsAimedAt() {
        World w = village();
        // bedrock under the house and beside it, a row of it
        for (int x = 0; x < 5; x++) w.put.put(new BlockPos(x, 63, 0), Blocks.BEDROCK.defaultBlockState());
        w.put.put(new BlockPos(2, 66, 1), Blocks.COMMAND_BLOCK.defaultBlockState()); // inside it, against the wall
        // the house, taken whole, leaves them where they are
        List<BlockPos> house = Uproot.select(w, new BlockPos(0, 65, 2), Uproot.Scope.STRUCTURE, Uproot.MOST);
        assertTrue(house.stream().noneMatch(p -> w.getBlockState(p).getDestroySpeed(w, p) < 0), "the house took what cannot be broken with it");
        // aimed at, the row of bedrock goes, all of it
        assertEquals(5, Uproot.select(w, new BlockPos(2, 63, 0), Uproot.Scope.SET, Uproot.MOST).size(), "the bedrock aimed at");
        // and the command block alone
        assertEquals(List.of(new BlockPos(2, 66, 1)), Uproot.select(w, new BlockPos(2, 66, 1), Uproot.Scope.BLOCK, Uproot.MOST));
        // a lump of the ground about bedrock aimed at takes it; one about plain ground does not
        assertTrue(Uproot.select(w, new BlockPos(2, 63, 0), Uproot.Scope.STRUCTURE, Uproot.MOST).contains(new BlockPos(2, 63, 0)));
        assertTrue(Uproot.select(w, new BlockPos(2, 62, 2), Uproot.Scope.STRUCTURE, Uproot.MOST).stream()
                .noneMatch(p -> w.getBlockState(p).is(Blocks.BEDROCK)), "a lump of earth took the bedrock by it");
    }
}
