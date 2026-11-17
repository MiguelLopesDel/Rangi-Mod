package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.LegionClusterPacket;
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
import net.minecraft.world.level.block.Block;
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
 * Building, the other way round from digging: hands come out of tears in the air over the work, each taking a
 * block from its owner's inventory (the block in hand, else the first in the hotbar, else any), bringing it down
 * and pressing it into its place, then going back up for the next, many at once, in
 * one of a few shapes (chosen with R): a wall on what is looked at, a pillar up from it, a bridge out ahead,
 * a stair up and away, or a dome of stone over its owner. Only where nothing stands (air, water, grass) is a
 * block laid; nothing protected is built on.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Build {
    public enum Shape { WALL, PILLAR, BRIDGE, STAIR, DOME }

    /** The most blocks one building lays; how far it reaches for what is looked at. */
    static final int MOST = 512;
    public static final double REACH = 64;
    private static final int GROW = 8;

    /** Hands at once, at most (fewer for little work); how fast a hand goes (blocks a tick). */
    private static final int HANDS = 10;
    private static final double SPEED = 2.6;

    /** One of the hands: out of its own tear in the air near the work, to and fro with a block at a time. */
    private static final class Placer {
        final Vec3 root;
        Vec3 tip, goal;
        BlockPos target;
        BlockState carried;
        /** 0 at its tear, empty; 1 bringing a block; 2 setting it in; 3 going back for the next. */
        int phase;
        int wait;

        Placer(Vec3 root) {
            this.root = root;
            this.tip = root;
            this.goal = root;
        }
    }

    private static final class Work {
        final ArrayDeque<BlockPos> left;
        final List<Placer> hands = new ArrayList<>();
        final long born;
        long fading = -1;
        int laid;
        boolean empty;

        Work(ServerPlayer player, List<BlockPos> blocks) {
            left = new ArrayDeque<>(blocks);
            born = player.level().getGameTime();
            // their tears in a ring over the middle of the work, high enough to come down onto any of it
            double x = 0, y = 0, z = 0;
            int top = Integer.MIN_VALUE;
            for (BlockPos p : blocks) {
                x += p.getX() + 0.5;
                y += p.getY();
                z += p.getZ() + 0.5;
                top = Math.max(top, p.getY());
            }
            int n = blocks.size();
            Vec3 middle = new Vec3(x / n, top + 5, z / n);
            int count = Math.max(2, Math.min(HANDS, (n + 5) / 6));
            double r = 3 + Math.min(4, Math.sqrt(n) * 0.4);
            for (int i = 0; i < count; i++) {
                double a = Math.PI * 2 * i / count;
                hands.add(new Placer(middle.add(Math.cos(a) * r, (i % 2) * 1.2, Math.sin(a) * r)));
            }
        }
    }

    private static final Map<UUID, Work> WORKS = new HashMap<>();
    private static final Map<UUID, Shape> SHAPES = new HashMap<>();
    private static boolean listening;

    private Build() {
    }

    public static int key(int owner) {
        return HandKeys.of(owner, HandKeys.BUILD);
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
            w.left.clear(); // (stopped: what is in hand is still set down)
            return;
        }
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        HitResult hit = io.github.miguellopesdel.rangi.ability.Targeting.clip(level, new ClipContext(eye, eye.add(player.getLookAngle().scale(REACH)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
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
        if (plain(inv.getSelected())) return inv.selected;
        if (plain(player.getOffhandItem())) return 40;
        for (int i = 0; i < inv.getContainerSize(); i++) if (plain(inv.getItem(i))) return i;
        return -1;
    }

    /**
     * Whether a stack is a plain block to build with: a block item carrying nothing of its own (a filled shulker box,
     * a named or marked block would be laid as a bare one and what it carried lost), and not a bucket of something.
     */
    static boolean plain(ItemStack stack) {
        return stack.getItem() instanceof BlockItem && !(stack.getItem() instanceof net.minecraft.world.item.SolidBucketItem) && !stack.hasTag();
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
        boolean busy = false;
        for (int i = 0; i < w.hands.size(); i++) {
            Placer h = w.hands.get(i);
            step(level, player, w, h, i);
            busy |= h.phase != 0;
            Vec3 to = h.goal.subtract(h.tip);
            double d = to.length();
            h.tip = d <= SPEED ? h.goal : h.tip.add(to.scale(SPEED / d));
        }
        if (w.fading < 0 && w.left.isEmpty() && !busy) {
            w.fading = now;
            if (w.laid > 0)
                player.displayClientMessage(Component.translatable("rangi.build.done", w.laid).withStyle(ChatFormatting.DARK_PURPLE), true);
            if (w.empty) player.displayClientMessage(Component.translatable("rangi.build.no_blocks").withStyle(ChatFormatting.GRAY), true);
        }
        if (w.fading >= 0 && now - w.fading > GROW) {
            gone(player);
            return;
        }
        sync(player, w, now);
    }

    /** One hand's part: take a block from its owner, bring it, set it in its place, and go back for the next. */
    private static void step(ServerLevel level, ServerPlayer player, Work w, Placer h, int index) {
        switch (h.phase) {
            case 0 -> { // at its tear: the next place, and a block for it
                h.goal = h.root;
                if (w.fading >= 0 || h.tip.distanceTo(h.root) > 0.5) return;
                while (!w.left.isEmpty()) {
                    BlockPos p = w.left.poll();
                    if (!placeable(level, p) || !allowed(level, player, p)) continue;
                    BlockState state = take(player);
                    if (state == null) {
                        w.left.clear();
                        w.empty = true;
                        return;
                    }
                    h.target = p;
                    h.carried = state;
                    h.phase = 1;
                    RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                            new LegionClusterPacket(key(player.getId()), index, new int[]{Block.getId(state)}, new float[]{0, 0, 0}));
                    return;
                }
            }
            case 1 -> { // down over its place
                h.goal = Vec3.atCenterOf(h.target).add(0, 1.4, 0);
                if (h.tip.distanceTo(h.goal) < 0.3) {
                    h.phase = 2;
                    h.wait = 2;
                }
            }
            case 2 -> { // pressed into it
                h.goal = Vec3.atCenterOf(h.target).add(0, 0.9, 0);
                if (h.tip.distanceTo(h.goal) < 0.2 && --h.wait <= 0) {
                    lay(level, player, w, h.target, h.carried);
                    h.carried = null;
                    h.phase = 3;
                    RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                            LegionClusterPacket.gone(key(player.getId()), index));
                }
            }
            default -> { // back up to its tear for the next
                h.goal = h.root;
                if (h.tip.distanceTo(h.root) < 0.5) h.phase = 0;
            }
        }
    }

    /** A block taken from its owner for a place (none taken in creative); null once they have none. */
    private static BlockState take(ServerPlayer player) {
        int slot = material(player);
        if (slot < 0) return null;
        ItemStack stack = slot == 40 ? player.getOffhandItem() : player.getInventory().getItem(slot);
        if (!(stack.getItem() instanceof BlockItem item)) return null;
        BlockState state = item.getBlock().defaultBlockState();
        if (!player.getAbilities().instabuild) stack.shrink(1);
        return state;
    }

    /** The block set in its place (given back to its owner if it cannot be after all). */
    private static void lay(ServerLevel level, ServerPlayer player, Work w, BlockPos pos, BlockState state) {
        if (!placeable(level, pos) || !allowed(level, player, pos) || !state.canSurvive(level, pos)) {
            giveBack(player, state);
            return;
        }
        BlockSnapshot before = BlockSnapshot.create(level.dimension(), level, pos);
        LimboProtection.push(player);
        try {
            level.setBlock(pos, state, 3);
            if (MinecraftForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(before, level.getBlockState(pos.below()), player))) {
                before.restore(true, false);
                giveBack(player, state);
                return;
            }
        } finally {
            LimboProtection.pop();
        }
        var sound = state.getSoundType(level, pos, player);
        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
        w.laid++;
    }

    /** A building given up before it is done: the blocks still in the hands go back to their owner. */
    private static void returnCarried(ServerPlayer player, Work w) {
        if (w == null) return;
        for (Placer h : w.hands)
            if (h.carried != null) {
                giveBack(player, h.carried);
                h.carried = null;
            }
    }

    private static void giveBack(ServerPlayer player, BlockState state) {
        if (player.getAbilities().instabuild) return;
        ItemStack stack = new ItemStack(state.getBlock().asItem());
        if (stack.isEmpty()) return;
        // (dead, their things are already on the ground: it goes there too)
        if (!player.isAlive()) player.level().addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(player.level(), player.getX(), player.getY() + 0.5, player.getZ(), stack));
        else if (!player.getInventory().add(stack)) player.drop(stack, false);
    }

    private static void sync(ServerPlayer player, Work w, long now) {
        float grow = (float) (w.fading >= 0 ? Mth.clamp(1 - (now - w.fading) / (double) GROW, 0, 1)
                : Mth.clamp((now - w.born) / (double) GROW, 0, 1));
        Vec3 anchor = player.position();
        int s = Legion.STRIDE;
        float[] arms = new float[w.hands.size() * s];
        int[] none = new int[w.hands.size()];
        for (int i = 0; i < w.hands.size(); i++) {
            Placer h = w.hands.get(i);
            int o = i * s;
            arms[o] = (float) (h.root.x - anchor.x);
            arms[o + 1] = (float) (h.root.y - anchor.y);
            arms[o + 2] = (float) (h.root.z - anchor.z);
            arms[o + 3] = (float) (h.tip.x - anchor.x);
            arms[o + 4] = (float) (h.tip.y - anchor.y);
            arms[o + 5] = (float) (h.tip.z - anchor.z);
            arms[o + 6] = (h.carried != null ? Legion.Grip.HOLD : Legion.Grip.OPEN).ordinal();
            // (where the block it brings is drawn: just under the palm)
            arms[o + 7] = (float) (h.tip.x - anchor.x);
            arms[o + 8] = (float) (h.tip.y - 0.9 - anchor.y);
            arms[o + 9] = (float) (h.tip.z - anchor.z);
            none[i] = -1;
        }
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LegionPacket(key(player.getId()), true, 0, grow, anchor, arms, none));
    }

    private static void gone(ServerPlayer player) {
        Work w = WORKS.remove(player.getUUID());
        returnCarried(player, w);
        if (w != null)
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
    }

    /** The shape's name, for its owner. */
    public static Component name(int shape) {
        return Component.translatable("rangi.build.shape." + Shape.values()[shape].name().toLowerCase(Locale.ROOT));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            returnCarried(p, WORKS.remove(p.getUUID()));
            SHAPES.remove(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) gone(p);
    }

    /** Sent away (crouch and V, or every hand of the arms let go): stopped where it is. */
    public static void dismiss(ServerPlayer player) {
        gone(player);
    }
}
