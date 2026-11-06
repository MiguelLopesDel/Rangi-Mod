package io.github.miguellopesdel.rangi.pocket;

import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.PocketEntriesPacket;
import io.github.miguellopesdel.rangi.network.PocketRiftPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.netty.buffer.Unpooled;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Server side of the dimensional pocket: the rift, the sync, and every action on the grid. */
public final class Pocket {
    /** Keep each entries packet well under the 1 MiB server -> client payload limit. */
    private static final int BATCH_BYTES = 512 * 1024;
    /** Players looking into their pocket right now. */
    private static final Set<UUID> VIEWERS = new HashSet<>();

    private Pocket() {
    }

    /** V: tear the rift open beside you and reach in. */
    public static void open(ServerPlayer player) {
        if (!RangiPowers.can(player, io.github.miguellopesdel.rangi.ability.RangiAbility.POCKET)) {
            player.displayClientMessage(Component.translatable("rangi.message.no_power").withStyle(ChatFormatting.RED), true);
            return;
        }
        NetworkHooks.openScreen(player, new SimpleMenuProvider((id, inventory, p) -> new PocketMenu(id, inventory),
                Component.translatable("rangi.container.pocket")));
        if (!(player.containerMenu instanceof PocketMenu)) {
            return;
        }
        VIEWERS.add(player.getUUID());
        PocketStorage storage = PocketData.of(player.server, player.getUUID());
        storage.forgetChanges();
        sendAll(player, storage);
        rift(player, true);
        player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_POWER_SELECT,
                SoundSource.PLAYERS, 0.8F, 1.6F);
    }

    static void closed(ServerPlayer player) {
        if (VIEWERS.remove(player.getUUID())) {
            rift(player, false);
            player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_DEACTIVATE,
                    SoundSource.PLAYERS, 0.6F, 1.8F);
        }
    }

    private static void rift(ServerPlayer player, boolean open) {
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new PocketRiftPacket(player.getId(), open));
    }

    public static void startTracking(ServerPlayer viewer, ServerPlayer target) {
        if (VIEWERS.contains(target.getUUID())) {
            RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), new PocketRiftPacket(target.getId(), true));
        }
    }

    // ------------------------------------------------------------------ sync

    /** The whole index, in batches that each fit a packet comfortably. */
    private static void sendAll(ServerPlayer player, PocketStorage storage) {
        List<PocketEntriesPacket.Line> batch = new ArrayList<>();
        int bytes = 0;
        boolean first = true;
        for (PocketStorage.Entry e : storage.entries()) {
            int size = measure(e.proto);
            if (!batch.isEmpty() && bytes + size > BATCH_BYTES) {
                send(player, first, batch);
                first = false;
                batch = new ArrayList<>();
                bytes = 0;
            }
            batch.add(new PocketEntriesPacket.Line(e.id, e.count, e.proto));
            bytes += size + 16;
        }
        send(player, first, batch);
    }

    private static int measure(ItemStack stack) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeItem(stack);
            return buf.writerIndex();
        } finally {
            buf.release();
        }
    }

    private static void send(ServerPlayer player, boolean reset, List<PocketEntriesPacket.Line> lines) {
        RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new PocketEntriesPacket(reset, lines));
    }

    /** Server tick: tell each viewer what changed in their pocket (prototypes only for new kinds). */
    public static void tick(MinecraftServer server) {
        for (UUID id : List.copyOf(VIEWERS)) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null || !(player.containerMenu instanceof PocketMenu)) {
                VIEWERS.remove(id);
                continue;
            }
            PocketStorage storage = PocketData.of(server, id);
            List<Integer> changed = storage.drainChanges();
            if (changed.isEmpty()) {
                continue;
            }
            List<PocketEntriesPacket.Line> lines = new ArrayList<>();
            int bytes = 0;
            for (int entryId : changed) {
                PocketStorage.Entry e = storage.get(entryId);
                // Count 0 tells the client the kind is gone. The prototype rides along every time:
                // a kind can be emptied and refilled within the same tick.
                ItemStack proto = e == null ? ItemStack.EMPTY : e.proto;
                int size = e == null ? 8 : measure(proto) + 16;
                if (!lines.isEmpty() && bytes + size > BATCH_BYTES) {
                    send(player, false, lines);
                    lines = new ArrayList<>();
                    bytes = 0;
                }
                lines.add(new PocketEntriesPacket.Line(entryId, e == null ? 0 : e.count, proto));
                bytes += size;
            }
            send(player, false, lines);
        }
    }

    // ------------------------------------------------------------------ actions

    public enum Action {
        /** Take a stack (or half of one) onto the cursor, or into the inventory. */
        TAKE,
        /** Put the cursor's stack (or one of it) in. */
        PUT_CARRIED,
        /** Put the whole main inventory in (the hotbar stays). */
        PUT_INVENTORY
    }

    public static void handle(ServerPlayer player, Action action, int id, boolean alt, boolean toInventory) {
        if (!(player.containerMenu instanceof PocketMenu menu)) {
            return;
        }
        PocketStorage storage = PocketData.of(player.server, player.getUUID());
        switch (action) {
            case TAKE -> take(player, menu, storage, id, alt, toInventory);
            case PUT_CARRIED -> {
                ItemStack carried = menu.getCarried();
                if (!carried.isEmpty()) {
                    int amount = alt ? 1 : carried.getCount();
                    carried.shrink((int) storage.insert(carried, amount));
                    menu.setCarried(carried.isEmpty() ? ItemStack.EMPTY : carried);
                }
            }
            case PUT_INVENTORY -> {
                var inventory = player.getInventory();
                for (int slot = 9; slot < 36; slot++) {
                    ItemStack stack = inventory.getItem(slot);
                    if (!stack.isEmpty()) {
                        stack.shrink((int) storage.insert(stack, stack.getCount()));
                    }
                }
                inventory.setChanged();
            }
        }
        menu.broadcastChanges();
    }

    private static void take(ServerPlayer player, PocketMenu menu, PocketStorage storage, int id, boolean half, boolean toInventory) {
        PocketStorage.Entry entry = storage.get(id);
        if (entry == null) {
            return;
        }
        int full = (int) Math.min(entry.count, entry.proto.getMaxStackSize());
        int want = half ? Math.max(1, (full + 1) / 2) : full;
        if (toInventory) {
            ItemStack out = storage.extract(id, want);
            player.getInventory().add(out);
            if (!out.isEmpty()) {
                storage.insert(out, out.getCount()); // no room: it goes straight back
            }
            return;
        }
        ItemStack carried = menu.getCarried();
        if (carried.isEmpty()) {
            menu.setCarried(storage.extract(id, want));
        } else if (ItemStack.isSameItemSameTags(carried, entry.proto) && PocketStorage.key(carried).equals(PocketStorage.key(entry.proto))) {
            int room = carried.getMaxStackSize() - carried.getCount();
            ItemStack more = storage.extract(id, Math.min(room, want));
            carried.grow(more.getCount());
        }
    }
}
