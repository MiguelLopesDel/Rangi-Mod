package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.Targeting;
import io.github.miguellopesdel.rangi.entity.AbsoluteKill;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.SentencePacket;
import io.github.miguellopesdel.rangi.registry.ModDamageTypes;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Irreversible Sentence: a countdown on an enemy; at zero it dies, whatever its health or
 * protections (absolute damage). The one way out: the user strikes it directly during the count.
 * Saved on the condemned, so it keeps counting across a reload.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Sentences {
    public static final int TICKS = 30 * 20;
    private static final String TAG = "rangi:sentence";
    private static final double RANGE = 64.0;

    /** Who passed the sentence, and how long is left. */
    public static final class Sentence {
        public final UUID owner;
        public int left;

        Sentence(UUID owner, int left) {
            this.owner = owner;
            this.left = left;
        }
    }

    private static final Map<UUID, Sentence> SENTENCES = new ConcurrentHashMap<>();

    private Sentences() {
    }

    public static Sentence of(Entity e) {
        return SENTENCES.get(e.getUUID());
    }

    /** V: sentence the creature under the crosshair. */
    public static void use(ServerPlayer player) {
        LivingEntity target = Targeting.creature(player, RANGE);
        if (target == null) {
            player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        if (SENTENCES.containsKey(target.getUUID())) {
            player.displayClientMessage(Component.translatable("rangi.message.sentence_already", target.getDisplayName())
                    .withStyle(ChatFormatting.GRAY), true);
            return;
        }
        sentence(player.getUUID(), target, TICKS);
        player.serverLevel().playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.WITHER_SPAWN,
                SoundSource.PLAYERS, 0.6F, 1.8F);
        player.displayClientMessage(Component.translatable("rangi.message.sentence_on", target.getDisplayName(), TICKS / 20)
                .withStyle(ChatFormatting.DARK_RED), true);
    }

    public static void sentence(UUID owner, LivingEntity target, int ticks) {
        Sentence s = new Sentence(owner, ticks);
        SENTENCES.put(target.getUUID(), s);
        save(target, s);
        broadcast(target, ticks);
    }

    private static void save(Entity e, Sentence s) {
        CompoundTag t = new CompoundTag();
        t.putUUID("owner", s.owner);
        t.putInt("left", s.left);
        e.getPersistentData().put(TAG, t);
    }

    public static void lift(Entity e) {
        if (SENTENCES.remove(e.getUUID()) != null) {
            e.getPersistentData().remove(TAG);
            broadcast(e, -1);
        }
    }

    private static void broadcast(Entity e, int left) {
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> e), new SentencePacket(e.getId(), left));
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        for (var entry : SENTENCES.entrySet()) {
            Entity e = level.getEntity(entry.getKey());
            if (!(e instanceof LivingEntity living)) {
                continue;
            }
            Sentence s = entry.getValue();
            if (!living.isAlive()) {
                lift(living);
                continue;
            }
            s.left--;
            if (s.left % 20 == 0) {
                save(living, s);
                broadcast(living, s.left);
                if (s.left > 0 && s.left <= 100) {
                    level.playSound(null, living.getX(), living.getY(), living.getZ(), SoundEvents.NOTE_BLOCK_BASEDRUM.value(),
                            SoundSource.HOSTILE, 1.0F, 0.5F);
                }
            }
            if (s.left <= 0) {
                lift(living);
                Entity owner = level.getServer().getPlayerList().getPlayer(s.owner);
                level.playSound(null, living.getX(), living.getY(), living.getZ(), SoundEvents.WITHER_DEATH, SoundSource.HOSTILE, 0.8F, 1.6F);
                AbsoluteKill.kill(living, ModDamageTypes.SENTENCE, null, owner);
            }
        }
    }

    /** The user striking the condemned directly, by any means, breaks the sentence. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(LivingAttackEvent event) {
        Entity attacker = event.getSource().getEntity();
        LivingEntity victim = event.getEntity();
        Sentence s = attacker == null || victim.level().isClientSide() ? null : SENTENCES.get(victim.getUUID());
        if (s != null && s.owner.equals(attacker.getUUID()) && !event.getSource().is(ModDamageTypes.SENTENCE)) {
            lift(victim);
            if (attacker instanceof ServerPlayer p) {
                p.displayClientMessage(Component.translatable("rangi.message.sentence_broken", victim.getDisplayName())
                        .withStyle(ChatFormatting.GRAY), true);
            }
        }
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        Entity e = event.getEntity();
        if (!event.getLevel().isClientSide() && e.getPersistentData().contains(TAG)) {
            CompoundTag t = e.getPersistentData().getCompound(TAG);
            SENTENCES.put(e.getUUID(), new Sentence(t.getUUID("owner"), t.getInt("left")));
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        Sentence s = SENTENCES.get(event.getTarget().getUUID());
        if (s != null && event.getEntity() instanceof ServerPlayer viewer) {
            RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), new SentencePacket(event.getTarget().getId(), s.left));
        }
    }

    /** The world closing: nothing of this one carries into the next opened (kept on the sentenced themselves, read back as they load). */
    @SubscribeEvent
    public static void stopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        SENTENCES.clear();
    }
}
