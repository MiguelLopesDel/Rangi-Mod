package io.github.miguellopesdel.rangi.arms;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.network.ArmLootPacket;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.lang.ref.WeakReference;
import java.util.*;

/** Death-driven loot couriers: no world scans and no combat arm is reassigned. */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class ArmLoot {
    public static final int MAX_FLIGHTS = 16;
    private static final int ADMISSIONS_PER_TICK = 32, CLAIM_TICKS = 600, FLIGHT_TICKS = 300;
    private static final String COURIER = "rangi:lootCourier", ORIGINAL_GRAVITY = "rangi:lootGravity";
    private static final String ORIGINAL_INVULNERABLE = "rangi:lootInvulnerable", QUEUED_AT = "rangi:lootQueuedAt";
    private static final String PROJECTILE_OWNER = "rangi:armLootOwner";
    private record Claim(UUID owner, long expires) { }
    private static final Map<LivingEntity, Claim> CLAIMS = new WeakHashMap<>();
    private static final Map<UUID, Batch> BATCHES = new HashMap<>();
    private static final ThreadLocal<UUID> ATTACKER = new ThreadLocal<>();
    private record ArmHit(ArmsWielder wielder, LivingEntity victim) { }
    private static final ThreadLocal<ArmHit> ARM_HIT = new ThreadLocal<>();
    private static long ticks;

    public static boolean struckBy(ArmsMistress mistress, LivingEntity victim) {
        ArmHit hit = ARM_HIT.get();
        return hit != null && hit.victim() == victim && hit.wielder().body() == mistress;
    }

    private static final class Batch {
        final ServerLevel level;
        final int ownerId;
        final UUID owner;
        final ArrayDeque<WeakReference<ItemEntity>> waiting = new ArrayDeque<>();
        final ArrayList<Flight> flights = new ArrayList<>(MAX_FLIGHTS);
        boolean dirty;
        Batch(ServerPlayer owner) { level = owner.serverLevel(); ownerId = owner.getId(); this.owner = owner.getUUID(); }
    }
    private static final class Flight {
        final ItemEntity item;
        final boolean gravity;
        int age;
        Flight(ItemEntity item, UUID owner) {
            this.item = item;
            gravity = item.getPersistentData().getBoolean(COURIER)
                    ? item.getPersistentData().getBoolean(ORIGINAL_GRAVITY) : item.isNoGravity();
            protect(item, owner, item.position());
            item.setNeverPickUp();
        }
        void release() {
            if (item.isRemoved()) return;
            restore(item, gravity);
        }
    }
    private ArmLoot() { }

    /** Mark before hurt: lethal damage creates drops synchronously inside the call. */
    public static boolean hurt(ServerPlayer player, LivingEntity victim, float damage) {
        return hurt(new PlayerWielder(player), victim, damage);
    }

    /** The same, struck by a wielder's arms: the claim (and so the loot) is their creditor's, if they have one. */
    public static boolean hurt(ArmsWielder wielder, LivingEntity victim, float damage) {
        damage = wielder.temper(victim, damage);
        if (damage <= 0) return false;
        long now = wielder.level().getGameTime();
        ArmToll.observe(victim, victim.getHealth(), now);
        ArmToll.Finish finish = wielder instanceof MistressWielder ? ArmToll.finish(victim, victim.getHealth(), now) : ArmToll.Finish.NONE;
        if (finish != ArmToll.Finish.NONE) {
            // (it will not stay hurt: she says what she thinks of that, and takes that share of its life at once)
            if (ArmToll.taunts(victim)) ((MistressWielder) wielder).mistress().taunt(finish == ArmToll.Finish.END);
            damage = finish.share * victim.getMaxHealth();
        }
        float before = victim.getHealth() + victim.getAbsorptionAmount();
        damage = ArmToll.dealt(victim, damage, victim.getHealth());
        UUID owner = wielder.creditor().map(Entity::getUUID).orElse(null);
        Claim previous = owner == null ? null : CLAIMS.put(victim, new Claim(owner, ticks + CLAIM_TICKS));
        UUID outer = ATTACKER.get();
        if (owner != null) ATTACKER.set(owner);
        ArmHit previousHit = ARM_HIT.get();
        ARM_HIT.set(new ArmHit(wielder, victim));
        boolean accepted = false;
        try {
            // (what turns ordinary blows aside, by its kind, is reached by the arms' blow that nothing turns aside)
            net.minecraft.world.damagesource.DamageSource source;
            if (ArmTargets.breaksThrough(victim) || ArmToll.refusesCredit(victim)) {
                ArmTargets.credit(wielder, victim);
                source = ArmTargets.blow(wielder.level());
                accepted = victim.hurt(source, damage);
                // (marked only for an ordinary blow it once turned aside, it may turn the arms' own aside for good and
                // take ordinary ones after all: then the ordinary blow, and the mark forgotten)
                if (!accepted && victim.isAlive() && !ArmTargets.breaksThrough(victim)) {
                    source = wielder.attack();
                    accepted = victim.hurt(source, damage);
                    if (accepted) ArmToll.forgiveCredit(victim);
                }
            } else {
                source = wielder.attack();
                // (open to harm now: the game's own short window after a blow is not a refusal)
                boolean open = victim.invulnerableTime <= 10;
                accepted = victim.hurt(source, damage);
                if (!accepted && open && victim.isAlive())
                    ArmToll.refusedCredit(victim);
            }
            ArmToll.record(victim, ArmToll.learn(victim, damage, before, accepted), now);
            if (wielder instanceof MistressWielder) ArmToll.struck(victim, accepted, now);
            // (the end, and it lives on: it will not let its life go down at all, so it is ended outright)
            if (finish == ArmToll.Finish.END && accepted && victim.isAlive()) {
                if (io.github.miguellopesdel.rangi.entity.AbsoluteKill.end(victim, source)) accepted = true;
                else ArmToll.unending(victim);
            }
            return accepted;
        }
        finally {
            if (previousHit == null) ARM_HIT.remove(); else ARM_HIT.set(previousHit);
            if (outer == null) ATTACKER.remove(); else ATTACKER.set(outer);
            if (owner != null && !accepted && victim.isAlive()) {
                if (previous == null) CLAIMS.remove(victim); else CLAIMS.put(victim, previous);
            }
        }
    }

    public static void markProjectile(Entity projectile, UUID owner) {
        projectile.getPersistentData().putUUID(PROJECTILE_OWNER, owner);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void damage(LivingDamageEvent event) {
        if (event.getEntity().level().isClientSide() || event.getAmount() <= 0) return;
        Entity direct = event.getSource().getDirectEntity();
        UUID owner = direct != null && direct.getPersistentData().hasUUID(PROJECTILE_OWNER)
                ? direct.getPersistentData().getUUID(PROJECTILE_OWNER) : ATTACKER.get();
        Entity attacker = event.getSource().getEntity();
        if (owner != null && (direct != null && direct.getPersistentData().hasUUID(PROJECTILE_OWNER)
                || attacker != null && owner.equals(attacker.getUUID()))) {
            CLAIMS.put(event.getEntity(), new Claim(owner, ticks + CLAIM_TICKS));
        } else if (attacker instanceof LivingEntity) {
            // A later ordinary attack owns the kill; environmental damage may finish a hand's throw.
            CLAIMS.remove(event.getEntity());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void drops(LivingDropsEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel level)) return;
        Claim claim = CLAIMS.remove(event.getEntity());
        if (claim == null || claim.expires < ticks || event.getDrops().isEmpty()
                || event.getEntity() instanceof net.minecraft.world.entity.player.Player) return;
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(claim.owner);
        if (owner == null || !owner.isAlive() || owner.serverLevel() != level) return;
        Batch batch = BATCHES.computeIfAbsent(claim.owner, id -> new Batch(owner));
        for (ItemEntity item : event.getDrops()) {
            // Weak queued references neither retain unloaded items nor change other mods' drop spawning.
            if (!item.getItem().isEmpty()) {
                // Pending drops may merge with this owner's shipments, never with unrelated floor loot.
                protect(item, claim.owner, rescueOrigin(item.position(), owner.position(), level.getMinBuildHeight()));
                batch.waiting.addLast(new WeakReference<>(item));
            }
        }
    }

    /** Whether an item is already on its way to someone. */
    public static boolean carried(ItemEntity item) {
        return item.getPersistentData().getBoolean(COURIER);
    }

    /** Any item a hand has got for its owner (a mined ore's drop, say), sent to them the way loot is. */
    public static void deliver(ServerPlayer owner, ItemEntity item) {
        if (item.getItem().isEmpty() || !(item.level() instanceof ServerLevel level) || owner.serverLevel() != level) return;
        Batch batch = BATCHES.computeIfAbsent(owner.getUUID(), id -> new Batch(owner));
        protect(item, owner.getUUID(), rescueOrigin(item.position(), owner.position(), level.getMinBuildHeight()));
        batch.waiting.addLast(new WeakReference<>(item));
    }

    /** Save recovery: an interrupted courier must never leave an unpickable item after a reload. */
    @SubscribeEvent
    public static void joined(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !event.loadedFromDisk() || !(event.getEntity() instanceof ItemEntity item)) return;
        if (item.getPersistentData().getBoolean(COURIER)) {
            restore(item, item.getPersistentData().getBoolean(ORIGINAL_GRAVITY));
        }
    }

    /** Protect before spawning, not when a flight slot becomes available. */
    private static void protect(ItemEntity item, UUID owner, Vec3 position) {
        var data = item.getPersistentData();
        if (!data.getBoolean(COURIER)) {
            data.putBoolean(ORIGINAL_GRAVITY, item.isNoGravity());
            data.putLong(QUEUED_AT, ticks);
        }
        if (!data.contains(ORIGINAL_INVULNERABLE)) data.putBoolean(ORIGINAL_INVULNERABLE, item.isInvulnerable());
        data.putBoolean(COURIER, true);
        item.setNoGravity(true); item.setInvulnerable(true); item.setTarget(owner); item.setNeverPickUp();
        item.setDeltaMovement(Vec3.ZERO); item.fallDistance = 0;
        item.setPos(position);
    }

    static Vec3 rescueOrigin(Vec3 drop, Vec3 owner, int minBuildHeight) {
        double safeY = Math.max(minBuildHeight + 2, owner.y - 64);
        return drop.y < safeY ? new Vec3(drop.x, safeY, drop.z) : drop;
    }

    static Vec3 deliveryTarget(Vec3 owner, int minBuildHeight) {
        return new Vec3(owner.x, Math.max(minBuildHeight + 2, owner.y + 1.0), owner.z);
    }

    private static void restore(ItemEntity item, boolean noGravity) {
        item.setNoGravity(noGravity); item.setDefaultPickUpDelay(); item.setTarget(null);
        if (item.getPersistentData().contains(ORIGINAL_INVULNERABLE)) {
            item.setInvulnerable(item.getPersistentData().getBoolean(ORIGINAL_INVULNERABLE));
        }
        item.getPersistentData().remove(COURIER); item.getPersistentData().remove(ORIGINAL_GRAVITY);
        item.getPersistentData().remove(ORIGINAL_INVULNERABLE); item.getPersistentData().remove(QUEUED_AT);
    }
    private static void releaseWaiting(Batch batch) {
        while (!batch.waiting.isEmpty()) {
            ItemEntity item = batch.waiting.removeFirst().get();
            if (item != null && !item.isRemoved()) restore(item, item.getPersistentData().getBoolean(ORIGINAL_GRAVITY));
        }
    }

    static int mergeStacks(ItemStack from, ItemStack into) {
        if (from.isEmpty() || into.isEmpty() || (!ItemStack.isSameItemSameTags(from, into) || !from.areCapsCompatible(into))) return 0;
        int moved = Math.min(from.getCount(), Math.max(0, into.getMaxStackSize() - into.getCount()));
        from.shrink(moved); into.grow(moved); return moved;
    }

    private static void mergeIntoFlights(ItemEntity item, Batch batch) {
        for (Flight flight : batch.flights) {
            ItemStack carried = flight.item.getItem(), offered = item.getItem();
            if (flight.item.isRemoved() || carried.getCount() >= carried.getMaxStackSize()
                    || !ItemStack.isSameItemSameTags(offered, carried) || !offered.areCapsCompatible(carried)) continue;
            ItemStack from = offered.copy(), into = carried.copy();
            if (mergeStacks(from, into) == 0) continue;
            flight.item.setItem(into);
            if (from.isEmpty()) { item.discard(); return; }
            item.setItem(from);
        }
    }

    private static double horizontalDistanceSqr(Vec3 from, Vec3 to) {
        double dx = from.x - to.x, dz = from.z - to.z;
        return dx * dx + dz * dz;
    }

    static Vec3 nextPosition(Vec3 from, Vec3 target) {
        Vec3 delta = target.subtract(from);
        double distance = delta.length();
        if (distance < 1e-8) return target;
        double speed = Math.min(1.1, .25 + distance * .08);
        return distance <= speed ? target : from.add(delta.scale(speed / distance));
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ticks++;
        ExperienceClusters.tick(event.getServer());
        if (ticks % 40 == 0 && !CLAIMS.isEmpty()) CLAIMS.values().removeIf(c -> c.expires < ticks);
        if (BATCHES.isEmpty()) return;
        // Pickup hooks may synchronously cause more deaths; snapshot only the small owner list.
        for (var entry : new ArrayList<>(BATCHES.entrySet())) {
            Batch batch = entry.getValue();
            ServerPlayer owner = event.getServer().getPlayerList().getPlayer(entry.getKey());
            if (owner == null || !owner.isAlive() || owner.serverLevel() != batch.level) {
                for (Flight flight : batch.flights) flight.release();
                releaseWaiting(batch);
                broadcast(batch, true); BATCHES.remove(entry.getKey(), batch); continue;
            }
            Vec3 target = deliveryTarget(owner.position(), batch.level.getMinBuildHeight());
            var flights = batch.flights.iterator();
            while (flights.hasNext()) {
                Flight flight = flights.next(); ItemEntity item = flight.item;
                if (item.isRemoved() || !item.isAddedToWorld() || ++flight.age > FLIGHT_TICKS
                        || item.level() != batch.level || horizontalDistanceSqr(item.position(), owner.position()) > 256 * 256) {
                    flight.release(); flights.remove(); batch.dirty = true; continue;
                }
                if (!ArmLootMotion.travelling(flight.age)) {
                    item.setDeltaMovement(Vec3.ZERO);
                    continue;
                }
                // Moving the existing entity avoids terrain collisions and creates no new item stacks.
                Vec3 next = nextPosition(item.position(), target);
                // Chunk availability is horizontal; item flight may be above the build ceiling.
                if (batch.level.getChunkSource().getChunkNow(net.minecraft.util.Mth.floor(next.x) >> 4,
                        net.minecraft.util.Mth.floor(next.z) >> 4) == null) {
                    flight.release(); flights.remove(); batch.dirty = true; continue;
                }
                item.setPos(next); item.setDeltaMovement(Vec3.ZERO); item.fallDistance = 0;
                if (ArmLootMotion.deliverable(flight.age) && next.distanceToSqr(target) < .7 * .7) {
                    item.setNoPickUpDelay(); item.playerTouch(owner);
                    flight.release(); flights.remove(); batch.dirty = true;
                    if (!item.isRemoved()) batch.level.getChunkSource().broadcast(item, new ClientboundTeleportEntityPacket(item));
                }
            }
            int admitted = 0;
            while (batch.flights.size() < MAX_FLIGHTS && !batch.waiting.isEmpty() && admitted++ < ADMISSIONS_PER_TICK) {
                WeakReference<ItemEntity> reference = batch.waiting.removeFirst();
                ItemEntity item = reference.get();
                if (item == null || item.isRemoved()) continue;
                if (item.level() != batch.level) {
                    restore(item, item.getPersistentData().getBoolean(ORIGINAL_GRAVITY)); continue;
                }
                if (!item.isAddedToWorld()) {
                    if (ticks - item.getPersistentData().getLong(QUEUED_AT) <= 10) batch.waiting.addLast(reference);
                    else restore(item, item.getPersistentData().getBoolean(ORIGINAL_GRAVITY));
                    continue;
                }
                mergeIntoFlights(item, batch);
                if (!item.isRemoved()) { batch.flights.add(new Flight(item, owner.getUUID())); batch.dirty = true; }
            }
            if (batch.dirty || ticks % 4 == 0) { broadcast(batch, false); batch.dirty = false; }
            if (batch.flights.isEmpty() && batch.waiting.isEmpty()) BATCHES.remove(entry.getKey(), batch);
        }
    }

    private static ArmLootPacket packet(Batch batch, boolean gone) {
        int n = gone ? 0 : batch.flights.size();
        int[] ids = new int[n]; double[] xyz = new double[n * 3];
        for (int i=0;i<n;i++) {
            ItemEntity item = batch.flights.get(i).item; ids[i] = item.getId();
            xyz[i*3] = item.getX(); xyz[i*3+1] = item.getY(); xyz[i*3+2] = item.getZ();
        }
        return new ArmLootPacket(batch.ownerId, ids, xyz);
    }
    private static void broadcast(Batch batch, boolean gone) {
        ServerPlayer owner = batch.level.getServer().getPlayerList().getPlayer(batch.owner);
        if (owner != null && owner.serverLevel() == batch.level) {
            RangiNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> owner), packet(batch, gone));
        } else if (gone) {
            RangiNetwork.CHANNEL.send(PacketDistributor.DIMENSION.with(batch.level::dimension), packet(batch, true));
        }
    }
    @SubscribeEvent
    public static void tracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer owner) {
            Batch batch = BATCHES.get(owner.getUUID());
            if (batch != null) RangiNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), packet(batch, false));
        }
    }
    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        for (Batch batch : BATCHES.values()) {
            for (Flight flight : batch.flights) flight.release();
            releaseWaiting(batch);
        }
        BATCHES.clear(); CLAIMS.clear(); ATTACKER.remove(); ticks = 0;
    }
}
