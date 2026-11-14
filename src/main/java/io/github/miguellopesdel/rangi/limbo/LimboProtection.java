package io.github.miguellopesdel.rangi.limbo;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.PistonEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.Deque;

/** Authoritative region policy shared by events, vanilla writes and direct chunk writes. */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class LimboProtection {
    private static final ThreadLocal<Deque<Entity>> ACTORS = ThreadLocal.withInitial(ArrayDeque::new);
    private static final ThreadLocal<Integer> INTERNAL = ThreadLocal.withInitial(() -> 0);
    private LimboProtection() { }
    public static void push(Entity entity) { ACTORS.get().push(entity); }
    public static void pop() { if (!ACTORS.get().isEmpty()) ACTORS.get().pop(); }
    public static Entity actor() { return ACTORS.get().peek(); }
    /**
     * A tick begins: no one is acting yet. Every push is undone in the same call, but a call that throws (another
     * mod's item or block failing) skips its undoing, and its player would be taken as the one behind every write
     * after it; whatever is left over is dropped here.
     */
    @SubscribeEvent
    public static void tickBegins(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
        if (event.phase == net.minecraftforge.event.TickEvent.Phase.START) {
            ACTORS.get().clear();
            INTERNAL.set(0);
        }
    }
    public static void internal(Runnable action) {
        INTERNAL.set(INTERNAL.get() + 1);
        try { action.run(); } finally { INTERNAL.set(INTERNAL.get() - 1); }
    }
    public static boolean allowed(Level level, BlockPos pos, Entity actor) {
        if (level.isClientSide || !Limbo.isLimbo(level) || INTERNAL.get() > 0) return true;
        if (LimboBlueprints.locked(pos)) return false;
        LimboRealmData data = LimboRealmData.current();
        if (data == null) return true;
        return permits(data, pos, actor == null ? null : actor.getUUID(), actor instanceof Player);
    }
    static boolean permits(LimboRealmData data, BlockPos pos, java.util.UUID actor, boolean player) {
        for (LimboRealmData.Region region : data.regions) {
            if (!region.contains(pos)) continue;
            if (player) {
                if (!data.isOwner(actor) && !region.visitors()) return false;
            } else if (!region.entities()) return false;
        }
        return true;
    }
    public static boolean allowWrite(Level level, BlockPos pos, BlockState before, BlockState after) {
        // inside a closed dome of arms nothing changes but by its owner (blasts, beams, other hands)
        if (before.getBlock() != after.getBlock() && io.github.miguellopesdel.rangi.arms.Legion.sealed(level, pos, actor())) return false;
        if (level.isClientSide || !Limbo.isLimbo(level) || INTERNAL.get() > 0) return true;
        if (LimboBlueprints.locked(pos)) return false;
        Entity actor = actor();
        // Redstone and ordinary machine state updates remain operational; structural mutations
        // without a player (fluids, fire, terrain damage) use the non-player permission.
        if (actor == null && before.getBlock() == after.getBlock()) return true;
        return allowed(level, pos, actor);
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void breaking(BlockEvent.BreakEvent e) {
        if (e.getLevel() instanceof ServerLevel l && !allowed(l, e.getPos(), e.getPlayer())) e.setCanceled(true);
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void placing(BlockEvent.EntityPlaceEvent e) {
        if (e.getLevel() instanceof ServerLevel l) {
            boolean denied = !allowed(l, e.getPos(), e.getEntity());
            if (e instanceof BlockEvent.EntityMultiPlaceEvent multi)
                denied |= multi.getReplacedBlockSnapshots().stream().anyMatch(s -> !allowed(l, s.getPos(), e.getEntity()));
            if (denied) e.setCanceled(true);
        }
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent.RightClickBlock e) {
        if (e.getLevel().isClientSide || !Limbo.isLimbo(e.getLevel())) return;
        if (!allowed(e.getLevel(), e.getPos(), e.getEntity())
                || (e.getFace() != null && !allowed(e.getLevel(), e.getPos().relative(e.getFace()), e.getEntity()))) e.setCanceled(true);
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void explosion(ExplosionEvent.Detonate e) {
        if (!Limbo.isLimbo(e.getLevel())) return;
        // Explosions are always entity/environment damage, even when ignited by the owner.
        e.getAffectedBlocks().removeIf(p -> !allowed(e.getLevel(), p, null));
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void piston(PistonEvent.Pre e) {
        if (!(e.getLevel() instanceof ServerLevel l) || !Limbo.isLimbo(l)) return;
        var resolver = e.getStructureHelper();
        if (!allowed(l, e.getPos(), null) || !allowed(l, e.getFaceOffsetPos(), null)) { e.setCanceled(true); return; }
        if (resolver != null && resolver.resolve()) {
            var move = e.getPistonMoveType().isExtend ? e.getDirection() : e.getDirection().getOpposite();
            if (resolver.getToPush().stream().anyMatch(p -> !allowed(l, p, null) || !allowed(l, p.relative(move), null))
                    || resolver.getToDestroy().stream().anyMatch(p -> !allowed(l, p, null))) e.setCanceled(true);
        }
    }
}
