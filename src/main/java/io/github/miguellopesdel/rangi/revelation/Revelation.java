package io.github.miguellopesdel.rangi.revelation;

import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.ability.Targeting;
import io.github.miguellopesdel.rangi.authority.BodyDivision;
import io.github.miguellopesdel.rangi.heart.Hearts;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.RevelationCatalogPacket;
import io.github.miguellopesdel.rangi.network.RevelationGuidePacket;
import io.github.miguellopesdel.rangi.network.RevelationRevealPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Authority of Revelation: nothing in the world stays hidden. Its modes reach through stone
 * (reveal, vein, pull, and a switch that lets a left click break anything) or across the whole world (where a creature is born, where an
 * item comes from, where a structure stands). V acts; R opens the search; sneak + R clears
 * what is shown.
 */
@Mod.EventBusSubscriber(modid = io.github.miguellopesdel.rangi.Rangi.MOD_ID)
public final class Revelation {
    public static final int REVEAL = 0, VEIN = 1, BREAK = 2, PULL = 3, MOB = 4, DROP = 5, STRUCTURE = 6, CONTAINER = 7, PLAYER = 8, MODES = 9;
    /** How far the crosshair reaches for the modes that act on one block. */
    public static final double REACH = 256.0;
    private static final String ROOT = "rangi_revelation";

    /** What the search screen is looking through. */
    public enum Kind { BLOCK, MOB, ITEM, STRUCTURE, PLAYER }

    /** What the search screen asks of the server. */
    public enum Action { INFO, REVEAL, PULL, LOCATE, CONTAINERS, PROSPECT }

    private Revelation() {
    }

    public static int mode(Player player) {
        return Math.floorMod(RangiPowers.mode(player, RangiAbility.REVELATION), MODES);
    }

    private static void setMode(ServerPlayer player, int mode) {
        RangiPowers.setMode(player, RangiAbility.REVELATION, mode);
    }

    public static void cycleMode(ServerPlayer player) {
        int mode = (mode(player) + 1) % MODES;
        setMode(player, mode);
        player.displayClientMessage(Component.translatable("rangi.message.revelation_mode",
                Component.translatable("rangi.revelation." + mode)).withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

    /** The search kind each mode works with. */
    public static Kind kindOf(int mode) {
        return switch (mode) {
            case MOB -> Kind.MOB;
            case DROP, CONTAINER -> Kind.ITEM;
            case STRUCTURE -> Kind.STRUCTURE;
            case PLAYER -> Kind.PLAYER;
            default -> Kind.BLOCK;
        };
    }

    // ------------------------------------------------------------------ keys

    /** V: act with the current mode. */
    public static void use(ServerPlayer player) {
        if (!BodyDivision.canAct(player)) return;
        LimboProtection.push(player);
        try {
            int mode = mode(player);
            switch (mode) {
                case BREAK -> toggleBreaker(player);
                case VEIN -> {
                    BlockHitResult hit = Targeting.block(player, REACH);
                    if (hit == null) {
                        player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
                        return;
                    }
                    Mining.vein(player, hit.getBlockPos());
                }
                case REVEAL, PULL -> {
                    Block block = blockTarget(player);
                    if (block == null) {
                        openSearch(player, Kind.BLOCK);
                        return;
                    }
                    if (mode == REVEAL) Mining.reveal(player, block);
                    else Mining.pull(player, block);
                }
                case CONTAINER -> {
                    ResourceLocation target = target(player, Kind.ITEM);
                    net.minecraft.world.item.Item item = target == null ? null : ForgeRegistries.ITEMS.getValue(target);
                    if (item == null || target == null || !ForgeRegistries.ITEMS.containsKey(target)) openSearch(player, Kind.ITEM);
                    else Finder.findInContainers(player, item);
                }
                case PLAYER -> {
                    ServerPlayer followed = Finder.playerOf(player.server, target(player, Kind.PLAYER));
                    if (followed == null) openSearch(player, Kind.PLAYER);
                    else Finder.locatePlayer(player, followed);
                }
                default -> {
                    Kind kind = kindOf(mode);
                    ResourceLocation target = target(player, kind);
                    if (target == null) openSearch(player, kind);
                    else {
                        Finder.stopFollowing(player);
                        Seeker.locate(player, kind, target);
                    }
                }
            }
        } finally {
            LimboProtection.pop();
        }
    }

    /** R: open the search; sneaking, clear the guide and the revealed blocks instead. */
    public static void secondary(ServerPlayer player) {
        if (player.isShiftKeyDown()) {
            clear(player);
            player.displayClientMessage(Component.translatable("rangi.message.revelation_cleared").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        openSearch(player, kindOf(mode(player)));
    }

    public static void clear(ServerPlayer player) {
        Finder.stopFollowing(player);
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), RevelationGuidePacket.clear());
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new RevelationRevealPacket(new long[0], 0));
    }

    public static void openSearch(ServerPlayer player, Kind kind) {
        Seeker.Catalog catalog = Seeker.catalog(player.server);
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new RevelationCatalogPacket(kind.ordinal(), catalog.structures(), catalog.naturalMobs(), catalog.droppedItems(),
                        player.server.getPlayerList().getPlayers().stream().map(Finder::idOf).toList(),
                        player.server.getPlayerList().getPlayers().stream().map(p -> p.getGameProfile().getName()).toList()));
    }

    /**
     * Ticks between two asks of one player: a search of the world (a structure, every block of a kind) is heavy,
     * and a screen sending them as fast as it can would hold the server up.
     */
    private static final int ACT_GAP = 10, INFO_GAP = 2;
    private static final java.util.Map<java.util.UUID, long[]> LAST_ASKED = new java.util.HashMap<>();

    private static boolean tooSoon(ServerPlayer player, int gap) {
        long now = player.server.getTickCount();
        long[] last = LAST_ASKED.computeIfAbsent(player.getUUID(), k -> new long[]{Long.MIN_VALUE / 2, Long.MIN_VALUE / 2});
        int slot = gap == INFO_GAP ? 1 : 0;
        if (now - last[slot] < gap) return true;
        last[slot] = now;
        return false;
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void loggedOut(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_ASKED.remove(event.getEntity().getUUID());
    }

    /** A request from the search screen. */
    public static void handle(ServerPlayer player, Kind kind, ResourceLocation id, Action action) {
        // the same screen, choosing what the prospecting arms go after: theirs to answer, not the revelation's
        if (action == Action.PROSPECT) {
            if (kind == Kind.BLOCK) io.github.miguellopesdel.rangi.arms.Prospect.chooseBlock(player, id);
            return;
        }
        if (!RangiPowers.can(player, RangiAbility.REVELATION) || !Seeker.valid(player.server, kind, id)) return;
        if (tooSoon(player, action == Action.INFO ? INFO_GAP : ACT_GAP)) return;
        if (action == Action.INFO) {
            Seeker.sendInfo(player, kind, id);
            return;
        }
        if (!BodyDivision.canAct(player)) return;
        RangiPowers.select(player, RangiAbility.REVELATION);
        setTarget(player, kind, id);
        LimboProtection.push(player);
        try {
            switch (action) {
                case REVEAL, PULL -> {
                    Block block = ForgeRegistries.BLOCKS.getValue(id);
                    if (kind != Kind.BLOCK || block == null) return;
                    setMode(player, action == Action.REVEAL ? REVEAL : PULL);
                    if (action == Action.REVEAL) Mining.reveal(player, block);
                    else Mining.pull(player, block);
                }
                case LOCATE -> {
                    if (kind == Kind.BLOCK) return;
                    setMode(player, switch (kind) {
                        case MOB -> MOB;
                        case ITEM -> DROP;
                        case PLAYER -> PLAYER;
                        default -> STRUCTURE;
                    });
                    if (kind == Kind.PLAYER) {
                        ServerPlayer target = Finder.playerOf(player.server, id);
                        if (target != null) Finder.locatePlayer(player, target);
                        return;
                    }
                    Finder.stopFollowing(player);
                    Seeker.locate(player, kind, id);
                }
                case CONTAINERS -> {
                    net.minecraft.world.item.Item item = ForgeRegistries.ITEMS.getValue(id);
                    if (kind != Kind.ITEM || item == null) return;
                    setMode(player, CONTAINER);
                    Finder.findInContainers(player, item);
                }
                default -> { }
            }
        } finally {
            LimboProtection.pop();
            Hearts.sendState(player);
        }
    }

    // ------------------------------------------------------------------ breaking anything

    private static final String BREAKER = "breaker";

    /** While on, a left click breaks any block at once (bedrock too) and it drops as mined, whatever ability is selected. */
    public static boolean breaker(Player player) {
        return data(player).getBoolean(BREAKER);
    }

    public static void toggleBreaker(ServerPlayer player) {
        boolean on = !breaker(player);
        CompoundTag tag = data(player);
        tag.putBoolean(BREAKER, on);
        save(player, tag);
        player.displayClientMessage(Component.translatable(on ? "rangi.message.revelation_breaker_on" : "rangi.message.revelation_breaker_off")
                .withStyle(on ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GRAY), true);
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (!breaker(player) || !RangiPowers.can(player, RangiAbility.REVELATION) || !BodyDivision.canAct(player)) return;
        LimboProtection.push(player);
        try {
            Mining.Harvest harvest = new Mining.Harvest(player);
            if (harvest.takeAndDrop(event.getPos())) {
                event.setCanceled(true); // already broken: the ordinary digging must not start
            }
        } finally {
            LimboProtection.pop();
        }
    }

    // ------------------------------------------------------------------ remembered targets

    /** The block to reveal or pull: the one last chosen, or the one under the crosshair. */
    private static Block blockTarget(ServerPlayer player) {
        BlockHitResult hit = Targeting.block(player, REACH);
        if (player.isShiftKeyDown() && hit != null) {
            Block aimed = player.level().getBlockState(hit.getBlockPos()).getBlock();
            setTarget(player, Kind.BLOCK, ForgeRegistries.BLOCKS.getKey(aimed));
            return aimed;
        }
        ResourceLocation id = target(player, Kind.BLOCK);
        Block chosen = id == null ? null : ForgeRegistries.BLOCKS.getValue(id);
        if (chosen != null && id != null && ForgeRegistries.BLOCKS.containsKey(id)) return chosen;
        if (hit == null) return null;
        Block aimed = player.level().getBlockState(hit.getBlockPos()).getBlock();
        setTarget(player, Kind.BLOCK, ForgeRegistries.BLOCKS.getKey(aimed));
        return aimed;
    }

    public static ResourceLocation target(Player player, Kind kind) {
        String raw = data(player).getString(kind.name());
        return raw.isEmpty() ? null : ResourceLocation.tryParse(raw);
    }

    public static void setTarget(Player player, Kind kind, ResourceLocation id) {
        if (id == null) return;
        CompoundTag tag = data(player);
        tag.putString(kind.name(), id.toString());
        save(player, tag);
    }

    private static void save(Player player, CompoundTag tag) {
        CompoundTag persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        persisted.put(ROOT, tag);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }

    private static CompoundTag data(Player player) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound(ROOT);
    }
}
