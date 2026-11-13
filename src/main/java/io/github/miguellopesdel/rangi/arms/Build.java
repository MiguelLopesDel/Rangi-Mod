package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Building, the other way round from digging: a hand comes out over its owner's shoulder and lays blocks
 * from their own inventory (the block in hand, else the first in the hotbar, else any), a few at a time, in
 * one of a few shapes (chosen with R): a wall on what is looked at, a pillar up from it, a bridge out ahead,
 * a stair up and away, or a dome of stone over its owner. Only where nothing stands (air, water, grass) is a
 * block laid; nothing protected is built on.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Build {
    public enum Shape { WALL, PILLAR, BRIDGE, STAIR, DOME }

    /** The most blocks one building lays; how many a tick; how far it reaches for what is looked at. */
    static final int MOST = 512, PER_TICK = 4;
    public static final double REACH = 64;
    private static final int GROW = 8;

    private static final class Work {
        final ArrayDeque<BlockPos> left;
        Vec3 root, tip, goal;
        final long born;
        long fading = -1;
        int laid, tap;

        Work(ServerPlayer player, List<BlockPos> blocks) {
            left = new ArrayDeque<>(blocks);
            root = shoulder(player);
            tip = root;
            goal = root;
            born = player.level().getGameTime();
        }
    }

    private static final Map<UUID, Work> WORKS = new HashMap<>();
    private static final Map<UUID, Shape> SHAPES = new HashMap<>();
    private static boolean listening;

    private Build() {
    }

    public static int key(int owner) {
        return -owner - 40_000_000;
    }

    public static Shape shape(ServerPlayer player) {
        return SHAPES.getOrDefault(player.getUUID(), Shape.WALL);
    }

    public static boolean building(ServerPlayer player) {
        Work w = WORKS.get(player.getUUID());
        return w != null && w.fading < 0;
    }

    /** R: the next shape (told by the client, which shows it). */
    public static void choose(ServerPlayer player, int shape) {
        if (shape < 0 || shape >= Shape.values().length) return;
        SHAPES.put(player.getUUID(), Shape.values()[shape]);
    }

    /** V: build the chosen shape where it is looked at (or, building, stop). */
    public static void use(ServerPlayer player) {
        if (!listening) {
            listening = true;
            MinecraftForge.EVENT_BUS.register(Build.class);
        }
        Work w = WORKS.get(player.getUUID());
        if (w != null && w.fading < 0) {
            w.left.clear();
            return;
        }
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        HitResult hit = level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(REACH)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        Shape shape = shape(player);
        if (shape != Shape.DOME && shape != Shape.BRIDGE && shape != Shape.STAIR
                && (!(hit instanceof BlockHitResult) || hit.getType() != HitResult.Type.BLOCK)) {
            player.displayClientMessage(Component.translatable("rangi.build.nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        BlockHitResult block = hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK ? b : null;
        List<BlockPos> blocks = blocks(level, player.blockPosition(), player.getDirection(),
                block == null ? player.blockPosition() : block.getBlockPos(), block == null ? Direction.UP : block.getDirection(), shape);
        blocks.removeIf(p -> !placeable(level, p) || !allowed(level, player, p));
        if (blocks.isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.build.nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        if (material(player) < 0) {
            player.displayClientMessage(Component.translatable("rangi.build.no_blocks").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        WORKS.put(player.getUUID(), new Work(player, blocks));
        level.playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 0.8F, 1.4F);
    }

    // ------------------------------------------------------------------ the shapes

    /**
     * Where blocks would be laid, nearest first: for one standing at `feet`, facing `facing`, looking at
     * `start` on its face `face`. The same on the server, which lays them, and on its owner's client, which
     * outlines them beforehand.
     */
    public static List<BlockPos> blocks(BlockGetter level, BlockPos feet, Direction facing, BlockPos start, Direction face, Shape shape) {
        List<BlockPos> out = new ArrayList<>();
        BlockPos on = start.relative(face); // (laid against the face looked at, not in its place)
        switch (shape) {
            case WALL -> {
                // five by five, upright, square to the way one faces, standing on what is looked at
                Direction side = facing.getClockWise();
                for (int a = -2; a <= 2; a++)
                    for (int h = 0; h < 5; h++) out.add(on.relative(side, a).above(face == Direction.DOWN ? -h : h));
            }
            case PILLAR -> {
                for (int h = 0; h < 10; h++) out.add(on.relative(face == Direction.DOWN ? Direction.DOWN : Direction.UP, h));
            }
            case BRIDGE -> {
                // three wide, out ahead along the level, under one's feet
                Direction side = facing.getClockWise();
                BlockPos under = feet.below();
                for (int d = 1; d <= 24; d++)
                    for (int a = -1; a <= 1; a++) out.add(under.relative(facing, d).relative(side, a));
            }
            case STAIR -> {
                // three wide, a step up for each step ahead
                Direction side = facing.getClockWise();
                for (int i = 0; i < 16; i++)
                    for (int a = -1; a <= 1; a++) out.add(feet.relative(facing, i + 1).above(i).below().relative(side, a));
            }
            case DOME -> {
                // a shell about its owner, open below (the ground is the floor)
                int r = 4;
                for (int dx = -r; dx <= r; dx++)
                    for (int dy = 0; dy <= r; dy++)
                        for (int dz = -r; dz <= r; dz++) {
                            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                            if (d > r - 0.5 && d <= r + 0.5) out.add(feet.offset(dx, dy, dz));
                        }
            }
        }
        List<BlockPos> unique = new ArrayList<>(new LinkedHashSet<>(out));
        BlockPos from = shape == Shape.WALL || shape == Shape.PILLAR ? on : feet;
        // (from the bottom up, nearest first: what is laid stands on what was)
        unique.sort(Comparator.<BlockPos>comparingInt(BlockPos::getY).thenComparingDouble(p -> p.distSqr(from)));
        if (shape == Shape.BRIDGE || shape == Shape.STAIR) unique.sort(Comparator.comparingDouble(p -> p.distSqr(from)));
        return unique.size() > MOST ? new ArrayList<>(unique.subList(0, MOST)) : unique;
    }

    /** Whether a block could be laid there (nothing standing: air, a liquid, grass): as the client can tell. */
    public static boolean placeable(BlockGetter level, BlockPos pos) {
        return level.getBlockState(pos).canBeReplaced();
    }

    private static boolean allowed(ServerLevel level, ServerPlayer player, BlockPos pos) {
        if (!level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos) || pos.getY() < level.getMinBuildHeight() || pos.getY() >= level.getMaxBuildHeight())
            return false;
        if (!level.mayInteract(player, pos) || player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer())) return false;
        return LimboProtection.allowed(level, pos, player);
    }

    /**
     * Which inventory slot the blocks come from: the block in the main hand, else in the other hand, else the
     * first in the hotbar, else any (-1 if they have none; 40 is the other hand).
     */
    static int material(ServerPlayer player) {
        var inv = player.getInventory();
        if (inv.getSelected().getItem() instanceof BlockItem) return inv.selected;
        if (player.getOffhandItem().getItem() instanceof BlockItem) return 40;
        for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).getItem() instanceof BlockItem) return i;
        return -1;
    }

    // ------------------------------------------------------------------ the building

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Work w = WORKS.get(player.getUUID());
        if (w == null) return;
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        if (!player.isAlive() || !RangiPowers.can(player, RangiAbility.ARMS)) {
            gone(player);
            return;
        }
        w.root = w.root.lerp(shoulder(player), 0.3);
        if (w.fading < 0 && w.left.isEmpty()) {
            w.fading = now;
            if (w.laid > 0)
                player.displayClientMessage(Component.translatable("rangi.build.done", w.laid).withStyle(ChatFormatting.DARK_PURPLE), true);
        }
        if (w.fading >= 0) {
            w.goal = w.root;
            if (now - w.fading > GROW) {
                gone(player);
                return;
            }
        } else {
            // to the next place, setting each down with a tap; those within its reach there laid a few at a time
            BlockPos next = w.left.peek();
            Vec3 centre = Vec3.atCenterOf(next);
            w.tap++;
            w.goal = centre.add(0, 1.2 + 0.4 * Math.sin(w.tap * 1.3), 0);
            if (w.tip.distanceTo(centre) < 3.5) {
                int done = 0;
                while (!w.left.isEmpty() && done < PER_TICK) {
                    BlockPos p = w.left.peek();
                    if (Vec3.atCenterOf(p).distanceTo(w.tip) > 4.5 && done > 0) break;
                    w.left.poll();
                    if (!lay(level, player, w, p)) {
                        w.left.clear(); // (out of blocks)
                        player.displayClientMessage(Component.translatable("rangi.build.no_blocks").withStyle(ChatFormatting.GRAY), true);
                        break;
                    }
                    done++;
                }
            }
        }
        double speed = w.fading >= 0 ? 2.6 : 3.2;
        Vec3 to = w.goal.subtract(w.tip);
        double d = to.length();
        w.tip = d <= speed ? w.goal : w.tip.add(to.scale(speed / d));
        sync(player, w, now);
    }

    /** One block laid there, from its owner's inventory (none taken in creative); false once there are none. */
    private static boolean lay(ServerLevel level, ServerPlayer player, Work w, BlockPos pos) {
        if (!placeable(level, pos) || !allowed(level, player, pos)) return true;
        int slot = material(player);
        if (slot < 0) return false;
        ItemStack stack = slot == 40 ? player.getOffhandItem() : player.getInventory().getItem(slot);
        if (!(stack.getItem() instanceof BlockItem item)) return false;
        BlockState state = item.getBlock().defaultBlockState();
        if (!state.canSurvive(level, pos)) return true;
        BlockSnapshot before = BlockSnapshot.create(level.dimension(), level, pos);
        LimboProtection.push(player);
        try {
            level.setBlock(pos, state, 3);
            if (MinecraftForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(before, level.getBlockState(pos.below()), player))) {
                before.restore(true, false);
                return true;
            }
        } finally {
            LimboProtection.pop();
        }
        if (!player.getAbilities().instabuild) stack.shrink(1);
        var sound = state.getSoundType(level, pos, player);
        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
        w.laid++;
        return true;
    }

    /** Where the hand comes out of the air: behind and above its owner's left shoulder (digging takes the right). */
    private static Vec3 shoulder(ServerPlayer player) {
        Vec3 fwd = Vec3.directionFromRotation(0, player.yBodyRot);
        Vec3 right = fwd.cross(new Vec3(0, 1, 0)).normalize();
        return player.position().add(0, 4.2, 0).subtract(fwd.scale(2.6)).subtract(right.scale(2.4));
    }

    private static void sync(ServerPlayer player, Work w, long now) {
        float grow = (float) (w.fading >= 0 ? Mth.clamp(1 - (now - w.fading) / (double) GROW, 0, 1)
                : Mth.clamp((now - w.born) / (double) GROW, 0, 1));
        Vec3 anchor = player.position();
        float[] arm = new float[Legion.STRIDE];
        arm[0] = (float) (w.root.x - anchor.x);
        arm[1] = (float) (w.root.y - anchor.y);
        arm[2] = (float) (w.root.z - anchor.z);
        arm[3] = (float) (w.tip.x - anchor.x);
        arm[4] = (float) (w.tip.y - anchor.y);
        arm[5] = (float) (w.tip.z - anchor.z);
        arm[6] = Legion.Grip.OPEN.ordinal();
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LegionPacket(key(player.getId()), true, 0, grow, anchor, arm, new int[]{-1}));
    }

    private static void gone(ServerPlayer player) {
        if (WORKS.remove(player.getUUID()) != null)
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
    }

    /** The shape's name, for its owner. */
    public static Component name(int shape) {
        return Component.translatable("rangi.build.shape." + Shape.values()[shape].name().toLowerCase(Locale.ROOT));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            WORKS.remove(p.getUUID());
            SHAPES.remove(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) gone(p);
    }
}
