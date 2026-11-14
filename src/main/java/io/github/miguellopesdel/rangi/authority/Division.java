package io.github.miguellopesdel.rangi.authority;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.ability.Targeting;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Authority of Division: a target split into independent parts without being destroyed. Parts
 * stay bound to the original and come back together when the effect ends.
 * <ul>
 *   <li>a creature: its head and limbs separate at their joints (drawn on the client); it
 *       lives on but cannot act while divided;</li>
 *   <li>a construction: hundreds of its blocks float apart, then return to their places;</li>
 *   <li>a projectile in flight: it breaks into a fan of fragments;</li>
 *   <li>(armour mode) an enemy and its armour: the pieces orbit it, untouchable, then go back on.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Division {
    public static final int BODY = 0, ARMOR = 1, STRUCTURE = 2, PROJECTILE = 3, MODES = 4;
    public static final int TICKS = 15 * 20;
    private static final int MAX_BLOCKS = 400, RADIUS = 24, RETURN_TICKS = 40;
    private static final double RANGE = 64.0;

    /** Divided creatures: until when (server). Client side: ids (synced). */
    public static final Set<Integer> CLIENT = ConcurrentHashMap.newKeySet();

    /** An enemy's armour taken off it: the floating items and where they go back. */
    private record Armor(UUID wearer, long until, List<UUID> items, List<EquipmentSlot> slots, boolean protection,
                         net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> where) {
    }

    private static final UUID ARMOR_SEAL = UUID.fromString("f848dfb6-e7c2-4fd1-b927-478d6083abda");
    private static final UUID TOUGHNESS_SEAL = UUID.fromString("d2ed90de-319c-491b-b4ef-0c67fed0343b");
    private static final List<Armor> ARMORS = new CopyOnWriteArrayList<>();

    /** A construction come apart: each block, where it belongs and its floating stand-in. */
    private static final class Structure {
        final List<BlockPos> homes = new ArrayList<>();
        final List<BlockState> states = new ArrayList<>();
        final List<FallingBlockEntity> pieces = new ArrayList<>();
        final List<Vec3> drift = new ArrayList<>();
        final net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension;
        long until;
        int returning = -1;
        UUID owner;

        Structure(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension, long until) {
            this.dimension = dimension;
            this.until = until;
        }
    }

    private record Selection(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension, BlockPos first) { }
    private static final Map<UUID, Selection> SELECTIONS = new ConcurrentHashMap<>();

    private static final List<Structure> STRUCTURES = new CopyOnWriteArrayList<>();

    private Division() {
    }

    public static boolean divided(LivingEntity e) {
        return BodyDivision.active(e);
    }

    public static void cycleMode(ServerPlayer player) {
        int mode = (RangiPowers.mode(player, RangiAbility.DIVISION) + 1) % MODES;
        RangiPowers.setMode(player, RangiAbility.DIVISION, mode);
        player.displayClientMessage(Component.translatable("rangi.message.division_mode",
                Component.translatable("rangi.division." + mode)).withStyle(ChatFormatting.AQUA), true);
    }

    /** V: divide what is under the crosshair (a projectile, a creature, or a construction). */
    public static void use(ServerPlayer player) {
        if (!BodyDivision.canAct(player)) return;
        ServerLevel level = player.serverLevel();
        int mode = Math.floorMod(RangiPowers.mode(player, RangiAbility.DIVISION), MODES);
        if (mode == PROJECTILE) {
            Projectile shot = projectile(player);
            if (shot != null) redirect(player, shot, false); else noTarget(player);
            return;
        }
        if (mode == STRUCTURE) {
            BlockHitResult hit = Targeting.block(player, RANGE);
            if (hit != null) selectStructure(player, hit); else noTarget(player);
            return;
        }
        LivingEntity target = Targeting.creature(player, RANGE);
        if (target == null) { noTarget(player); return; }
        if (mode == ARMOR) strip(level, target, TICKS, player.isShiftKeyDown());
        else if (divided(target)) BodyDivision.reunite(player, target);
        else if (!BodyDivision.cast(player, target, TICKS)) {
            player.displayClientMessage(Component.translatable("rangi.message.division_body_condition").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        level.playSound(null, target.getX(), target.getY(), target.getZ(), SoundEvents.CHAIN_BREAK, SoundSource.PLAYERS, 1.0F, 0.6F);
    }

    private static void noTarget(ServerPlayer player) {
        player.displayClientMessage(Component.translatable("rangi.message.no_target").withStyle(ChatFormatting.GRAY), true);
    }

    /** R reunites a division, or redirects a projectile offensively. */
    public static void secondary(ServerPlayer player) {
        if (!BodyDivision.canAct(player)) return;
        int mode = Math.floorMod(RangiPowers.mode(player, RangiAbility.DIVISION), MODES);
        if (mode == PROJECTILE) {
            Projectile shot = projectile(player);
            if (shot == null) noTarget(player); else redirect(player, shot, true);
            return;
        }
        if (mode == STRUCTURE) {
            SELECTIONS.remove(player.getUUID());
            for (int i = STRUCTURES.size() - 1; i >= 0; i--) {
                Structure s = STRUCTURES.get(i);
                if (!player.getUUID().equals(s.owner) || !s.dimension.equals(player.level().dimension()) || s.returning >= 0) continue;
                if (player.isShiftKeyDown()) {
                    s.until = Long.MAX_VALUE;
                    player.displayClientMessage(Component.translatable("rangi.message.division_held").withStyle(ChatFormatting.AQUA), true);
                } else s.returning = 0;
                return;
            }
            return;
        }
        LivingEntity target = Targeting.creature(player, RANGE);
        if (target == null) { noTarget(player); return; }
        if (mode == BODY) BodyDivision.reunite(player, target);
        else for (Armor armor : List.copyOf(ARMORS)) if (armor.wearer().equals(target.getUUID())) reunite(player.serverLevel(), armor);
    }

    // ------------------------------------------------------------------ projectiles

    /** The projectile flying nearest to the crosshair ray (within a block and a half of it). */
    private static Projectile projectile(ServerPlayer player) {
        Vec3 from = player.getEyePosition(), dir = player.getLookAngle();
        Projectile best = null;
        double bestScore = 1.5 * 1.5;
        AABB area = new AABB(from, from.add(dir.scale(RANGE))).inflate(2);
        for (Projectile p : player.level().getEntitiesOfClass(Projectile.class, area, p -> p.isAlive() && p.getDeltaMovement().lengthSqr() > 0.01)) {
            Vec3 rel = p.position().subtract(from);
            double along = rel.dot(dir);
            if (along < 0) {
                continue;
            }
            double off = rel.subtract(dir.scale(along)).lengthSqr();
            if (off < bestScore) {
                bestScore = off;
                best = p;
            }
        }
        return best;
    }

    /** Defense pushes the shot away; offense redirects it along the caster's sightline. */
    public static void redirect(ServerPlayer player, Projectile shot, boolean offensive) {
        Vec3 direction;
        if (offensive) {
            direction = Targeting.point(player, RANGE).subtract(shot.position());
            if (direction.lengthSqr() < 0.01) direction = player.getLookAngle();
        }
        else {
            direction = shot.position().subtract(player.getEyePosition());
            if (direction.lengthSqr() < 0.01) direction = player.getLookAngle();
        }
        direction = direction.normalize();
        double speed = Math.max(0.5, shot.getDeltaMovement().length());
        shot.setDeltaMovement(direction.scale(speed));
        shot.hasImpulse = true;
        shot.hurtMarked = true;
        if (offensive) shot.setOwner(player);
        fragment(player.serverLevel(), shot, offensive ? 0.035 : 0.65, offensive ? player : null);
    }

    public static void fragment(ServerLevel level, Projectile shot) { fragment(level, shot, 0.22, null); }

    /** Only arrows are cloned: throwable items and explosive payloads must never be multiplied. */
    private static void fragment(ServerLevel level, Projectile shot, double spread, ServerPlayer owner) {
        if (shot.getPersistentData().getBoolean("rangi:division_fragment")) return;
        shot.getPersistentData().putBoolean("rangi:division_fragment", true);
        if (shot.getType() != net.minecraft.world.entity.EntityType.ARROW && shot.getType() != net.minecraft.world.entity.EntityType.SPECTRAL_ARROW) {
            level.playSound(null, shot.getX(), shot.getY(), shot.getZ(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.8F, 1.6F);
            return;
        }
        var tag = shot.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        var type = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(shot.getType());
        if (type == null) return;
        tag.putString("id", type.toString());
        Vec3 v = shot.getDeltaMovement();
        double speed = v.length();
        Vec3 axis = v.normalize();
        Vec3 side = axis.cross(new Vec3(0, 1, 0));
        if (side.lengthSqr() < 1e-4) side = new Vec3(1, 0, 0);
        side = side.normalize();
        Vec3 up = side.cross(axis).normalize();
        for (int i = 0; i < 6; i++) {
            double a = Math.PI * 2 * i / 6;
            Vec3 dir = axis.add(side.scale(Math.cos(a) * spread)).add(up.scale(Math.sin(a) * spread)).normalize();
            tag.putUUID("UUID", UUID.randomUUID());
            Entity copy = net.minecraft.world.entity.EntityType.loadEntityRecursive(tag, level, e -> e);
            if (!(copy instanceof AbstractArrow arrow)) continue;
            arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
            // These are transient fragments, never additional recoverable ammunition.
            arrow.getPersistentData().putLong("rangi:division_fragment_until", level.getGameTime() + 100);
            arrow.setDeltaMovement(dir.scale(speed));
            if (owner != null) arrow.setOwner(owner);
            level.addFreshEntity(arrow);
        }
        level.playSound(null, shot.getX(), shot.getY(), shot.getZ(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.8F, 1.6F);
    }

    // ------------------------------------------------------------------ bodies

    public static void split(LivingEntity target, int ticks) { BodyDivision.split(null, target, ticks); }
    public static void join(LivingEntity target) { BodyDivision.clear(target); }

    // ------------------------------------------------------------------ armour

    public static void strip(ServerLevel level, LivingEntity target, int ticks) { strip(level, target, ticks, false); }

    public static void strip(ServerLevel level, LivingEntity target, int ticks, boolean hands) {
        List<UUID> items = new ArrayList<>();
        List<EquipmentSlot> slots = new ArrayList<>();
        for (EquipmentSlot slot : hands ? new EquipmentSlot[]{EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND}
                : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack worn = target.getItemBySlot(slot);
            if (worn.isEmpty()) {
                continue;
            }
            ItemEntity item = new ItemEntity(level, target.getX(), target.getY() + 1, target.getZ(), worn.copy());
            item.setNoGravity(true);
            item.setNeverPickUp();
            item.setUnlimitedLifetime();
            item.setInvulnerable(true);
            if (!level.addFreshEntity(item)) continue;
            target.stopUsingItem();
            target.setItemSlot(slot, ItemStack.EMPTY);
            items.add(item.getUUID());
            slots.add(slot);
        }
        boolean protection = false;
        if (!hands) {
            protection = sealProtection(target, net.minecraft.world.entity.ai.attributes.Attributes.ARMOR, ARMOR_SEAL);
            protection |= sealProtection(target, net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS, TOUGHNESS_SEAL);
        }
        if (!items.isEmpty() || protection) {
            ARMORS.add(new Armor(target.getUUID(), level.getGameTime() + ticks, items, slots, protection, level.dimension()));
        }
    }

    private static boolean sealProtection(LivingEntity target, net.minecraft.world.entity.ai.attributes.Attribute attribute, UUID id) {
        var instance = target.getAttribute(attribute);
        if (instance == null || instance.getModifier(id) != null || instance.getValue() <= 0) return false;
        instance.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(id, "Division protection seal", -1,
                net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.MULTIPLY_TOTAL));
        return true;
    }

    /**
     * The armour flies back onto its wearer (or, if it is gone, simply falls as items). Its pieces are looked for in
     * the world they were struck off in, the wearer wherever they are now (gone through a portal meanwhile, say).
     */
    private static void reunite(ServerLevel level, Armor a) {
        ARMORS.remove(a);
        ServerLevel home = level.getServer().getLevel(a.where());
        if (home != null) level = home;
        Entity wearer = level.getEntity(a.wearer());
        if (wearer == null) wearer = level.getServer().getPlayerList().getPlayer(a.wearer());
        if (a.protection() && wearer instanceof LivingEntity living) {
            var armor = living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR);
            var toughness = living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS);
            if (armor != null) armor.removeModifier(ARMOR_SEAL);
            if (toughness != null) toughness.removeModifier(TOUGHNESS_SEAL);
        }
        for (int i = 0; i < a.items().size(); i++) {
            if (!(level.getEntity(a.items().get(i)) instanceof ItemEntity item)) {
                continue;
            }
            if (wearer instanceof LivingEntity living && living.isAlive() && living.getItemBySlot(a.slots().get(i)).isEmpty()) {
                living.setItemSlot(a.slots().get(i), item.getItem().copy());
                item.discard();
            } else {
                release(item);
            }
        }
    }

    private static void release(ItemEntity item) {
        item.setNoGravity(false);
        item.setPickUpDelay(10);
        item.setInvulnerable(false);
    }

    // ------------------------------------------------------------------ constructions

    /** Connected construction blocks from the touched one (natural terrain is left out). */
    private static List<BlockPos> construction(ServerLevel level, BlockPos start) {
        List<BlockPos> out = new ArrayList<>();
        if (!buildable(level, start)) {
            return out;
        }
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start);
        while (!queue.isEmpty() && out.size() < MAX_BLOCKS) {
            BlockPos pos = queue.poll();
            out.add(pos);
            for (Direction d : Direction.values()) {
                BlockPos next = pos.relative(d);
                if (seen.add(next) && next.closerThan(start, RADIUS) && buildable(level, next)) {
                    queue.add(next);
                }
            }
        }
        return out;
    }

    private static boolean buildable(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return !s.isAir() && s.getFluidState().isEmpty() && !s.hasBlockEntity() && s.getDestroySpeed(level, pos) >= 0
                && !s.is(BlockTags.DIRT) && !s.is(BlockTags.BASE_STONE_OVERWORLD) && !s.is(BlockTags.BASE_STONE_NETHER)
                && !s.is(BlockTags.SAND) && !s.is(Blocks.GRAVEL) && !s.is(Blocks.SNOW) && !s.is(Blocks.SNOW_BLOCK)
                && !s.is(BlockTags.TERRACOTTA) && !s.is(Blocks.END_STONE) && !s.is(Blocks.CLAY);
    }

    private static void selectStructure(ServerPlayer player, BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        if (player.isShiftKeyDown()) {
            SELECTIONS.remove(player.getUUID());
            openCorridor(player, pos);
            return;
        }
        Selection first = SELECTIONS.remove(player.getUUID());
        if (first == null || !first.dimension.equals(player.level().dimension())) {
            SELECTIONS.put(player.getUUID(), new Selection(player.level().dimension(), pos.immutable()));
            player.displayClientMessage(Component.translatable("rangi.message.division_corner").withStyle(ChatFormatting.AQUA), true);
            return;
        }
        divideSection(player, first.first, pos, TICKS);
    }

    public static void divideSection(ServerPlayer player, BlockPos first, BlockPos second, int ticks) {
        int x = Math.abs(first.getX() - second.getX()) + 1;
        int y = Math.abs(first.getY() - second.getY()) + 1;
        int z = Math.abs(first.getZ() - second.getZ()) + 1;
        if (x > RADIUS || y > RADIUS || z > RADIUS || (long)x * y * z > MAX_BLOCKS) {
            player.displayClientMessage(Component.translatable("rangi.message.division_section_large", MAX_BLOCKS).withStyle(ChatFormatting.GRAY), true);
            return;
        }
        List<BlockPos> blocks = new ArrayList<>();
        BlockPos.betweenClosed(first, second).forEach(p -> { if (buildable(player.serverLevel(), p)) blocks.add(p.immutable()); });
        if (blocks.isEmpty()) { noTarget(player); return; }
        separateBlocks(player, blocks, ticks);
    }

    public static void openCorridor(ServerPlayer player, BlockPos start) {
        Direction forward = player.getDirection();
        Direction side = forward.getClockWise();
        List<BlockPos> blocks = new ArrayList<>();
        int baseY = Math.min(start.getY(), player.blockPosition().getY());
        for (int depth = 0; depth < 8; depth++) for (int width = -1; width <= 1; width++) for (int height = 0; height < 3; height++) {
            BlockPos p = new BlockPos(start.getX(), baseY, start.getZ()).relative(forward, depth).relative(side, width).above(height);
            if (buildable(player.serverLevel(), p)) blocks.add(p);
        }
        if (blocks.isEmpty()) { noTarget(player); return; }
        separateBlocks(player, blocks, TICKS);
    }

    public static void divideStructure(ServerPlayer player, BlockPos start, int ticks) {
        ServerLevel level = player.serverLevel();
        List<BlockPos> blocks = construction(level, start);
        if (blocks.isEmpty()) {
            player.displayClientMessage(Component.translatable("rangi.message.division_nothing").withStyle(ChatFormatting.GRAY), true);
            return;
        }
        separateBlocks(player, blocks, ticks);
    }

    private static void separateBlocks(ServerPlayer player, List<BlockPos> blocks, int ticks) {
        ServerLevel level = player.serverLevel();
        Structure s = new Structure(level.dimension(), level.getGameTime() + ticks);
        s.owner = player.getUUID();
        Vec3 centre = Vec3.ZERO;
        for (BlockPos p : blocks) {
            centre = centre.add(Vec3.atCenterOf(p));
        }
        centre = centre.scale(1.0 / blocks.size());
        double lift = Math.max(4, blocks.stream().mapToInt(BlockPos::getY).max().orElse(0)
                - blocks.stream().mapToInt(BlockPos::getY).min().orElse(0) + 3);
        io.github.miguellopesdel.rangi.limbo.LimboProtection.push(player);
        try {
            for (BlockPos p : blocks) {
                BlockState state = level.getBlockState(p);
                if (net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new net.minecraftforge.event.level.BlockEvent.BreakEvent(level, p, state, player))) {
                    continue; // protected
                }
                FallingBlockEntity piece = FallingBlockEntity.fall(level, p, state);
                piece.dropItem = false;
                if (!level.getBlockState(p).isAir()) { piece.discard(); continue; }
                piece.setNoGravity(true);
                piece.noPhysics = true;
                s.homes.add(p.immutable());
                s.states.add(state);
                s.pieces.add(piece);
                // Lift the entire section clear of its opening, keeping its original arrangement.
                s.drift.add(new Vec3(0, lift, 0));
            }
        } finally { io.github.miguellopesdel.rangi.limbo.LimboProtection.pop(); }
        if (s.pieces.isEmpty()) return;
        STRUCTURES.add(s);
        level.playSound(null, centre.x, centre.y, centre.z, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.PLAYERS, 1.0F, 0.5F);
        player.displayClientMessage(Component.translatable("rangi.message.division_structure", s.pieces.size()).withStyle(ChatFormatting.AQUA), true);
    }

    // ------------------------------------------------------------------ ticking and reunion

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) {
            return;
        }
        long now = level.getGameTime();
        for (Armor a : ARMORS) {
            Entity wearer = level.getEntity(a.wearer());
            if (wearer == null) {
                continue;
            }
            if (now >= a.until() || !wearer.isAlive()) {
                reunite(level, a);
                continue;
            }
            if (a.protection() && now % 10 == 0) {
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.ENCHANTED_HIT, wearer.getX(), wearer.getY() + 1,
                        wearer.getZ(), 6, wearer.getBbWidth(), 0.6, wearer.getBbWidth(), 0.02);
            }
            // the pieces orbit their wearer, never far
            for (int i = 0; i < a.items().size(); i++) {
                if (level.getEntity(a.items().get(i)) instanceof ItemEntity item) {
                    double ang = now * 0.08 + i * Math.PI / 2;
                    Vec3 to = wearer.position().add(Math.cos(ang) * 2.2, 1.0 + i * 0.4, Math.sin(ang) * 2.2);
                    item.setDeltaMovement(to.subtract(item.position()).scale(0.3));
                    // Items normally sync only large velocity changes. A curved orbit needs
                    // every steering update, otherwise clients drift until a position snap.
                    item.hasImpulse = true;
                }
            }
        }
        for (Structure s : STRUCTURES) {
            if (!s.dimension.equals(level.dimension())) {
                continue;
            }
            if ((s.returning >= 0 || now >= s.until) && occupied(level, s)) {
                s.returning = -1;
                s.until = now + 10;
            } else if (s.returning < 0 && now >= s.until) {
                s.returning = 0;
            }
            float t = s.returning < 0 ? 1.0F : 1.0F - Math.min(1.0F, s.returning / (float) RETURN_TICKS);
            for (int i = 0; i < s.pieces.size(); i++) {
                FallingBlockEntity piece = s.pieces.get(i);
                if (piece.isRemoved()) {
                    continue;
                }
                piece.time = 1; // never times out into an item
                piece.noPhysics = true;
                Vec3 home = Vec3.atBottomCenterOf(s.homes.get(i));
                Vec3 to = home.add(s.drift.get(i).scale(t)).add(0, Math.sin(now * 0.1 + i) * 0.1 * t, 0);
                piece.setDeltaMovement(to.subtract(piece.position()).scale(0.25));
                piece.hasImpulse = true;
            }
            if (s.returning >= 0 && ++s.returning > RETURN_TICKS) {
                rebuild(level, s);
            }
        }
    }

    private static boolean occupied(ServerLevel level, Structure s) {
        for (BlockPos home : s.homes) {
            if (!level.getEntitiesOfClass(LivingEntity.class, new AABB(home), LivingEntity::isAlive).isEmpty()) return true;
        }
        return false;
    }

    /** Every block back where it belongs (even if its floating piece was lost on the way). */
    private static void rebuild(ServerLevel level, Structure s) {
        STRUCTURES.remove(s);
        for (int i = 0; i < s.homes.size(); i++) {
            FallingBlockEntity piece = s.pieces.get(i);
            if (!piece.isRemoved()) {
                piece.discard();
            }
            BlockPos home = s.homes.get(i);
            BlockState there = level.getBlockState(home);
            if (there.isAir() || there.canBeReplaced()) {
                BlockState state = s.states.get(i);
                io.github.miguellopesdel.rangi.limbo.LimboProtection.internal(() -> level.setBlock(home, state, 3));
            } else {
                net.minecraft.world.level.block.Block.popResource(level, home.above(), new ItemStack(s.states.get(i).getBlock()));
            }
        }
    }


    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel level) || io.github.miguellopesdel.rangi.heart.Rebirth.dying(event.getEntity())) {
            return;
        }
        join(event.getEntity());
        for (Armor a : ARMORS) {
            if (a.wearer().equals(event.getEntity().getUUID())) {
                reunite(level, a); // the wearer is gone: the armour drops as items
            }
        }
    }

    @SubscribeEvent
    public static void stopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        for (ServerLevel level : event.getServer().getAllLevels()) {
            for (Armor armor : List.copyOf(ARMORS)) if (level.getEntity(armor.wearer()) != null) reunite(level, armor);
            for (Structure structure : List.copyOf(STRUCTURES)) if (structure.dimension.equals(level.dimension())) rebuild(level, structure);
        }
        // (whatever armour no one is here to take back falls as items anyone can pick up, never left floating for good)
        for (Armor armor : List.copyOf(ARMORS)) reunite(event.getServer().overworld(), armor);
        ARMORS.clear(); STRUCTURES.clear(); SELECTIONS.clear();
    }

    // ------------------------------------------------------------------ for Persistence

    /** Makes whatever division holds this entity (or a construction near this point) last forever. */
    static boolean prolong(ServerLevel level, LivingEntity target, Vec3 aim, boolean forever) {
        boolean any = false;
        long until = forever ? Long.MAX_VALUE : level.getGameTime() + TICKS;
        if (target != null && BodyDivision.prolong(target, forever)) any = true;
        for (Armor a : List.copyOf(ARMORS)) {
            if (target != null && a.wearer().equals(target.getUUID())) {
                ARMORS.set(ARMORS.indexOf(a), new Armor(a.wearer(), until, a.items(), a.slots(), a.protection(), a.where()));
                any = true;
            }
        }
        for (Structure s : STRUCTURES) {
            if (s.dimension.equals(level.dimension()) && s.returning < 0 && aim != null
                    && s.homes.stream().anyMatch(h -> Vec3.atCenterOf(h).distanceToSqr(aim) < 64)) {
                s.until = until;
                any = true;
            }
        }
        return any;
    }
}
