package io.github.miguellopesdel.rangi.revelation;

import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.RevelationRevealPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The mining side of Revelation. Every block taken here breaks whatever its hardness (bedrock
 * included), its drops and experience go straight to the caster, and a container's contents
 * come along with it. Protected places still say no: a cancelled break is left alone.
 */
public final class Mining {
    public static final int REVEAL_RADIUS = 160, REVEAL_CAP = 20000, REVEAL_TICKS = 20 * 90;
    public static final int VEIN_CAP = 4096, VEIN_REACH = 128;
    public static final int PULL_RADIUS = 96, PULL_CAP = 16384;
    /** Breaking effects are shown for this many blocks at most per use. */
    private static final int FX_CAP = 48;

    private Mining() {
    }

    // ------------------------------------------------------------------ revealing

    public static void reveal(ServerPlayer player, Block block) {
        List<BlockPos> found = scan(player.serverLevel(), player.blockPosition(), REVEAL_RADIUS, REVEAL_CAP, s -> s.is(block));
        long[] packed = found.stream().mapToLong(BlockPos::asLong).toArray();
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new RevelationRevealPacket(packed, REVEAL_TICKS));
        if (found.isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.message.revelation_none", block.getName()).withStyle(ChatFormatting.GRAY), true);
        } else {
            player.displayClientMessage(Component.translatable("rangi.message.revelation_revealed", found.size(), block.getName(),
                    (int) Math.sqrt(player.blockPosition().distSqr(found.get(0)))).withStyle(ChatFormatting.LIGHT_PURPLE), true);
            player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 0.6F);
        }
    }

    /**
     * Blocks matching the test in a column around the centre: within the radius horizontally, at
     * any depth or height of the world. Nearest first. Only loaded chunks are read, and sections
     * whose palette cannot hold a match are skipped whole.
     */
    public static List<BlockPos> scan(ServerLevel level, BlockPos centre, int radius, int cap, Predicate<BlockState> test) {
        List<BlockPos> out = new ArrayList<>();
        long r2 = (long) radius * radius;
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight() - 1;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int cx = (centre.getX() - radius) >> 4; cx <= (centre.getX() + radius) >> 4; cx++) {
            for (int cz = (centre.getZ() - radius) >> 4; cz <= (centre.getZ() + radius) >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                for (int i = 0; i < sections.length; i++) {
                    LevelChunkSection section = sections[i];
                    int baseY = level.getSectionYFromSectionIndex(i) << 4;
                    if (baseY + 15 < minY || baseY > maxY || section.hasOnlyAir() || !section.maybeHas(test)) continue;
                    for (int y = 0; y < 16; y++) {
                        int wy = baseY + y;
                        if (wy < minY || wy > maxY) continue;
                        for (int z = 0; z < 16; z++) {
                            for (int x = 0; x < 16; x++) {
                                int wx = (cx << 4) + x, wz = (cz << 4) + z;
                                long dx = wx - centre.getX(), dz = wz - centre.getZ();
                                if (dx * dx + dz * dz > r2) continue;
                                if (test.test(section.getBlockState(x, y, z))) out.add(cursor.set(wx, wy, wz).immutable());
                            }
                        }
                    }
                }
            }
        }
        out.sort(Comparator.comparingDouble(p -> p.distSqr(centre)));
        return out.size() > cap ? new ArrayList<>(out.subList(0, cap)) : out;
    }

    // ------------------------------------------------------------------ taking blocks

    /** Breaks the one block under the crosshair, whatever it is. */
    public static void breakAny(ServerPlayer player, BlockPos pos) {
        Harvest harvest = new Harvest(player);
        if (harvest.take(pos)) harvest.deliver();
        else player.displayClientMessage(Component.translatable("rangi.message.revelation_refused").withStyle(ChatFormatting.GRAY), true);
    }

    /** Breaks the whole connected vein of the block under the crosshair. */
    public static void vein(ServerPlayer player, BlockPos origin) {
        ServerLevel level = player.serverLevel();
        BlockState first = level.getBlockState(origin);
        if (first.isAir()) return;
        Block block = first.getBlock();
        List<BlockPos> vein = connected(level, origin, s -> s.is(block), VEIN_CAP, VEIN_REACH);
        Harvest harvest = new Harvest(player);
        for (BlockPos p : vein) harvest.take(p);
        if (harvest.broken == 0) {
            player.displayClientMessage(Component.translatable("rangi.message.revelation_refused").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        harvest.deliver();
        player.displayClientMessage(Component.translatable("rangi.message.revelation_vein", harvest.broken, block.getName())
                .withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

    /** The blocks touching the origin (edges and corners too) that pass the test, nearest first. */
    public static List<BlockPos> connected(ServerLevel level, BlockPos origin, Predicate<BlockState> test, int cap, int reach) {
        List<BlockPos> out = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(origin);
        seen.add(origin);
        long reach2 = (long) reach * reach;
        while (!queue.isEmpty() && out.size() < cap) {
            BlockPos p = queue.poll();
            if (!level.isLoaded(p) || !test.test(level.getBlockState(p))) continue;
            out.add(p);
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                BlockPos n = p.offset(dx, dy, dz);
                if (n.distSqr(origin) <= reach2 && seen.add(n)) queue.add(n);
            }
        }
        return out;
    }

    /** Every block of this kind around the caster comes to them, as if mined. */
    public static void pull(ServerPlayer player, Block block) {
        List<BlockPos> found = scan(player.serverLevel(), player.blockPosition(), PULL_RADIUS, PULL_CAP, s -> s.is(block));
        Harvest harvest = new Harvest(player);
        for (BlockPos p : found) harvest.take(p);
        if (harvest.broken == 0) {
            player.displayClientMessage(Component.translatable("rangi.message.revelation_none", block.getName()).withStyle(ChatFormatting.GRAY), true);
            return;
        }
        harvest.deliver();
        player.displayClientMessage(Component.translatable("rangi.message.revelation_pulled", harvest.broken, block.getName())
                .withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

    /** One use's worth of broken blocks: their drops and experience, handed over at the end. */
    public static final class Harvest {
        private final ServerPlayer player;
        private final ServerLevel level;
        private final List<ItemStack> drops = new ArrayList<>();
        private int xp;
        int broken;

        public Harvest(ServerPlayer player) {
            this.player = player;
            this.level = player.serverLevel();
        }

        public int broken() {
            return broken;
        }

        /** Breaks one block (any hardness); false when there is nothing there or it is protected. */
        public boolean take(BlockPos pos) {
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || !level.isLoaded(pos) || !LimboProtection.allowed(level, pos, player)) return false;
            if (MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, player))) return false;
            ItemStack tool = player.getMainHandItem();
            BlockEntity blockEntity = level.getBlockEntity(pos);
            List<ItemStack> got = new ArrayList<>(Block.getDrops(state, level, pos, blockEntity, player, tool));
            if (got.isEmpty()) {
                // Blocks with no loot of their own (bedrock, barriers, portal frames) give themselves.
                Item self = state.getBlock().asItem();
                if (self != Items.AIR) got.add(new ItemStack(self));
            }
            if (blockEntity instanceof Container container) {
                for (int i = 0; i < container.getContainerSize(); i++) {
                    ItemStack stack = container.getItem(i);
                    if (!stack.isEmpty()) got.add(stack.copy());
                }
                container.clearContent();
            }
            int fortune = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.BLOCK_FORTUNE, tool);
            int silk = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SILK_TOUCH, tool);
            xp += state.getExpDrop(level, level.random, pos, fortune, silk);
            if (broken < FX_CAP) {
                level.levelEvent(2001, pos, Block.getId(state));
                level.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 2, 0.3, 0.3, 0.3, 0.01);
            }
            level.removeBlock(pos, false);
            drops.addAll(got);
            broken++;
            return true;
        }

        /** Breaks one block (any hardness) and lets its drops and experience fall where it stood, as ordinary mining does. */
        public boolean takeAndDrop(BlockPos pos) {
            if (!take(pos)) return false;
            for (ItemStack stack : drops) Block.popResource(level, pos, stack);
            drops.clear();
            if (xp > 0) ExperienceOrb.award(level, Vec3.atCenterOf(pos), xp);
            xp = 0;
            return true;
        }

        /** Everything gathered goes into the inventory; what does not fit drops at the caster's feet. */
        public void deliver() {
            List<ItemStack> merged = new ArrayList<>();
            for (ItemStack stack : drops) {
                boolean joined = false;
                for (ItemStack m : merged) {
                    if (ItemStack.isSameItemSameTags(m, stack) && m.getCount() < m.getMaxStackSize()) {
                        int move = Math.min(stack.getCount(), m.getMaxStackSize() - m.getCount());
                        m.grow(move);
                        stack.shrink(move);
                        if (stack.isEmpty()) {
                            joined = true;
                            break;
                        }
                    }
                }
                if (!joined && !stack.isEmpty()) merged.add(stack.copy());
            }
            for (ItemStack stack : merged) {
                if (!player.getInventory().add(stack) && !stack.isEmpty()) player.drop(stack, false);
            }
            drops.clear();
            if (xp > 0) ExperienceOrb.award(level, Vec3.atCenterOf(player.blockPosition()), xp);
            xp = 0;
            level.playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, 0.8F);
        }
    }
}
