package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.ability.Targeting;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Authority of Germination: living things grow violently. Something alive or organic must be
 * there to grow from (a sapling, a plant, grass, soil, wood, leaves...).
 * <ul>
 *   <li>a sapling, fungus or mushroom: a giant of its kind, 24-40 blocks, roots, boughs, crown;</li>
 *   <li>grass or soil: a whole forest in seconds (or, in restore mode, the land recovers: bare soil
 *       grasses over and every plant around grows);</li>
 *   <li>a creature standing on living ground: huge roots close around it.</li>
 * </ul>
 * Everything is placed over several ticks, so even a giant never stalls the server.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Germination {
    public static final int GROW = 0, RESTORE = 1, MODES = 6;
    private static final double RANGE = 64.0;
    private static final int BLOCKS_PER_TICK = 600;

    /** Work being done in a level: blocks to place, then actions (sapling growth, bone meal). */
    private static final class Job {
        final ServerLevel level;
        final java.util.UUID owner;
        final ArrayDeque<Map.Entry<BlockPos, BlockState>> blocks = new ArrayDeque<>();
        final ArrayDeque<Runnable> actions = new ArrayDeque<>();

        Job(ServerLevel level) {
            this.level = level;
            net.minecraft.world.entity.Entity actor = io.github.miguellopesdel.rangi.limbo.LimboProtection.actor();
            this.owner = actor == null ? null : actor.getUUID();
        }
    }

    private static final List<Job> JOBS = new ArrayList<>();

    private Germination() {
    }

    public static void cycleMode(ServerPlayer player) {
        int mode = (RangiPowers.mode(player, RangiAbility.GERMINATION) + 1) % MODES;
        RangiPowers.setMode(player, RangiAbility.GERMINATION, mode);
        player.displayClientMessage(Component.translatable("rangi.message.germination_mode",
                Component.translatable("rangi.germination." + mode)).withStyle(ChatFormatting.GREEN), true);
    }

    /** V: grow what is under the crosshair. */
    public static void use(ServerPlayer player) {
        io.github.miguellopesdel.rangi.limbo.LimboProtection.push(player);
        try { useInternal(player); } finally { io.github.miguellopesdel.rangi.limbo.LimboProtection.pop(); }
    }

    private static void useInternal(ServerPlayer player) {
        if (!BodyDivision.canAct(player)) return;
        int selected = RangiPowers.mode(player, RangiAbility.GERMINATION);
        if (selected != GROW) { io.github.miguellopesdel.rangi.germination.HyperGermination.use(player, selected); return; }
        ServerLevel level = player.serverLevel();
        LivingEntity target = Targeting.creature(player, RANGE);
        if (target != null) {
            io.github.miguellopesdel.rangi.germination.HyperGermination.roots(player, target);
            return;
        }
        BlockHitResult hit = Targeting.block(player, RANGE);
        if (hit == null) {
            player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        BlockPos pos = hit.getBlockPos();
        BlockState state = level.getBlockState(pos);
        int mode = RangiPowers.mode(player, RangiAbility.GERMINATION);
        boolean done;
        if (mode == RESTORE) {
            done = organic(state) && restore(level, pos, 24);
        } else if (palette(state) != null) {
            done = giant(level, pos, state);
        } else if (state.is(BlockTags.DIRT)) {
            done = forest(level, pos, 20, 24);
        } else if (state.getBlock() instanceof BonemealableBlock || organic(state)) {
            done = restore(level, pos, 16);
        } else {
            done = false;
        }
        if (!done) {
            player.displayClientMessage(Component.translatable("rangi.message.germination_barren").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        level.playSound(null, pos, SoundEvents.BIG_DRIPLEAF_TILT_DOWN, SoundSource.BLOCKS, 1.5F, 0.5F);
        level.playSound(null, pos, SoundEvents.ROOTED_DIRT_PLACE, SoundSource.BLOCKS, 1.5F, 0.6F);
    }

    /** Living or once-living matter something can grow from. */
    public static boolean organic(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAPLINGS) || s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES)
                || s.is(BlockTags.CROPS) || s.is(BlockTags.FLOWERS) || s.is(BlockTags.NYLIUM) || s.is(Blocks.MYCELIUM)
                || s.is(Blocks.MOSS_BLOCK) || s.is(Blocks.MUD) || s.is(Blocks.MANGROVE_ROOTS) || s.is(Blocks.MUDDY_MANGROVE_ROOTS)
                || s.is(Blocks.GRASS) || s.is(Blocks.TALL_GRASS) || s.is(Blocks.FERN) || s.is(Blocks.VINE)
                || s.getBlock() instanceof BonemealableBlock || palette(s) != null;
    }

    // ------------------------------------------------------------------ giants

    /** {log, leaves} for what can grow into a giant, or null. */
    static BlockState[] palette(BlockState s) {
        Block b = s.getBlock();
        if (b == Blocks.OAK_SAPLING) return pair(Blocks.OAK_LOG, Blocks.OAK_LEAVES);
        if (b == Blocks.SPRUCE_SAPLING) return pair(Blocks.SPRUCE_LOG, Blocks.SPRUCE_LEAVES);
        if (b == Blocks.BIRCH_SAPLING) return pair(Blocks.BIRCH_LOG, Blocks.BIRCH_LEAVES);
        if (b == Blocks.JUNGLE_SAPLING) return pair(Blocks.JUNGLE_LOG, Blocks.JUNGLE_LEAVES);
        if (b == Blocks.ACACIA_SAPLING) return pair(Blocks.ACACIA_LOG, Blocks.ACACIA_LEAVES);
        if (b == Blocks.DARK_OAK_SAPLING) return pair(Blocks.DARK_OAK_LOG, Blocks.DARK_OAK_LEAVES);
        if (b == Blocks.CHERRY_SAPLING) return pair(Blocks.CHERRY_LOG, Blocks.CHERRY_LEAVES);
        if (b == Blocks.MANGROVE_PROPAGULE) return pair(Blocks.MANGROVE_LOG, Blocks.MANGROVE_LEAVES);
        if (b == Blocks.AZALEA) return pair(Blocks.OAK_LOG, Blocks.AZALEA_LEAVES);
        if (b == Blocks.FLOWERING_AZALEA) return pair(Blocks.OAK_LOG, Blocks.FLOWERING_AZALEA_LEAVES);
        if (b == Blocks.CRIMSON_FUNGUS) return pair(Blocks.CRIMSON_STEM, Blocks.NETHER_WART_BLOCK);
        if (b == Blocks.WARPED_FUNGUS) return pair(Blocks.WARPED_STEM, Blocks.WARPED_WART_BLOCK);
        if (b == Blocks.RED_MUSHROOM) return pair(Blocks.MUSHROOM_STEM, Blocks.RED_MUSHROOM_BLOCK);
        if (b == Blocks.BROWN_MUSHROOM) return pair(Blocks.MUSHROOM_STEM, Blocks.BROWN_MUSHROOM_BLOCK);
        return null;
    }

    private static BlockState[] pair(Block log, Block leaves) {
        BlockState l = leaves.defaultBlockState();
        if (l.hasProperty(LeavesBlock.PERSISTENT)) {
            l = l.setValue(LeavesBlock.PERSISTENT, true); // a giant's crown never decays
        }
        return new BlockState[]{log.defaultBlockState(), l};
    }

    /** A giant of the sapling's kind: flared trunk with roots, boughs, and a crown of leafy spheres. */
    public static boolean giant(ServerLevel level, BlockPos base, BlockState sapling) {
        BlockState[] p = palette(sapling);
        if (p == null) {
            return false;
        }
        RandomSource r = level.getRandom();
        Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
        BlockState log = p[0], leaves = p[1];
        int height = Math.min(48 + r.nextInt(25), level.getMaxBuildHeight() - base.getY() - 16);
        if (height < 12) return false;
        for (int y = 0; y < height; y++) {
            double radius = 2.2 * (1 - 0.6 * y / height) + (y < 4 ? 1.6 * (1 - y / 4.0) : 0);
            disc(plan, base.above(y), radius, log);
        }
        // roots spreading out and down
        for (int i = 0; i < 7; i++) {
            double a = Math.PI * 2 * i / 7 + r.nextDouble() * 0.4;
            int length = 4 + r.nextInt(5);
            for (int d = 2; d < length + 2; d++) {
                plan.putIfAbsent(base.offset((int) Math.round(Math.cos(a) * d), -(d / 3), (int) Math.round(Math.sin(a) * d)), log);
            }
        }
        // boughs rising out of the upper trunk, each ending in a crown
        List<BlockPos> crowns = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            double a = r.nextDouble() * Math.PI * 2;
            int start = (int) (height * (0.5 + r.nextDouble() * 0.4));
            int length = 12 + r.nextInt(10);
            BlockPos end = base;
            for (int d = 0; d <= length; d++) {
                end = base.offset((int) Math.round(Math.cos(a) * d), start + d / 2, (int) Math.round(Math.sin(a) * d));
                plan.putIfAbsent(end, log);
            }
            crowns.add(end);
        }
        crowns.add(base.above(height));
        for (BlockPos c : crowns) {
            sphere(plan, c, 7 + r.nextInt(5), leaves);
        }
        plan.put(base, log); // the sapling itself becomes the heart of the trunk
        queue(level, plan);
        return true;
    }

    private static void disc(Map<BlockPos, BlockState> plan, BlockPos centre, double radius, BlockState state) {
        int r = (int) Math.ceil(radius);
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) {
            if (x * x + z * z <= radius * radius) {
                plan.put(centre.offset(x, 0, z), state);
            }
        }
    }

    private static void sphere(Map<BlockPos, BlockState> plan, BlockPos centre, int radius, BlockState state) {
        for (int x = -radius; x <= radius; x++) for (int y = -radius; y <= radius; y++) for (int z = -radius; z <= radius; z++) {
            if (x * x + y * y + z * z <= radius * radius + radius) {
                plan.putIfAbsent(centre.offset(x, y, z), state);
            }
        }
    }

    // ------------------------------------------------------------------ forests and recovery

    /** A forest: saplings sown on the living ground around, each grown into its tree. */
    public static boolean forest(ServerLevel level, BlockPos centre, int radius, int trees) {
        RandomSource r = level.getRandom();
        Block[] kinds = {Blocks.OAK_SAPLING, Blocks.BIRCH_SAPLING, Blocks.OAK_SAPLING, Blocks.SPRUCE_SAPLING, Blocks.DARK_OAK_SAPLING};
        Job job = new Job(level);
        int sown = 0;
        for (int i = 0; i < trees * 4 && sown < trees; i++) {
            int x = centre.getX() + r.nextInt(radius * 2 + 1) - radius, z = centre.getZ() + r.nextInt(radius * 2 + 1) - radius;
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, 0, z));
            if (!level.getBlockState(top.below()).is(BlockTags.DIRT) || !level.getBlockState(top).isAir()) {
                continue;
            }
            BlockState sapling = kinds[r.nextInt(kinds.length)].defaultBlockState();
            sown++;
            job.actions.add(() -> {
                ServerPlayer caster = job.owner == null ? null : level.getServer().getPlayerList().getPlayer(job.owner);
                if (caster != null && caster.serverLevel() == level) {
                    var growth = io.github.miguellopesdel.rangi.germination.LivingGrowthData.get(level);
                    for (int y = 0; y < 9; y++) growth.place(caster, top.above(y), io.github.miguellopesdel.rangi.registry.ModFlora.LIVING_WOOD.get().defaultBlockState(), 1200);
                    for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) for (int y = 6; y <= 10; y++)
                        if (dx*dx + dz*dz + (y-8)*(y-8) <= 12) growth.place(caster, top.offset(dx,y,dz), io.github.miguellopesdel.rangi.registry.ModFlora.LIVING_LEAVES.get().defaultBlockState(), 1200);
                    return;
                }
                if (job.owner != null) return;
                if (!level.getBlockState(top).isAir()) {
                    return;
                }
                level.setBlock(top, sapling, 3);
                if (sapling.getBlock() instanceof SaplingBlock s) {
                    for (int k = 0; k < 3 && level.getBlockState(top).getBlock() instanceof SaplingBlock; k++) {
                        s.advanceTree(level, top, level.getBlockState(top), level.getRandom());
                    }
                }
            });
        }
        if (sown == 0) {
            return false;
        }
        JOBS.add(job);
        return true;
    }

    /** The land recovers: bare soil grasses over, and every plant around grows (as if fed for days). */
    public static boolean restore(ServerLevel level, BlockPos centre, int radius) {
        Job job = new Job(level);
        for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
            if (x * x + z * z > radius * radius) {
                continue;
            }
            BlockPos column = centre.offset(x, 0, z);
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
            BlockPos ground = top.below();
            job.actions.add(() -> {
                BlockState g = level.getBlockState(ground);
                if ((g.is(Blocks.DIRT) || g.is(Blocks.COARSE_DIRT) || g.is(Blocks.ROOTED_DIRT)) && level.getBlockState(top).isAir()) {
                    level.setBlock(ground, Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                }
                for (BlockPos p : new BlockPos[]{top, ground}) {
                    BlockState s = level.getBlockState(p);
                    if (s.getBlock() instanceof BonemealableBlock grow && !(s.getBlock() instanceof SaplingBlock)) {
                        for (int k = 0; k < 8 && grow.isValidBonemealTarget(level, p, s, false); k++) {
                            grow.performBonemeal(level, level.getRandom(), p, s);
                            s = level.getBlockState(p);
                            if (!(s.getBlock() instanceof BonemealableBlock next) || next != grow) {
                                break;
                            }
                        }
                    }
                }
            });
        }
        JOBS.add(job);
        return true;
    }

    // ------------------------------------------------------------------ roots

    /** Huge roots close around a creature standing on living ground. */
    public static boolean entangle(ServerLevel level, LivingEntity target) {
        BlockPos feet = target.blockPosition();
        boolean living = false;
        for (BlockPos p : BlockPos.betweenClosed(feet.offset(-2, -3, -2), feet.offset(2, 0, 2))) {
            if (organic(level.getBlockState(p))) {
                living = true;
                break;
            }
        }
        if (!living) {
            return false;
        }
        int r = (int) Math.ceil(target.getBbWidth() / 2) + 1, h = (int) Math.ceil(target.getBbHeight()) + 1;
        Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
        BlockState root = Blocks.MANGROVE_ROOTS.defaultBlockState();
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) for (int y = -1; y <= h; y++) {
            boolean shell = Math.abs(x) == r || Math.abs(z) == r || y == h || y == -1;
            if (shell) {
                plan.put(feet.offset(x, y, z), root);
            }
        }
        queue(level, plan);
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 160, 4));
        level.playSound(null, feet, SoundEvents.ROOTED_DIRT_BREAK, SoundSource.BLOCKS, 1.5F, 0.4F);
        return true;
    }

    // ------------------------------------------------------------------ placing over time

    private static void queue(ServerLevel level, Map<BlockPos, BlockState> plan) {
        Job job = new Job(level);
        plan.forEach((pos, state) -> job.blocks.add(Map.entry(pos.immutable(), state)));
        JOBS.add(job);
    }

    @SubscribeEvent
    public static void stop(net.minecraftforge.event.server.ServerStoppedEvent event) { JOBS.clear(); }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || JOBS.isEmpty()) {
            return;
        }
        int budget = BLOCKS_PER_TICK;
        for (Job job : List.copyOf(JOBS)) {
            ServerPlayer owner = job.owner == null ? null : job.level.getServer().getPlayerList().getPlayer(job.owner);
            if (owner != null) io.github.miguellopesdel.rangi.limbo.LimboProtection.push(owner);
            try {
            while (budget > 0 && !job.blocks.isEmpty()) {
                var e = job.blocks.poll();
                BlockState there = job.level.getBlockState(e.getKey());
                // grows into air, plants and leaves; never through anything built or solid
                if (there.isAir() || there.canBeReplaced() || there.is(BlockTags.LEAVES) || there.is(BlockTags.SAPLINGS)
                        || there.getBlock() instanceof net.minecraft.world.level.block.BushBlock) {
                    job.level.setBlock(e.getKey(), e.getValue(), 2);
                }
                budget--;
            }
            for (int k = 0; k < 6 && budget > 0 && !job.actions.isEmpty(); k++) {
                job.actions.poll().run();
                budget -= 50;
            }
            } finally { if (owner != null) io.github.miguellopesdel.rangi.limbo.LimboProtection.pop(); }
            JOBS.remove(job);
            if (!job.blocks.isEmpty() || !job.actions.isEmpty()) JOBS.add(job);
            if (budget <= 0) {
                break;
            }
        }
    }
}
