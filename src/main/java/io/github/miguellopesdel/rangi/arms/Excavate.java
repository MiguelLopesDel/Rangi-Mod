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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Digging, a technique of the arms: a hand comes out over its owner's shoulder and breaks the blocks they
 * look at, punching through them a few at a time, in one of a few shapes (chosen with R): all of one kind
 * that touch (a vein of ore, a tree's trunk), a small tunnel (one wide, two high) or a large one (three by
 * three), a stair up and away (out of wherever one is shut in), or a wall (five by five, one deep). What they
 * drop (and what they held) is brought to its owner. Nothing that may not be broken is: what is protected,
 * what cannot be mined at all.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Excavate {
    public enum Shape { VEIN, SMALL_TUNNEL, LARGE_TUNNEL, ESCAPE, WALL }

    /** The most blocks one digging breaks; how deep a tunnel goes; how many it breaks a tick; how far it reaches for what it is looked at. */
    static final int MOST = 256, DEPTH = 16, PER_TICK = 5;
    public static final double REACH = 64;
    private static final int GROW = 8;

    private static final class Dig {
        final ArrayDeque<BlockPos> left;
        Vec3 root, tip, goal;
        final long born;
        long fading = -1;
        int broken, punch;

        Dig(ServerPlayer player, List<BlockPos> blocks) {
            left = new ArrayDeque<>(blocks);
            root = shoulder(player);
            tip = root;
            goal = root;
            born = player.level().getGameTime();
        }
    }

    private static final Map<UUID, Dig> DIGS = new HashMap<>();
    private static final Map<UUID, Shape> SHAPES = new HashMap<>();
    private static boolean listening;

    private Excavate() {
    }

    public static int key(int owner) {
        return HandKeys.of(owner, HandKeys.DIG);
    }

    public static Shape shape(ServerPlayer player) {
        return SHAPES.getOrDefault(player.getUUID(), Shape.VEIN);
    }

    /** Whether this owner's hand is digging now. */
    public static boolean digging(ServerPlayer player) {
        Dig dig = DIGS.get(player.getUUID());
        return dig != null && dig.fading < 0;
    }

    /** R: the next shape (told by the client, which shows it). */
    public static void choose(ServerPlayer player, int shape) {
        if (shape < 0 || shape >= Shape.values().length) return;
        SHAPES.put(player.getUUID(), Shape.values()[shape]);
    }

    /** V: dig out what is looked at, in the chosen shape (or, digging, stop). */
    public static void use(ServerPlayer player) {
        if (!listening) {
            listening = true;
            MinecraftForge.EVENT_BUS.register(Excavate.class);
        }
        Dig dig = DIGS.get(player.getUUID());
        if (dig != null && dig.fading < 0) {
            dig.left.clear(); // (stopped: the hand goes back)
            return;
        }
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        HitResult hit = level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(REACH)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK) {
            player.displayClientMessage(Component.translatable("rangi.excavate.nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        List<BlockPos> blocks = blocks(level, player.blockPosition(), player.getDirection(), block.getBlockPos(), block.getDirection(), shape(player));
        blocks.removeIf(p -> !breakable(level, player, p));
        if (blocks.isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.excavate.nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        DIGS.put(player.getUUID(), new Dig(player, blocks));
        level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 0.8F, 1.3F);
    }

    // ------------------------------------------------------------------ the shapes

    /**
     * The blocks to break, in the order the hand gets to them (from where it begins, out): for one standing at
     * `feet`, facing `facing`, looking at `start` on its face `face`. The same on the server, which breaks them,
     * and on its owner's client, which outlines them beforehand.
     */
    public static List<BlockPos> blocks(net.minecraft.world.level.BlockGetter level, BlockPos feet, Direction facing, BlockPos start, Direction face, Shape shape) {
        List<BlockPos> out = new ArrayList<>();
        Direction into = face.getOpposite();
        switch (shape) {
            case VEIN -> {
                // all of one kind that touch it, edges and corners too, the nearest first
                Block kind = level.getBlockState(start).getBlock();
                Set<BlockPos> seen = new HashSet<>();
                ArrayDeque<BlockPos> open = new ArrayDeque<>();
                open.add(start);
                seen.add(start);
                while (!open.isEmpty() && out.size() < MOST) {
                    BlockPos p = open.poll();
                    out.add(p);
                    for (int dx = -1; dx <= 1; dx++)
                        for (int dy = -1; dy <= 1; dy++)
                            for (int dz = -1; dz <= 1; dz++) {
                                BlockPos n = p.offset(dx, dy, dz);
                                if (n.distSqr(start) > 48 * 48 || !seen.add(n)) continue;
                                if (level.getBlockState(n).is(kind)) open.add(n);
                            }
                }
            }
            case SMALL_TUNNEL, LARGE_TUNNEL -> {
                // into the face looked at, as far as a tunnel goes: one by two (the start and the one above, or
                // beside it on a floor or a ceiling), or three by three about it
                boolean large = shape == Shape.LARGE_TUNNEL;
                Direction[] across = across(into, facing);
                for (int d = 0; d < DEPTH; d++)
                    for (int a = large ? -1 : 0; a <= (large ? 1 : 0); a++)
                        for (int b = large ? -1 : 0; b <= 1; b++)
                            out.add(start.relative(into, d).relative(across[0], a).relative(across[1], b));
            }
            case ESCAPE -> {
                // a stair up and away, the way they look (along the level), high enough to walk up
                Direction ahead = facing;
                for (int i = 0; i < 24; i++) {
                    BlockPos step = feet.relative(ahead, i + 1).above(i);
                    for (int h = 0; h < 3; h++) out.add(step.above(h));
                    out.add(feet.relative(ahead, i).above(i + 2)); // (headroom over the step before)
                }
            }
            case WALL -> {
                Direction[] across = across(into, facing);
                for (int a = -2; a <= 2; a++)
                    for (int b = -2; b <= 2; b++) out.add(start.relative(across[0], a).relative(across[1], b));
            }
        }
        // (each once; the nearest to where it begins first)
        List<BlockPos> unique = new ArrayList<>(new java.util.LinkedHashSet<>(out));
        BlockPos from = shape == Shape.ESCAPE ? feet : start;
        if (shape != Shape.VEIN) unique.sort(Comparator.comparingDouble(p -> p.distSqr(from)));
        return unique.size() > MOST ? new ArrayList<>(unique.subList(0, MOST)) : unique;
    }

    /** The two ways square to the way a tunnel goes: the second up where it can be (a tunnel is high, not wide). */
    private static Direction[] across(Direction into, Direction facing) {
        if (into.getAxis() == Direction.Axis.Y) {
            Direction ahead = facing;
            return new Direction[]{ahead.getClockWise(), ahead};
        }
        return new Direction[]{into.getClockWise(), Direction.UP};
    }

    /** Whether a block is there to break at all (something, not a liquid's source, not unbreakable): as the client can tell. */
    public static boolean diggable(net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !state.isAir() && !(state.getFluidState().isSource() && !state.getFluidState().isEmpty()) && state.getDestroySpeed(level, pos) >= 0;
    }

    /** Whether a block may be broken by its owner's hand: something there, mineable at all, not protected. */
    static boolean breakable(ServerLevel level, ServerPlayer player, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty() && state.getFluidState().isSource()) return false;
        if (state.getDestroySpeed(level, pos) < 0 || !level.getWorldBorder().isWithinBounds(pos)) return false;
        if (!level.mayInteract(player, pos) || player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer())) return false;
        return LimboProtection.allowed(level, pos, player);
    }

    // ------------------------------------------------------------------ the digging

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Dig dig = DIGS.get(player.getUUID());
        if (dig == null) return;
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        if (!player.isAlive() || !RangiPowers.can(player, RangiAbility.ARMS)) {
            gone(player);
            return;
        }
        dig.root = dig.root.lerp(shoulder(player), 0.3);
        if (dig.fading < 0 && dig.left.isEmpty()) {
            dig.fading = now;
            if (dig.broken > 0)
                player.displayClientMessage(Component.translatable("rangi.excavate.done", dig.broken).withStyle(ChatFormatting.DARK_PURPLE), true);
        }
        if (dig.fading >= 0) {
            dig.goal = dig.root;
            if (now - dig.fading > GROW) {
                gone(player);
                return;
            }
        } else {
            // to the next block, punching at it; those within its reach there broken a few at a time
            BlockPos next = dig.left.peek();
            Vec3 centre = Vec3.atCenterOf(next);
            Vec3 toOwner = player.getEyePosition().subtract(centre);
            Vec3 face = centre.add(toOwner.lengthSqr() < 1e-6 ? Vec3.ZERO : toOwner.normalize().scale(1.2));
            dig.punch++;
            dig.goal = face.add(centre.subtract(face).scale(0.5 + 0.5 * Math.sin(dig.punch * 1.3)));
            if (dig.tip.distanceTo(centre) < 3.5) {
                List<BlockPos> now_ = new ArrayList<>();
                while (!dig.left.isEmpty() && now_.size() < PER_TICK) {
                    BlockPos p = dig.left.peek();
                    if (Vec3.atCenterOf(p).distanceTo(dig.tip) > 4.5 && !now_.isEmpty()) break;
                    now_.add(dig.left.poll());
                }
                breakAll(level, player, dig, now_);
            }
        }
        double speed = dig.fading >= 0 ? 2.6 : 3.2;
        Vec3 to = dig.goal.subtract(dig.tip);
        double d = to.length();
        dig.tip = d <= speed ? dig.goal : dig.tip.add(to.scale(speed / d));
        sync(player, dig, now);
    }

    /** Broken by the hand: each as a block broken by its owner would be, what it drops (and held) brought to them. */
    private static void breakAll(ServerLevel level, ServerPlayer player, Dig dig, List<BlockPos> blocks) {
        ItemStack own = player.getMainHandItem();
        List<ItemStack> merged = new ArrayList<>();
        int experience = 0;
        LimboProtection.push(player);
        try {
            for (BlockPos pos : blocks) {
                if (!breakable(level, player, pos)) continue;
                BlockState state = level.getBlockState(pos);
                if (MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, player))) continue;
                BlockEntity be = level.getBlockEntity(pos);
                ItemStack tool = !own.isEmpty() && own.isCorrectToolForDrops(state) ? own : new ItemStack(Items.NETHERITE_PICKAXE);
                // what it held comes too, taken out first: so it is not spilt where it stood, and a box whose own drop
                // carries what is in it (a shulker box) is not given twice over
                if (be instanceof Container container) {
                    for (int i = 0; i < container.getContainerSize(); i++) merge(merged, container.removeItemNoUpdate(i));
                }
                for (ItemStack stack : Block.getDrops(state, level, pos, be, player, tool)) merge(merged, stack);
                experience += state.getExpDrop(level, level.random, pos, 0, 0);
                level.levelEvent(2001, pos, Block.getId(state)); // (broken as a block breaks: its burst and its sound)
                level.removeBlock(pos, false);
                dig.broken++;
            }
        } finally {
            LimboProtection.pop();
        }
        for (ItemStack stack : merged) {
            ItemEntity item = new ItemEntity(level, dig.tip.x, dig.tip.y, dig.tip.z, stack);
            item.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(item);
            ArmLoot.deliver(player, item);
        }
        if (experience > 0) player.giveExperiencePoints(experience);
        if (!blocks.isEmpty() && level.random.nextInt(3) == 0)
            level.playSound(null, BlockPos.containing(dig.tip), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 0.8F, 0.7F);
    }

    private static void merge(List<ItemStack> merged, ItemStack stack) {
        if (stack.isEmpty()) return;
        stack = stack.copy();
        for (ItemStack into : merged) {
            if (stack.isEmpty()) return;
            if (!ItemStack.isSameItemSameTags(into, stack) || into.getCount() >= into.getMaxStackSize()) continue;
            int moved = Math.min(stack.getCount(), into.getMaxStackSize() - into.getCount());
            into.grow(moved);
            stack.shrink(moved);
        }
        if (!stack.isEmpty()) merged.add(stack);
    }

    /** Where the hand comes out of the air: behind and above its owner's right shoulder. */
    private static Vec3 shoulder(ServerPlayer player) {
        Vec3 fwd = Vec3.directionFromRotation(0, player.yBodyRot);
        Vec3 right = fwd.cross(new Vec3(0, 1, 0)).normalize();
        return player.position().add(0, 4.2, 0).subtract(fwd.scale(2.6)).add(right.scale(2.4));
    }

    private static void sync(ServerPlayer player, Dig dig, long now) {
        float grow = (float) (dig.fading >= 0 ? Mth.clamp(1 - (now - dig.fading) / (double) GROW, 0, 1)
                : Mth.clamp((now - dig.born) / (double) GROW, 0, 1));
        Vec3 anchor = player.position();
        float[] arm = new float[Legion.STRIDE];
        arm[0] = (float) (dig.root.x - anchor.x);
        arm[1] = (float) (dig.root.y - anchor.y);
        arm[2] = (float) (dig.root.z - anchor.z);
        arm[3] = (float) (dig.tip.x - anchor.x);
        arm[4] = (float) (dig.tip.y - anchor.y);
        arm[5] = (float) (dig.tip.z - anchor.z);
        arm[6] = (dig.fading >= 0 ? Legion.Grip.OPEN : Legion.Grip.FIST).ordinal();
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LegionPacket(key(player.getId()), true, 0, grow, anchor, arm, new int[]{-1}));
    }

    private static void gone(ServerPlayer player) {
        if (DIGS.remove(player.getUUID()) != null)
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
    }

    /** The shape's name, for its owner. */
    public static Component name(int shape) {
        return Component.translatable("rangi.excavate.shape." + Shape.values()[shape].name().toLowerCase(Locale.ROOT));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            DIGS.remove(p.getUUID());
            SHAPES.remove(p.getUUID());
        }
    }

    /** Sent away (crouch and V, or every hand of the arms let go): stopped where it is. */
    public static void dismiss(ServerPlayer player) {
        gone(player);
    }

    @SubscribeEvent
    public static void changedWorld(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) gone(p);
    }
}
