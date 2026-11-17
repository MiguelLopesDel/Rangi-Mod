package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.LegionPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Harvesting, a technique of the arms: a hand goes over everything ripe about where its owner looks (crops,
 * nether wart, cocoa, berries; melons and pumpkins; sugar cane and cactus above their foot), picks it and
 * plants it again (a seed of what it gave going back into the ground), and what it gave comes to its owner.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Harvest {
    static final double RADIUS = 12, REACH = 64;
    static final int MOST = 1024, PER_TICK = 6, GROW = 8;

    private static final class Work {
        final ArrayDeque<BlockPos> left;
        Vec3 root, tip, goal;
        final long born;
        long fading = -1;
        int picked;

        Work(ServerPlayer player, List<BlockPos> ripe) {
            left = new ArrayDeque<>(ripe);
            root = player.position().add(0, 4.2, 0);
            tip = root;
            goal = root;
            born = player.level().getGameTime();
        }
    }

    private static final Map<UUID, Work> WORKS = new HashMap<>();
    private static boolean listening;

    private Harvest() {
    }

    public static int key(int owner) {
        return HandKeys.of(owner, HandKeys.HARVEST);
    }

    /** V: everything ripe about where its owner looks (or, at it, stop). */
    public static void use(ServerPlayer player) {
        if (!listening) {
            listening = true;
            MinecraftForge.EVENT_BUS.register(Harvest.class);
        }
        Work old = WORKS.get(player.getUUID());
        if (old != null && old.fading < 0) {
            old.left.clear();
            return;
        }
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        HitResult hit = io.github.miguellopesdel.rangi.ability.Targeting.clip(level, new ClipContext(eye, eye.add(player.getLookAngle().scale(REACH)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        BlockPos at = hit.getType() == HitResult.Type.MISS ? player.blockPosition() : BlockPos.containing(hit.getLocation());
        List<BlockPos> ripe = new ArrayList<>();
        int r = (int) RADIUS;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++)
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > RADIUS * RADIUS) continue;
                for (int dy = -4; dy <= 4; dy++) {
                    p.set(at.getX() + dx, at.getY() + dy, at.getZ() + dz);
                    if (level.isLoaded(p) && ripe(level, p, level.getBlockState(p))) ripe.add(p.immutable());
                }
            }
        if (ripe.isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.harvest.nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        // (row by row, as one walks a field)
        ripe.sort(Comparator.<BlockPos>comparingInt(b -> b.getX()).thenComparingInt(b -> (b.getX() & 1) == 0 ? b.getZ() : -b.getZ()));
        WORKS.put(player.getUUID(), new Work(player, ripe.size() > MOST ? ripe.subList(0, MOST) : ripe));
        level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_EMERGE, SoundSource.PLAYERS, 0.6F, 1.6F);
    }

    /** Whether a block is ripe to be picked. */
    static boolean ripe(ServerLevel level, BlockPos pos, BlockState state) {
        Block b = state.getBlock();
        if (b instanceof CropBlock crop) return crop.isMaxAge(state);
        if (b instanceof NetherWartBlock) return state.getValue(NetherWartBlock.AGE) >= 3;
        if (b instanceof CocoaBlock) return state.getValue(CocoaBlock.AGE) >= 2;
        if (b instanceof SweetBerryBushBlock) return state.getValue(SweetBerryBushBlock.AGE) >= 3;
        if (b == Blocks.MELON || b == Blocks.PUMPKIN) return true;
        // (cane and cactus: all but the foot, which grows again)
        if (b == Blocks.SUGAR_CANE || b == Blocks.CACTUS) return level.getBlockState(pos.below()).is(b);
        return false;
    }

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
        w.root = w.root.lerp(player.position().add(0, 4.2, 0), 0.3);
        if (w.fading < 0 && w.left.isEmpty()) {
            w.fading = now;
            if (w.picked > 0) player.displayClientMessage(Component.translatable("rangi.harvest.done", w.picked).withStyle(ChatFormatting.DARK_PURPLE), true);
        }
        if (w.fading >= 0) {
            w.goal = w.root;
            if (now - w.fading > GROW) {
                gone(player);
                return;
            }
        } else {
            BlockPos next = w.left.peek();
            w.goal = Vec3.atCenterOf(next).add(0, 0.8, 0);
            if (w.tip.distanceTo(w.goal) < 3.5) {
                int done = 0;
                while (!w.left.isEmpty() && done < PER_TICK) {
                    BlockPos b = w.left.peek();
                    if (Vec3.atCenterOf(b).distanceTo(w.tip) > 4.5 && done > 0) break;
                    pick(level, player, w, w.left.poll());
                    done++;
                }
            }
        }
        double speed = w.fading >= 0 ? 2.6 : 2.8;
        Vec3 to = w.goal.subtract(w.tip);
        double d = to.length();
        w.tip = d <= speed ? w.goal : w.tip.add(to.scale(speed / d));
        sync(player, w, now);
    }

    /** One picked: what it gives brought to its owner, and (but melons, pumpkins, cane and cactus) planted again. */
    private static void pick(ServerLevel level, ServerPlayer player, Work w, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!ripe(level, pos, state) || !level.mayInteract(player, pos) || !LimboProtection.allowed(level, pos, player)) return;
        if (MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, player))) return;
        Block b = state.getBlock();
        List<ItemStack> drops = new ArrayList<>(Block.getDrops(state, level, pos, null, player, ItemStack.EMPTY));
        BlockState again = null;
        if (b instanceof CropBlock crop) again = crop.getStateForAge(0);
        else if (b instanceof NetherWartBlock) again = state.setValue(NetherWartBlock.AGE, 0);
        else if (b instanceof CocoaBlock) again = state.setValue(CocoaBlock.AGE, 0);
        else if (b instanceof SweetBerryBushBlock) again = state.setValue(SweetBerryBushBlock.AGE, 1);
        if (again != null && !(b instanceof SweetBerryBushBlock)) {
            // (the seed of it goes back into the ground)
            ItemStack seed = b.getCloneItemStack(level, pos, state);
            for (ItemStack s : drops)
                if (ItemStack.isSameItem(s, seed) && !s.isEmpty()) {
                    s.shrink(1);
                    break;
                }
        }
        level.levelEvent(2001, pos, Block.getId(state));
        if (again != null) level.setBlock(pos, again, 3);
        else level.removeBlock(pos, false);
        for (ItemStack stack : drops) {
            if (stack.isEmpty()) continue;
            ItemEntity item = new ItemEntity(level, w.tip.x, w.tip.y, w.tip.z, stack);
            item.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(item);
            ArmLoot.deliver(player, item);
        }
        w.picked++;
        if (level.random.nextInt(4) == 0) level.playSound(null, pos, SoundEvents.CROP_BREAK, SoundSource.BLOCKS, 0.8F, 1.0F);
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
        arm[6] = Legion.Grip.HOLD.ordinal();
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new LegionPacket(key(player.getId()), true, 0, grow, anchor, arm, new int[]{-1}));
    }

    private static void gone(ServerPlayer player) {
        if (WORKS.remove(player.getUUID()) != null)
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), LegionPacket.gone(key(player.getId())));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        WORKS.remove(event.getEntity().getUUID());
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
