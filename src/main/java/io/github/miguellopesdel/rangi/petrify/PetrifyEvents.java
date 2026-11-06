package io.github.miguellopesdel.rangi.petrify;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.WeakHashMap;

/** What stone does to a body, and the stealing of a petrified player's inventory. */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class PetrifyEvents {

    private PetrifyEvents() {
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            Petrify.tick(event.getServer());
            io.github.miguellopesdel.rangi.pocket.Pocket.tick(event.getServer());
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) {
            return;
        }
        Petrify.tickShooter(player);
        Petrify.tickSkin(player);
        // A helpless player's own client no longer moves it (see PlayerTravelMixin), so whatever
        // the server does to it (carried, pulled, sent through a passage) stays in sync; holding
        // it in place here by teleporting it back every tick fought those moves and split the two.
        if (Petrify.isHelpless(player)) {
            player.fallDistance = 0.0F;
            if (player.isUsingItem()) {
                player.stopUsingItem();
            }
        }
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof LivingEntity living) {
            Petrify.loaded(living);
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer) {
            Petrify.startTracking(viewer, event.getTarget());
            if (event.getTarget() instanceof ServerPlayer target) {
                io.github.miguellopesdel.rangi.pocket.Pocket.startTracking(viewer, target);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Petrify.forget(player);
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!event.getEntity().level().isClientSide() && Petrify.of(event.getEntity()) != null) {
            Petrify.clear(event.getEntity());
        }
    }

    /** Stone does not heal; partly stone heals only its living part. */
    @SubscribeEvent
    public static void onHeal(LivingHealEvent event) {
        LivingEntity e = event.getEntity();
        if (e.level().isClientSide()) {
            return;
        }
        Petrification p = Petrify.of(e);
        if (p == null) {
            return;
        }
        if (p.full(e)) {
            event.setCanceled(true);
        } else {
            event.setAmount(event.getAmount() * (1.0F - p.coverage(e)));
        }
    }

    /** A statue is not to be harmed (only restoring it gives it back to flesh). */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGH)
    public static void onStatueHit(LivingAttackEvent event) {
        if (!event.getEntity().level().isClientSide() && Petrify.isStatue(event.getEntity()) && Petrify.isFull(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** The touch variant: a blow that lands turns to stone where it lands. */
    @SubscribeEvent
    public static void onTouchBlow(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (event.getSource().getDirectEntity() instanceof ServerPlayer attacker && attacker == event.getSource().getEntity()
                && event.getEntity() != attacker && Petrify.touching(attacker)) {
            Petrify.touchBlow(attacker, event.getEntity());
        }
    }

    /** A stone arm cannot strike, shoot or cast: nothing it does reaches anyone. */
    @SubscribeEvent
    public static void onAttack(LivingAttackEvent event) {
        Entity source = event.getSource().getEntity();
        if (source instanceof LivingEntity attacker && !attacker.level().isClientSide() && Petrify.armBlocked(attacker, true)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlayerAttack(AttackEntityEvent event) {
        if (Petrify.armBlocked(event.getEntity(), true)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent event) {
        Player player = event.getEntity();
        if (player.level().isClientSide() || !event.isCancelable()) {
            return;
        }
        // Stealing from a statue is the one thing a living hand may do to it.
        if (event instanceof PlayerInteractEvent.EntityInteract interact && interact.getTarget() instanceof ServerPlayer victim
                && interact.getHand() == InteractionHand.MAIN_HAND && player instanceof ServerPlayer thief
                && !Petrify.armBlocked(thief, true) && Petrify.isFull(victim)) {
            openStatue(thief, victim);
            event.setCanceled(true);
            return;
        }
        if (Petrify.armBlocked(player, event.getHand() == InteractionHand.MAIN_HAND)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (Petrify.armBlocked(event.getPlayer(), true)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof LivingEntity living && !living.level().isClientSide() && Petrify.isHelpless(living)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onToss(ItemTossEvent event) {
        if (Petrify.isHelpless(event.getPlayer())) {
            // The item goes back: a statue cannot let go of anything.
            event.getPlayer().getInventory().add(event.getEntity().getItem());
            event.setCanceled(true);
        }
    }

    private static void openStatue(ServerPlayer thief, ServerPlayer victim) {
        thief.openMenu(new SimpleMenuProvider((id, inventory, p) -> new ChestMenu(MenuType.GENERIC_9x5, id, inventory,
                new StatueInventory(victim, thief), 5),
                Component.translatable("rangi.container.statue", victim.getDisplayName())));
    }
}
