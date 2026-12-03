package io.github.miguellopesdel.rangi.mistress.mind;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import io.github.miguellopesdel.rangi.mistress.Mistress;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.ItemFishedEvent;
import net.minecraftforge.event.entity.player.PlayerSleepInBedEvent;
import net.minecraftforge.event.entity.player.PlayerWakeUpEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What Amaya sees the player she is with do, as a person standing there would: blocks broken and placed, creatures
 * killed, things dropped, eaten, slept on, fished, gathered until her next words (see {@link #take}), and how they
 * carry themselves towards her (see {@link #bearing}). Only the player she is meeting in her vale, or her bonded one,
 * and only within her sight.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Sight {
    /** How far she notices what someone does (blocks). */
    static final double SIGHT = 32;
    /** Different things kept between two of her lines (the rest is too much to keep track of). */
    static final int KEPT = 24;
    /** How far back the approach or retreat is measured (game ticks). */
    static final long TREND = 60;

    private static final Map<UUID, Seen> SEEN = new HashMap<>();
    private static final Map<UUID, Deque<long[]>> GAPS = new HashMap<>();

    /** What one player did since her last line, each thing counted once with how often. */
    private static final class Seen {
        final Map<String, Integer> done = new LinkedHashMap<>();
        boolean notable;
    }

    private Sight() {
    }

    // ------------------------------------------------------------------ what they do

    /** She saw this: noted for her next line; something notable may make her speak on her own. */
    static void see(Player player, Vec3 at, String what, boolean notable) {
        if (!(player instanceof ServerPlayer p) || at == null) return;
        ArmsMistress her = herFor(p);
        if (her == null || her.level() != p.level() || her.position().distanceToSqr(at) > SIGHT * SIGHT) return;
        Seen s = SEEN.computeIfAbsent(p.getUUID(), k -> new Seen());
        if (s.done.size() >= KEPT && !s.done.containsKey(what)) return;
        s.done.merge(what, 1, Integer::sum);
        s.notable |= notable;
    }

    /** Something she should know by her next line (what she tried and could not do), with no call to speak. */
    public static void tell(UUID player, String what) {
        tell(player, what, false);
    }

    /** Something she saw or felt; notable makes her speak up unasked. */
    public static void tell(UUID player, String what, boolean notable) {
        Seen s = SEEN.computeIfAbsent(player, k -> new Seen());
        s.done.merge(what, 1, Integer::sum);
        s.notable |= notable;
    }

    /** Everything seen since her last line, as game events ("... (x3)" when repeated), and forgotten here. */
    public static List<String> take(UUID player) {
        Seen s = SEEN.remove(player);
        return s == null ? List.of() : lines(s.done);
    }

    static List<String> lines(Map<String, Integer> done) {
        List<String> out = new ArrayList<>();
        done.forEach((what, times) -> out.add(times > 1 ? what + " (x" + times + ")" : what));
        return out;
    }

    /** Whether she saw something since her last line worth speaking up about unasked. */
    public static boolean notable(UUID player) {
        Seen s = SEEN.get(player);
        return s != null && s.notable;
    }

    /** Her body, when this player is the one she is meeting in her vale or her bonded one. */
    static ArmsMistress herFor(ServerPlayer p) {
        MinecraftServer server = p.server;
        Mistress m = Mistress.get(server);
        if (m.wild()) return p.getUUID().equals(m.wildFor()) ? Mistress.wildBody(server) : null;
        return p.getUUID().equals(m.owner()) ? Mistress.body(server) : null;
    }

    private static String name(BlockState state) {
        return state.getBlock().getName().getString();
    }

    private static String name(ItemStack stack) {
        return (stack.getCount() > 1 ? stack.getCount() + " " : "") + stack.getHoverName().getString();
    }

    /** What grows: picking or felling it in her vale is noticed at once. */
    private static boolean living(BlockState state) {
        return state.is(BlockTags.FLOWERS) || state.is(BlockTags.LOGS) || state.is(BlockTags.SAPLINGS)
                || state.is(BlockTags.LEAVES) || state.is(BlockTags.CROPS);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void broke(BlockEvent.BreakEvent event) {
        if (event.isCanceled()) return;
        see(event.getPlayer(), event.getPos().getCenter(), "The player broke " + name(event.getState()),
                living(event.getState()) && Mistress.get(event.getPlayer().getServer()).wild());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void placed(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof Player p)) return;
        see(p, event.getPos().getCenter(), "The player placed " + name(event.getPlacedBlock()), false);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void killed(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getSource().getEntity() instanceof Player p)) return;
        LivingEntity victim = event.getEntity();
        if (victim instanceof ArmsMistress) return;
        // a monster killed is nothing to remark on; a beast, a pet or a named creature may be
        boolean notable = !(victim instanceof Enemy) && (victim instanceof Animal || victim.hasCustomName() || victim instanceof Player);
        see(p, victim.position(), "The player killed " + victim.getDisplayName().getString(), notable);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tossed(ItemTossEvent event) {
        if (event.isCanceled()) return;
        see(event.getPlayer(), event.getPlayer().position(), "The player dropped " + name(event.getEntity().getItem()) + " on the ground", false);
    }

    @SubscribeEvent
    public static void ate(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof Player p) || !event.getItem().isEdible()) return;
        see(p, p.position(), "The player ate " + event.getItem().getHoverName().getString(), false);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void slept(PlayerSleepInBedEvent event) {
        if (event.getResultStatus() != null) return; // refused
        see(event.getEntity(), event.getEntity().position(), "The player lay down in a bed to sleep", false);
    }

    @SubscribeEvent
    public static void woke(PlayerWakeUpEvent event) {
        see(event.getEntity(), event.getEntity().position(), "The player woke up", false);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void fished(ItemFishedEvent event) {
        if (event.isCanceled()) return;
        for (ItemStack catchItem : event.getDrops()) {
            see(event.getEntity(), event.getHookEntity().position(), "The player caught " + name(catchItem) + " fishing", false);
        }
    }

    /** Something loud near her, whoever did it: told to the one she is with. */
    static void heard(net.minecraft.world.level.Level level, Vec3 at, String what, boolean notable) {
        MinecraftServer server = level.getServer();
        if (server == null) return;
        Mistress m = Mistress.get(server);
        UUID id = m.wild() ? m.wildFor() : m.owner();
        ServerPlayer player = id == null ? null : server.getPlayerList().getPlayer(id);
        ArmsMistress her = player == null ? null : herFor(player);
        if (her == null || her.level() != level) return;
        long far = Math.round(her.position().distanceTo(at));
        if (far > 2 * SIGHT) return;
        Seen s = SEEN.computeIfAbsent(player.getUUID(), k -> new Seen());
        s.done.merge(what + " " + (far < 8 ? "right by you" : "about " + far + " blocks away"), 1, Integer::sum);
        s.notable |= notable;
    }

    @SubscribeEvent
    public static void exploded(net.minecraftforge.event.level.ExplosionEvent.Detonate event) {
        heard(event.getLevel(), event.getExplosion().getPosition(), "An explosion went off", true);
    }

    @SubscribeEvent
    public static void lightning(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof net.minecraft.world.entity.LightningBolt bolt && !event.getLevel().isClientSide())
            heard(event.getLevel(), bolt.position(), "Lightning struck", false);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        SEEN.clear();
        GAPS.clear();
    }

    // ------------------------------------------------------------------ how they carry themselves

    /** Once a second, the distance between her and the one she is with: it gives the approach or retreat. */
    @SubscribeEvent
    public static void tick(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        long now = server.overworld().getGameTime();
        if (now % 20 != 0) return;
        Mistress m = Mistress.get(server);
        UUID id = m.wild() ? m.wildFor() : m.owner();
        ServerPlayer player = id == null ? null : server.getPlayerList().getPlayer(id);
        if (player != null) {
            sample(player, herFor(player), now);
            FoeWatch.sampleAround(player, now);
        }
    }

    static void sample(ServerPlayer player, ArmsMistress her, long now) {
        if (her == null || her.level() != player.level()) return;
        Deque<long[]> gaps = GAPS.computeIfAbsent(player.getUUID(), k -> new ArrayDeque<>());
        gaps.addLast(new long[]{now, Math.round(player.distanceTo(her) * 10)});
        while (gaps.size() > 1 && now - gaps.peekFirst()[0] > TREND) gaps.removeFirst();
    }

    /** How the player carries themselves towards her, in words, or "" when she is not about. */
    public static String bearing(ServerPlayer player) {
        ArmsMistress her = herFor(player);
        if (her == null || her.level() != player.level()) return "";
        double gap = player.distanceTo(her);
        Deque<long[]> gaps = GAPS.get(player.getUUID());
        double before = gaps == null || gaps.isEmpty() ? gap : gaps.peekFirst()[1] / 10.0;
        Vec3 toHer = her.getEyePosition().subtract(player.getEyePosition()).normalize();
        double facing = player.getLookAngle().dot(toHer);
        List<String> moves = new ArrayList<>();
        if (player.isCrouching()) moves.add("crouching");
        if (player.isSprinting()) moves.add("running");
        if (player.isFallFlying()) moves.add("gliding");
        if (player.isPassenger() && player.getVehicle() != null) moves.add("riding " + player.getVehicle().getDisplayName().getString());
        if (player.isSwimming()) moves.add("swimming");
        if (player.isSleeping()) moves.add("asleep");
        return describe(gap, before, facing, moves);
    }

    /** The words for {@link #bearing}: how far, coming or going, where they look, and what they are doing. */
    static String describe(double gap, double before, double facing, List<String> moves) {
        StringBuilder s = new StringBuilder();
        s.append(gap < 2.5 ? "right beside you" : gap < 6 ? "close to you" : gap < 16 ? "a little way off" : "far from you");
        s.append(" (").append(Math.round(gap)).append(" blocks)");
        double change = gap - before;
        if (change < -2) s.append(", coming towards you");
        else if (change > 2) s.append(", moving away from you");
        if (facing > .97) s.append(", looking straight at you");
        else if (facing > .7) s.append(", facing you");
        else if (facing < -.5) s.append(", with their back to you");
        for (String m : moves) s.append(", ").append(m);
        return s.toString();
    }
}
