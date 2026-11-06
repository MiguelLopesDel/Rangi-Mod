package io.github.miguellopesdel.rangi.revelation;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.RevelationGuidePacket;
import io.github.miguellopesdel.rangi.network.RevelationRevealPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Revelation's newer sights: an item hidden in any container around you (other mods' storage
 * included, and inside shulker boxes kept in them), and where any player of the world stands,
 * followed as they move.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Finder {
    /** Containers are searched in a column this wide around the caster, at any depth. */
    public static final int CONTAINER_RADIUS = 160;
    /** A followed player's guide is refreshed this often (ticks). */
    private static final int FOLLOW_EVERY = 10;
    private static final double ARRIVED = 4.0;

    /** seeker -> the player they are following. */
    private static final Map<UUID, UUID> FOLLOWING = new HashMap<>();

    private Finder() {
    }

    // ------------------------------------------------------------------ containers

    private record Hit(Vec3 pos, int count, Component holder) { }

    public static void findInContainers(ServerPlayer player, Item item) {
        stopFollowing(player);
        ServerLevel level = player.serverLevel();
        BlockPos c = player.blockPosition();
        long r2 = (long) CONTAINER_RADIUS * CONTAINER_RADIUS;
        List<Hit> hits = new ArrayList<>();
        for (int cx = (c.getX() - CONTAINER_RADIUS) >> 4; cx <= (c.getX() + CONTAINER_RADIUS) >> 4; cx++) {
            for (int cz = (c.getZ() - CONTAINER_RADIUS) >> 4; cz <= (c.getZ() + CONTAINER_RADIUS) >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    BlockPos p = be.getBlockPos();
                    long dx = p.getX() - c.getX(), dz = p.getZ() - c.getZ();
                    if (dx * dx + dz * dz > r2) continue;
                    int n = count(be, item);
                    if (n > 0) hits.add(new Hit(Vec3.atCenterOf(p), n, be.getBlockState().getBlock().getName()));
                }
            }
        }
        AABB column = new AABB(c.getX() - CONTAINER_RADIUS, level.getMinBuildHeight(), c.getZ() - CONTAINER_RADIUS,
                c.getX() + CONTAINER_RADIUS, level.getMaxBuildHeight(), c.getZ() + CONTAINER_RADIUS);
        for (Entity e : level.getEntitiesOfClass(Entity.class, column, e -> e instanceof Container && e != player)) {
            int n = countContainer((Container) e, item);
            if (n > 0) hits.add(new Hit(e.position(), n, e.getDisplayName()));
        }
        Component name = item.getDescription();
        if (hits.isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.revelation.containers.none", name).withStyle(ChatFormatting.GRAY), true);
            return;
        }
        Vec3 me = player.position();
        hits.sort(Comparator.comparingDouble(h -> h.pos().distanceToSqr(me)));
        long[] packed = hits.stream().limit(Mining.REVEAL_CAP).mapToLong(h -> BlockPos.containing(h.pos()).asLong()).toArray();
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new RevelationRevealPacket(packed, Mining.REVEAL_TICKS));
        Hit nearest = hits.get(0);
        int total = hits.stream().mapToInt(Hit::count).sum();
        Component label = Component.translatable("rangi.revelation.guide.in_container", nearest.count(), name, nearest.holder());
        if (nearest.pos().distanceTo(me) >= ARRIVED) {
            RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new RevelationGuidePacket(level.dimension().location(), nearest.pos(), label, true));
        }
        player.displayClientMessage(Component.translatable("rangi.revelation.containers.found", hits.size(), total, name,
                (int) nearest.pos().distanceTo(me)).withStyle(ChatFormatting.LIGHT_PURPLE), true);
        level.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.0F, 1.2F);
    }

    /** How many of the item a block entity holds (its own slots; any mod's storage through the item capability). */
    static int count(BlockEntity be, Item item) {
        // A container's own slots first: a double chest's capability would count both halves twice.
        if (be instanceof Container container) return countContainer(container, item);
        IItemHandler handler = be.getCapability(ForgeCapabilities.ITEM_HANDLER).resolve().orElse(null);
        if (handler == null) return 0;
        int n = 0;
        for (int i = 0; i < handler.getSlots(); i++) n += countStack(handler.getStackInSlot(i), item, 0);
        return n;
    }

    static int countContainer(Container container, Item item) {
        int n = 0;
        for (int i = 0; i < container.getContainerSize(); i++) n += countStack(container.getItem(i), item, 0);
        return n;
    }

    /** The item itself, or inside a box carried in the slot (a shulker box kept in a chest). */
    private static int countStack(ItemStack stack, Item item, int depth) {
        if (stack.isEmpty()) return 0;
        if (stack.is(item)) return stack.getCount();
        CompoundTag tag = stack.getTag();
        if (tag == null || depth > 2 || !tag.contains("BlockEntityTag", Tag.TAG_COMPOUND)) return 0;
        ListTag inside = tag.getCompound("BlockEntityTag").getList("Items", Tag.TAG_COMPOUND);
        int n = 0;
        for (int i = 0; i < inside.size(); i++) n += countStack(ItemStack.of(inside.getCompound(i)), item, depth + 1) * stack.getCount();
        return n;
    }

    // ------------------------------------------------------------------ players

    /** Player entries in the search are named player:<uuid>. */
    public static ResourceLocation idOf(ServerPlayer p) {
        return new ResourceLocation("player", p.getUUID().toString().toLowerCase(Locale.ROOT));
    }

    public static ServerPlayer playerOf(MinecraftServer server, ResourceLocation id) {
        if (id == null || !"player".equals(id.getNamespace())) return null;
        try {
            return server.getPlayerList().getPlayer(UUID.fromString(id.getPath()));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Points to a player wherever they are, and keeps following them. */
    public static void locatePlayer(ServerPlayer seeker, ServerPlayer target) {
        if (target == seeker) {
            seeker.displayClientMessage(Component.translatable("rangi.revelation.player.self").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        FOLLOWING.put(seeker.getUUID(), target.getUUID());
        point(seeker, target);
        Component where = Component.translatable("rangi.revelation.player.at", target.getDisplayName(), Seeker.dimensionName(target.level().dimension()),
                coords(target.position()));
        seeker.displayClientMessage(where.copy().withStyle(ChatFormatting.LIGHT_PURPLE), true);
        seeker.serverLevel().playSound(null, seeker.blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.0F, 1.2F);
    }

    private static void point(ServerPlayer seeker, ServerPlayer target) {
        Component label = Component.translatable("rangi.revelation.guide.player", target.getDisplayName());
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> seeker),
                new RevelationGuidePacket(target.level().dimension().location(), target.position(), label, true));
    }

    public static void stopFollowing(ServerPlayer seeker) {
        FOLLOWING.remove(seeker.getUUID());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || FOLLOWING.isEmpty()) return;
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getTickCount() % FOLLOW_EVERY != 0) return;
        for (Map.Entry<UUID, UUID> e : List.copyOf(FOLLOWING.entrySet())) {
            ServerPlayer seeker = server.getPlayerList().getPlayer(e.getKey());
            ServerPlayer target = server.getPlayerList().getPlayer(e.getValue());
            if (seeker == null) {
                FOLLOWING.remove(e.getKey());
                continue;
            }
            if (target == null) {
                FOLLOWING.remove(e.getKey());
                RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> seeker), RevelationGuidePacket.clear());
                seeker.displayClientMessage(Component.translatable("rangi.revelation.player.gone").withStyle(ChatFormatting.GRAY), true);
                continue;
            }
            if (target.level() == seeker.level() && target.position().distanceTo(seeker.position()) < ARRIVED) {
                FOLLOWING.remove(e.getKey()); // found: the guide lets go on the client by itself
                continue;
            }
            point(seeker, target);
        }
    }

    /** What the search's side panel shows about a player. */
    public static List<Component> info(ServerPlayer seeker, ServerPlayer target) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("rangi.revelation.info.world").withStyle(ChatFormatting.GRAY));
        lines.add(Seeker.dimensionName(target.level().dimension()).copy().withStyle(ChatFormatting.WHITE));
        lines.add(Component.translatable("rangi.revelation.info.position").withStyle(ChatFormatting.GRAY));
        lines.add(Component.literal(coords(target.position())).withStyle(ChatFormatting.WHITE));
        if (target.level() == seeker.level()) {
            lines.add(Component.translatable("rangi.revelation.info.distance").withStyle(ChatFormatting.GRAY));
            lines.add(Component.literal(String.format(Locale.ROOT, "%,d m", (int) target.position().distanceTo(seeker.position()))).withStyle(ChatFormatting.WHITE));
        }
        lines.add(Component.translatable("rangi.revelation.info.health").withStyle(ChatFormatting.GRAY));
        lines.add(Component.literal(String.format(Locale.ROOT, "%.0f / %.0f", target.getHealth(), target.getMaxHealth())).withStyle(ChatFormatting.WHITE));
        return lines;
    }

    static String coords(Vec3 v) {
        return String.format(Locale.ROOT, "%d, %d, %d", (int) Math.floor(v.x), (int) Math.floor(v.y), (int) Math.floor(v.z));
    }
}
