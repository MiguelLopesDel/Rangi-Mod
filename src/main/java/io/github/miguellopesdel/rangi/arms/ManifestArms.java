package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.network.ArmsPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Independent manifestations, owned and commanded by their respective players. */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class ManifestArms {
    /** The techniques; the fifth (number 4) is the hand (Grasp), that seizes one creature; the sixth (5), being borne up (Lift). */
    public static final int MODES = 17;
    /**
     * The thirteenth to sixteenth: hands out of the ground holding creatures by the feet; a hand laying blocks;
     * a hand picking what is ripe; a hand fetching what is looked at, however far.
     */
    public static final int ROOTS = 12, BUILD = 13, HARVEST = 14, FETCH = 15;
    /** The seventeenth: calling the one the arms truly belong to (V), and how she behaves (R). */
    public static final int MISTRESS = 16;
    /** The ninth (8): parrying (Parry), turned on and off rather than swung. */
    public static final int PARRY = 8;
    /** The ninth and tenth: the arms keeping their owner's back; all of them beating one creature down. */
    public static final int REARGUARD = 9, BEATDOWN = 10;
    /** The eleventh: a hand digging out what is looked at, in a chosen shape. */
    public static final int EXCAVATE = 11;
    /** The fourth technique: the legion of arms (Legion), summoned and bidden rather than swung. */
    public static final int LEGION = 3;
    private static final String HIDDEN = "rangiArmsHidden";
    private static final Map<UUID, ArmsPacket> ACTIVE = new HashMap<>();
    private ManifestArms() { }

    private static void publish(ServerPlayer player, ArmsPacket packet) {
        ACTIVE.put(player.getUUID(), packet);
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), packet);
    }

    public static void use(ServerPlayer player) {
        if (player.isSpectator() || !player.isAlive()) return;
        if (player.isShiftKeyDown()) { dismiss(player); return; }
        // what the hands are busy with is theirs to finish, whatever technique is chosen meanwhile (one changed in a
        // hurry must not leave a piece or a creature held with no way to let it go); only what goes on beside them
        // (the legion, guarding, lifting) is used as itself
        int chosen = Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES);
        boolean beside = chosen == LEGION || chosen == PARRY || chosen == REARGUARD || chosen == BEATDOWN || chosen == 5 || chosen == MISTRESS;
        if (!beside && chosen != 7 && Grasp.busy(player)) { Grasp.use(player); return; }
        if (!beside && chosen != 4 && Uproot.busy(player)) { Uproot.use(player); return; }
        if (chosen == MISTRESS) {
            io.github.miguellopesdel.rangi.mistress.Mistress.toggle(player);
            return;
        }
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == LEGION) {
            if (!Legion.executeVoiceOrder(player)) Legion.toggle(player);
            return;
        }
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == PARRY) {
            Parry.toggle(player);
            return;
        }
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == REARGUARD) {
            Legion.keepBack(player);
            return;
        }
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == BEATDOWN) {
            Legion.beatDown(player);
            return;
        }
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == ROOTS) {
            Roots.use(player);
            return;
        }
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == BUILD) {
            Build.use(player);
            return;
        }
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == HARVEST) {
            Harvest.use(player);
            return;
        }
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == FETCH) {
            Fetch.use(player);
            return;
        }
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == EXCAVATE) {
            Excavate.use(player);
            return;
        }
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == 4) {
            Grasp.use(player);
            return;
        }
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == 5) {
            Lift.toggle(player);
            return;
        }
        // the eighth (7): tearing up the world (Uproot)
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == 7) {
            Uproot.use(player);
            return;
        }
        // the seventh (6): prospecting (Prospect)
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == 6) {
            Prospect.use(player);
            return;
        }
        ArmsPacket old = ACTIVE.get(player.getUUID());
        int mode = Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES);
        Vec3 origin = player.position().add(0, player.getBbHeight() * 0.55, 0);
        ArmShape shape = ArmShape.aimed(origin, player.getLookAngle(), mode);
        long now = player.level().getGameTime();
        if (old == null) {
            // Manifest beside the body first; summoning alone must not carve the terrain.
            publish(player, new ArmsPacket(player.getId(), true, !player.getPersistentData().getBoolean(HIDDEN),
                    mode, -1, origin, shape.forward()));
            player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.EVOKER_CAST_SPELL,
                    SoundSource.PLAYERS, 0.7F, 0.6F);
            return;
        }
        if (old != null && old.started() >= 0 && now - old.started() <
                ArmShape.aimed(old.origin(), old.direction(), old.mode()).duration()) return;
        // Starting another blow never creates an unbounded backlog of terrain jobs.
        if (!ArmDestruction.start(player, shape)) {
            player.displayClientMessage(Component.translatable("rangi.arms.busy"), true);
            return;
        }
        publish(player, new ArmsPacket(player.getId(), true, !player.getPersistentData().getBoolean(HIDDEN),
                mode, now, origin, shape.forward()));
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.IRON_GOLEM_ATTACK,
                SoundSource.PLAYERS, 2.5F, mode == 2 ? 0.45F : 0.7F);
    }

    public static void secondary(ServerPlayer player) {
        if (Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS), MODES) == MISTRESS && !Uproot.holding(player)) {
            io.github.miguellopesdel.rangi.mistress.Mistress.cycleMode(player);
            return;
        }
        // holding a piece of the world: R turns it a quarter round
        if (Uproot.holding(player)) {
            Uproot.turn(player);
            return;
        }
        boolean hidden = !player.getPersistentData().getBoolean(HIDDEN);
        player.getPersistentData().putBoolean(HIDDEN, hidden);
        ArmsPacket old = ACTIVE.get(player.getUUID());
        if (old != null) publish(player, new ArmsPacket(old.owner(), true, !hidden,
                old.mode(), old.started(), old.origin(), old.direction()));
        RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new io.github.miguellopesdel.rangi.network.ArmsHiddenPacket(player.getId(), hidden));
        player.displayClientMessage(Component.translatable(hidden ? "rangi.arms.hidden" : "rangi.arms.visible"), true);
    }

    /** Whether a player's arms are hidden (none of them drawn, whatever they do, by anyone). */
    public static boolean hidden(net.minecraft.world.entity.player.Player player) {
        return player.getPersistentData().getBoolean(HIDDEN);
    }

    @SubscribeEvent
    public static void loggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        tellHidden(event.getEntity());
    }

    @SubscribeEvent
    public static void respawned(PlayerEvent.PlayerRespawnEvent event) {
        tellHidden(event.getEntity());
    }

    @SubscribeEvent
    public static void changedWorld(PlayerEvent.PlayerChangedDimensionEvent event) {
        tellHidden(event.getEntity());
    }

    /** A player whose arms are hidden, in a world new to their client: told so again (the client forgets with the world). */
    private static void tellHidden(net.minecraft.world.entity.player.Player player) {
        if (player instanceof ServerPlayer p) Parry.tell(p);
        if (player instanceof ServerPlayer p && hidden(p))
            RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new io.github.miguellopesdel.rangi.network.ArmsHiddenPacket(p.getId(), true));
    }

    /** A technique chosen outright (on a wheel, say): that one, whatever the arms are doing meanwhile. */
    public static void selectMode(ServerPlayer player, int mode) {
        mode = Math.floorMod(mode, MODES);
        RangiPowers.setMode(player, RangiAbility.ARMS, mode);
        player.displayClientMessage(Component.translatable("rangi.arms." + mode), true);
    }

    public static void cycleMode(ServerPlayer player) {
        int mode = Math.floorMod(RangiPowers.mode(player, RangiAbility.ARMS) + 1, MODES);
        RangiPowers.setMode(player, RangiAbility.ARMS, mode);
        player.displayClientMessage(Component.translatable("rangi.arms." + mode), true);
    }

    public static void dismiss(ServerPlayer player) {
        Legion.dismiss(player);
        Grasp.dismiss(player);
        Lift.stop(player);
        Prospect.dismiss(player);
        Uproot.dismiss(player);
        Excavate.dismiss(player);
        Build.dismiss(player);
        Roots.dismiss(player);
        Harvest.dismiss(player);
        Fetch.dismiss(player);
        ArmsPacket old = ACTIVE.remove(player.getUUID());
        ArmDestruction.cancel(player.getUUID());
        if (old != null) RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new ArmsPacket(player.getId(), false, false, 0, -1, Vec3.ZERO, new Vec3(0, 0, 1)));
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) return;
        Ward.listen();
        Parry.listen();
        Lift.listen();
        SoftLanding.listen();
        Prospect.listen();
        Uproot.listen();
        ArmsPacket state = ACTIVE.get(p.getUUID());
        if (state != null && (!p.isAlive() || p.isSpectator() || state.owner() != p.getId()
                || !RangiPowers.can(p, RangiAbility.ARMS))) dismiss(p);
        if (p.isAlive() && RangiPowers.can(p, RangiAbility.ARMS)) see(p);
    }

    /**
     * Whoever has the arms sees all there is, dark or not: lit as if by day in caves and at night, and
     * nothing that darkens the eyes (a warden's darkness, blindness) takes hold of them. Kept up quietly
     * (no swirls about them, no mark on the screen), renewed well before it would start to flicker, and
     * never cutting short a longer sight of the same kind they had already.
     */
    private static void see(ServerPlayer p) {
        var sight = p.getEffect(net.minecraft.world.effect.MobEffects.NIGHT_VISION);
        if (sight == null || sight.getDuration() < 260 && !sight.isInfiniteDuration())
            p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, 440, 0, true, false, false));
        if (p.hasEffect(net.minecraft.world.effect.MobEffects.DARKNESS)) p.removeEffect(net.minecraft.world.effect.MobEffects.DARKNESS);
        if (p.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS)) p.removeEffect(net.minecraft.world.effect.MobEffects.BLINDNESS);
    }

    @SubscribeEvent
    public static void tracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer viewer)) return;
        ArmsPacket state = ACTIVE.get(event.getTarget().getUUID());
        if (state != null) RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), state);
        if (event.getTarget() instanceof ServerPlayer target && hidden(target))
            RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), new io.github.miguellopesdel.rangi.network.ArmsHiddenPacket(target.getId(), true));
    }
    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) dismiss(p);
    }
    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) dismiss(p);
    }
    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) { ACTIVE.clear(); ArmDestruction.clear(); }
}
