package io.github.miguellopesdel.rangi.ability;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * There is one Rangi in a world (who holds the whole power) and one bearer of the arms (who holds the arms
 * alone); either may be, without the other. Who they are is kept with the world. Some abilities are the
 * Rangi's only, never held by anyone else on their own: the limbo and the eye.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Holders extends SavedData {
    private static final String NAME = "rangi_holders";

    private UUID rangi, arms;
    /** Those set free of the place while away: theirs no more when they come back (kept with the world). */
    private final java.util.Set<UUID> releasedRangi = new java.util.HashSet<>(), releasedArms = new java.util.HashSet<>();

    /** The place taken from one who is away: it goes when they come back. */
    public void releaseAway(UUID id, boolean wholePower) {
        (wholePower ? releasedRangi : releasedArms).add(id);
        setDirty();
    }

    public static Holders get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(Holders::load, Holders::new, NAME);
    }

    /** Whether an ability is the Rangi's alone (never granted to anyone on its own). */
    public static boolean rangiOnly(RangiAbility ability) {
        return ability == RangiAbility.LIMBO || ability == RangiAbility.COSMIC_EYE;
    }

    public UUID rangi() {
        return rangi;
    }

    public UUID arms() {
        return arms;
    }

    public void setRangi(UUID id) {
        rangi = id;
        setDirty();
    }

    public void setArms(UUID id) {
        arms = id;
        setDirty();
    }

    /** A name for whoever it is (as last seen), or their number if never seen here. */
    public static Component name(MinecraftServer server, UUID id) {
        if (id == null) return Component.translatable("rangi.command.nobody");
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        if (online != null) return online.getDisplayName();
        var cache = server.getProfileCache();
        String known = cache == null ? null : cache.get(id).map(com.mojang.authlib.GameProfile::getName).orElse(null);
        return Component.literal(known != null ? known : id.toString());
    }

    /**
     * Coming in: one who holds the whole power (or the arms alone) is the Rangi (or the bearer) if there is none
     * yet; if someone else is now, what they held has passed on, and is theirs no more.
     */
    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Holders h = get(player.server);
        UUID id = player.getUUID();
        // set free while away: what they held is gone
        if (h.releasedRangi.remove(id)) {
            h.setDirty();
            if (RangiPowers.full(player) && !id.equals(h.rangi)) {
                RangiPowers.set(player, false);
                player.sendSystemMessage(Component.translatable("rangi.message.power_passed").withStyle(ChatFormatting.GRAY));
            }
        }
        if (h.releasedArms.remove(id)) {
            h.setDirty();
            if (!RangiPowers.full(player) && RangiPowers.can(player, RangiAbility.ARMS) && !id.equals(h.arms)) {
                RangiPowers.revoke(player, RangiAbility.ARMS);
                player.sendSystemMessage(Component.translatable("rangi.message.arms_passed").withStyle(ChatFormatting.GRAY));
            }
        }
        if (RangiPowers.full(player)) {
            if (h.rangi == null) {
                h.setRangi(id);
                io.github.miguellopesdel.rangi.limbo.LimboRealmData.passTo(player);
            } else if (!h.rangi.equals(id)) {
                RangiPowers.set(player, false);
                player.sendSystemMessage(Component.translatable("rangi.message.power_passed").withStyle(ChatFormatting.GRAY));
            }
        }
        if (!RangiPowers.full(player) && RangiPowers.can(player, RangiAbility.ARMS)) {
            if (h.arms == null) h.setArms(id);
            else if (!h.arms.equals(id)) {
                RangiPowers.revoke(player, RangiAbility.ARMS);
                player.sendSystemMessage(Component.translatable("rangi.message.arms_passed").withStyle(ChatFormatting.GRAY));
            }
        }
        // (abilities that are the Rangi's alone never stay with anyone else)
        if (!RangiPowers.full(player))
            for (RangiAbility a : RangiAbility.values()) if (rangiOnly(a) && RangiPowers.can(player, a)) RangiPowers.revoke(player, a);
    }

    private static Holders load(CompoundTag tag) {
        Holders h = new Holders();
        if (tag.hasUUID("rangi")) h.rangi = tag.getUUID("rangi");
        if (tag.hasUUID("arms")) h.arms = tag.getUUID("arms");
        for (var t : tag.getList("releasedRangi", net.minecraft.nbt.Tag.TAG_INT_ARRAY)) h.releasedRangi.add(net.minecraft.nbt.NbtUtils.loadUUID(t));
        for (var t : tag.getList("releasedArms", net.minecraft.nbt.Tag.TAG_INT_ARRAY)) h.releasedArms.add(net.minecraft.nbt.NbtUtils.loadUUID(t));
        return h;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        if (rangi != null) tag.putUUID("rangi", rangi);
        if (arms != null) tag.putUUID("arms", arms);
        var rr = new net.minecraft.nbt.ListTag();
        releasedRangi.forEach(id -> rr.add(net.minecraft.nbt.NbtUtils.createUUID(id)));
        tag.put("releasedRangi", rr);
        var ra = new net.minecraft.nbt.ListTag();
        releasedArms.forEach(id -> ra.add(net.minecraft.nbt.NbtUtils.createUUID(id)));
        tag.put("releasedArms", ra);
        return tag;
    }
}
