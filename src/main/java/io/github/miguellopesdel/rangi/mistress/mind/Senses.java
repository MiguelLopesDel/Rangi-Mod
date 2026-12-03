package io.github.miguellopesdel.rangi.mistress.mind;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import net.minecraft.advancements.Advancement;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.AdvancementEvent;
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
import java.util.StringJoiner;
import java.util.UUID;

/**
 * What Amaya can look up when the talk turns to it (the model asks through its read functions): what is around the
 * player and what they are looking at, what they wear and carry, and what they have been through lately.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Senses {
    /** How far she looks around (blocks), and how far the player's gaze is followed. */
    static final double AROUND = 24, GAZE = 24;
    /** How far a deliberate look reaches (blocks): when they show her something, it may be across a valley. */
    static final double LOOK = 96;
    /** Things of their past kept per player, newest last. */
    static final int PAST = 16;

    private record Deed(long at, String what) {
    }

    private static final Map<UUID, Deque<Deed>> PASTS = new HashMap<>();

    private Senses() {
    }

    // ------------------------------------------------------------------ around

    /** The creatures about the player (monsters are told elsewhere) and what their eyes rest on. */
    public static String around(ServerPlayer player, ArmsMistress her) {
        StringBuilder s = new StringBuilder("Looking at: ").append(gaze(player, her));
        Map<String, Integer> kinds = new LinkedHashMap<>();
        List<String> named = new ArrayList<>();
        for (Entity e : player.level().getEntities(player, player.getBoundingBox().inflate(AROUND),
                e -> e.isAlive() && e != her && e instanceof LivingEntity && !(e instanceof Enemy))) {
            String kind = e.getType().getDescription().getString();
            if (e instanceof Player p) named.add("player " + p.getGameProfile().getName() + " (" + Math.round(player.distanceTo(p)) + " blocks)");
            else if (e.hasCustomName() || e instanceof OwnableEntity o && o.getOwnerUUID() != null) named.add(kind + " " + describe(e, player));
            else kinds.merge(kind, 1, Integer::sum);
        }
        StringJoiner others = new StringJoiner(", ");
        named.forEach(others::add);
        kinds.forEach((kind, n) -> others.add(n > 1 ? n + " " + kind : kind));
        s.append("\nAround them (within ").append((int) AROUND).append(" blocks, monsters aside): ")
                .append(others.length() == 0 ? "no other creature" : others.toString());
        return s.toString();
    }

    private static String describe(Entity e, ServerPlayer player) {
        StringBuilder s = new StringBuilder();
        if (e.hasCustomName()) s.append("named ").append(e.getCustomName().getString()).append(' ');
        if (e instanceof OwnableEntity o && o.getOwnerUUID() != null)
            s.append(o.getOwnerUUID().equals(player.getUUID()) ? "(their pet) " : "(someone's pet) ");
        return s.append("(").append(Math.round(player.distanceTo(e))).append(" blocks)").toString();
    }

    /** What the player's crosshair rests on: a creature, her, a block, or the open air. */
    static String gaze(ServerPlayer player, ArmsMistress her) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(GAZE));
        BlockHitResult block = player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        double reach = block.getType() == HitResult.Type.MISS ? GAZE : block.getLocation().distanceTo(eye);
        EntityHitResult entity = ProjectileUtil.getEntityHitResult(player.level(), player, eye, eye.add(player.getLookAngle().scale(reach)),
                player.getBoundingBox().expandTowards(player.getLookAngle().scale(reach)).inflate(1), e -> !e.isSpectator() && e.isPickable());
        if (entity != null) {
            Entity e = entity.getEntity();
            if (e == her) return "you";
            return e.getDisplayName().getString() + " (" + Math.round(e.distanceTo(player)) + " blocks)";
        }
        if (block.getType() == HitResult.Type.MISS) return player.getXRot() < -30 ? "the sky" : "the distance";
        return player.level().getBlockState(block.getBlockPos()).getBlock().getName().getString()
                + " (" + Math.round(reach) + " blocks)";
    }

    /**
     * What the player is looking at, in detail: the creature (its life, gear, owner, age, what it rides) or the block
     * (what it is, how far and how high, crop ripeness, sign text, water in the way), where they face, and whether
     * she can see it from where she stands.
     */
    public static String look(ServerPlayer player, ArmsMistress her) {
        var level = player.level();
        Vec3 eye = player.getEyePosition();
        Vec3 dir = player.getLookAngle();
        Vec3 end = eye.add(dir.scale(LOOK));
        BlockHitResult block = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        double reach = block.getType() == HitResult.Type.MISS ? LOOK : block.getLocation().distanceTo(eye);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(level, player, eye, eye.add(dir.scale(reach)),
                player.getBoundingBox().expandTowards(dir.scale(reach)).inflate(1), e -> !e.isSpectator() && e.isPickable());
        StringBuilder s = new StringBuilder("They face ").append(player.getDirection().getName())
                .append(player.getXRot() < -30 ? ", looking up" : player.getXRot() > 45 ? ", looking down" : "").append(".\n");
        if (hit != null) {
            Entity e = hit.getEntity();
            if (e == her) return s.append("They are looking at you.").toString();
            s.append("Looking at: ").append(e.getDisplayName().getString());
            if (!e.getDisplayName().getString().equals(e.getType().getDescription().getString()))
                s.append(" (a ").append(e.getType().getDescription().getString()).append(')');
            s.append(", ").append(Math.round(e.distanceTo(player))).append(" blocks away");
            creature(s, e, player);
            return seen(s, her, player, e.getEyePosition()).toString();
        }
        BlockHitResult water = level.clip(new ClipContext(eye, eye.add(dir.scale(reach)), ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
        if (water.getType() != HitResult.Type.MISS && !water.getBlockPos().equals(block.getBlockPos())
                && !level.getFluidState(water.getBlockPos()).isEmpty())
            s.append("Their gaze passes over ").append(level.getFluidState(water.getBlockPos()).createLegacyBlock().getBlock().getName().getString())
                    .append(" (").append(Math.round(water.getLocation().distanceTo(eye))).append(" blocks).\n");
        if (block.getType() == HitResult.Type.MISS) {
            s.append("Looking at: ");
            if (player.getXRot() < -30) {
                long time = level.getDayTime() % 24000;
                s.append("the sky, ").append(level.isThundering() ? "stormy" : level.isRaining() ? "raining" : "clear")
                        .append(time >= 13000 && time < 23000 ? ", with the moon and stars out" : ", in daylight");
            } else {
                s.append("the distance, nothing within ").append((int) LOOK).append(" blocks");
            }
            return s.append('.').toString();
        }
        var pos = block.getBlockPos();
        var state = level.getBlockState(pos);
        s.append("Looking at: ").append(state.getBlock().getName().getString())
                .append(", ").append(Math.round(reach)).append(" blocks away");
        int rise = pos.getY() - player.getBlockY();
        if (Math.abs(rise) >= 3) s.append(", ").append(Math.abs(rise)).append(rise > 0 ? " blocks above them" : " blocks below them");
        if (state.getBlock() instanceof net.minecraft.world.level.block.CropBlock crop)
            s.append(crop.isMaxAge(state) ? ", ripe" : ", still growing");
        if (level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign) {
            StringJoiner text = new StringJoiner(" / ");
            for (int i = 0; i < 4; i++) {
                String line = sign.getFrontText().getMessage(i, false).getString().strip();
                if (!line.isEmpty()) text.add(line);
            }
            s.append(text.length() == 0 ? ", blank" : ", it reads: " + text);
        }
        var biome = level.getBiome(pos).unwrapKey();
        if (biome.isPresent()) s.append(", in ").append(biome.get().location().getPath().replace('_', ' '));
        int light = level.getMaxLocalRawBrightness(pos.relative(block.getDirection()));
        if (light <= 3) s.append(", in darkness");
        return seen(s, her, player, Vec3.atCenterOf(pos)).toString();
    }

    /** What a creature in their gaze shows: life, kind, age, owner, what it holds or wears, what it rides. */
    private static void creature(StringBuilder s, Entity e, ServerPlayer player) {
        if (e instanceof Player p) {
            s.append(", a player");
            if (p.isCrouching()) s.append(", crouching");
        }
        if (e instanceof LivingEntity living) {
            s.append(", life ").append(Math.round(living.getHealth())).append('/').append(Math.round(living.getMaxHealth()));
            if (living.isBaby()) s.append(", young");
            if (e instanceof Enemy) s.append(", hostile");
            if (e instanceof OwnableEntity o && o.getOwnerUUID() != null)
                s.append(o.getOwnerUUID().equals(player.getUUID()) ? ", their own pet" : ", someone's pet");
            StringJoiner gear = new StringJoiner(", ");
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                ItemStack stack = living.getItemBySlot(slot);
                if (!stack.isEmpty()) gear.add(stack.getHoverName().getString());
            }
            if (gear.length() > 0) s.append(", with ").append(gear);
        }
        if (e instanceof net.minecraft.world.entity.item.ItemEntity item)
            s.append(", lying on the ground: ").append(item.getItem().getCount()).append(' ').append(item.getItem().getHoverName().getString());
        if (e instanceof net.minecraft.world.entity.decoration.ItemFrame frame)
            s.append(frame.getItem().isEmpty() ? ", empty" : ", holding " + frame.getItem().getHoverName().getString());
        if (e.getVehicle() != null) s.append(", riding ").append(e.getVehicle().getDisplayName().getString());
    }

    /** Whether she, from where she stands, sees what they look at too. */
    private static StringBuilder seen(StringBuilder s, ArmsMistress her, ServerPlayer player, Vec3 at) {
        if (her == null || her.level() != player.level()) return s.append('.');
        var clip = her.level().clip(new ClipContext(her.getEyePosition(), at, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, her));
        boolean clear = clip.getType() == HitResult.Type.MISS || clip.getLocation().distanceTo(at) < 1.5;
        return s.append(clear ? ".\nYou can see it from where you stand." : ".\nYou cannot see it from where you stand; they can.");
    }

    // ------------------------------------------------------------------ gear

    /** What they wear, hold and carry, with enchantments, their experience and what affects them. */
    public static String gear(ServerPlayer player) {
        StringBuilder s = new StringBuilder("Wearing: ");
        StringJoiner worn = new StringJoiner("; ");
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack stack = player.getItemBySlot(slot);
            if (!stack.isEmpty()) worn.add(item(stack));
        }
        s.append(worn.length() == 0 ? "no armour" : worn.toString());
        s.append("\nMain hand: ").append(player.getMainHandItem().isEmpty() ? "nothing" : item(player.getMainHandItem()));
        s.append("\nOff hand: ").append(player.getOffhandItem().isEmpty() ? "nothing" : item(player.getOffhandItem()));
        s.append("\nExperience level: ").append(player.experienceLevel);
        StringJoiner effects = new StringJoiner(", ");
        for (MobEffectInstance effect : player.getActiveEffects()) {
            effects.add(effect.getEffect().getDisplayName().getString() + (effect.getAmplifier() > 0 ? " " + (effect.getAmplifier() + 1) : ""));
        }
        s.append("\nEffects on them: ").append(effects.length() == 0 ? "none" : effects.toString());
        Map<String, Integer> carried = new LinkedHashMap<>();
        for (ItemStack stack : player.getInventory().items) {
            if (!stack.isEmpty()) carried.merge(stack.getHoverName().getString(), stack.getCount(), Integer::sum);
        }
        StringJoiner pack = new StringJoiner(", ");
        carried.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(20)
                .forEach(e -> pack.add(e.getValue() > 1 ? e.getValue() + " " + e.getKey() : e.getKey()));
        s.append("\nCarrying: ").append(pack.length() == 0 ? "nothing" : pack.toString())
                .append(carried.size() > 20 ? " and " + (carried.size() - 20) + " other kinds of things" : "");
        return s.toString();
    }

    private static String item(ItemStack stack) {
        StringJoiner enchants = new StringJoiner(", ");
        EnchantmentHelper.getEnchantments(stack).forEach((e, level) -> enchants.add(e.getFullname(level).getString()));
        String name = (stack.getCount() > 1 ? stack.getCount() + " " : "") + stack.getHoverName().getString();
        if (stack.isDamageableItem() && stack.getDamageValue() > stack.getMaxDamage() * .7) name += ", badly worn";
        return enchants.length() == 0 ? name : name + " (" + enchants + ")";
    }

    // ------------------------------------------------------------------ past

    /** What they went through lately (deeds, deaths, bosses felled), and their life's tallies. */
    public static String past(ServerPlayer player) {
        long now = player.serverLevel().getGameTime();
        StringBuilder s = new StringBuilder("Lately, newest last:");
        Deque<Deed> past = PASTS.get(player.getUUID());
        if (past == null || past.isEmpty()) s.append(" nothing recorded since the world was opened");
        else for (Deed d : past) s.append("\n- ").append(ago(now - d.at())).append(": ").append(d.what());
        var stats = player.getStats();
        s.append("\nIn all: died ").append(stats.getValue(Stats.CUSTOM.get(Stats.DEATHS))).append(" times, killed ")
                .append(stats.getValue(Stats.CUSTOM.get(Stats.MOB_KILLS))).append(" creatures, played ")
                .append(stats.getValue(Stats.CUSTOM.get(Stats.PLAY_TIME)) / 72000).append(" hours");
        return s.toString();
    }

    public static String ago(long ticks) {
        long minutes = ticks / 1200;
        if (minutes < 1) return "just now";
        if (minutes < 60) return minutes + " min ago";
        long hours = minutes / 60;
        return hours < 24 ? hours + " h ago" : hours / 24 + " days ago";
    }

    static void remember(ServerPlayer player, String what) {
        Deque<Deed> past = PASTS.computeIfAbsent(player.getUUID(), k -> new ArrayDeque<>());
        past.addLast(new Deed(player.serverLevel().getGameTime(), what));
        while (past.size() > PAST) past.removeFirst();
    }

    @SubscribeEvent
    public static void earned(AdvancementEvent.AdvancementEarnEvent event) {
        Advancement a = event.getAdvancement();
        // (only the ones the game announces: recipes and hidden steps are not deeds)
        if (a.getDisplay() == null || !a.getDisplay().shouldAnnounceChat() || !(event.getEntity() instanceof ServerPlayer p)) return;
        remember(p, "earned the advancement \"" + a.getDisplay().getTitle().getString() + "\" (" + a.getDisplay().getDescription().getString() + ")");
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void died(LivingDeathEvent event) {
        if (event.isCanceled()) return;
        LivingEntity victim = event.getEntity();
        if (victim instanceof ServerPlayer p) {
            remember(p, "died: " + victim.getCombatTracker().getDeathMessage().getString());
        } else if (event.getSource().getEntity() instanceof ServerPlayer p && (victim.getType().is(net.minecraftforge.common.Tags.EntityTypes.BOSSES) || victim.getMaxHealth() >= 150)) {
            remember(p, "defeated " + victim.getDisplayName().getString());
        }
    }

    @SubscribeEvent
    public static void stopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        PASTS.clear();
    }

    // ------------------------------------------------------------------ everything about

    /** Every living thing about the player (as far as a boss is seen): foes first, sized up, then the rest by kind. */
    public static String entities(ServerPlayer player, ArmsMistress her) {
        List<LivingEntity> foes = new ArrayList<>();
        Map<String, Integer> rest = new LinkedHashMap<>();
        for (Entity e : player.level().getEntities((Entity) null, player.getBoundingBox().inflate(FoeWatch.WATCHED),
                net.minecraft.world.entity.EntitySelector.NO_SPECTATORS)) {
            if (!(e instanceof LivingEntity l) || !Foes.present(l) || l == player || l == her || e instanceof net.minecraft.world.entity.decoration.ArmorStand) continue;
            boolean foe = l instanceof Enemy || Foes.great(l) || l instanceof net.minecraft.world.entity.Mob m && m.getTarget() != null
                    || l instanceof Player p && !io.github.miguellopesdel.rangi.mistress.Mistress.person(p);
            if (foe) foes.add(l);
            else if (player.distanceTo(l) <= AROUND * 2) rest.merge(Foes.kind(l), 1, Integer::sum);
        }
        foes.sort(java.util.Comparator.comparingInt((LivingEntity l) -> Foes.boss(l) ? 0 : Foes.great(l) ? 1 : 2).thenComparingDouble(player::distanceToSqr));
        StringBuilder s = new StringBuilder("Foes and great beings within " + (int) FoeWatch.WATCHED + " blocks of the player (greatest, then nearest):");
        if (foes.isEmpty()) s.append(" none");
        for (int i = 0; i < Math.min(12, foes.size()); i++) {
            LivingEntity f = foes.get(i);
            s.append("\n- ").append(Foes.describe(f, player));
            if (her != null && her.level() == f.level()) s.append(" (").append(Math.round(her.distanceTo(f))).append(" blocks from you)");
        }
        if (foes.size() > 12) s.append("\n- and ").append(foes.size() - 12).append(" more");
        StringJoiner others = new StringJoiner(", ");
        for (Map.Entry<String, Integer> e : rest.entrySet()) others.add(e.getValue() > 1 ? e.getValue() + " " + e.getKey() : e.getKey());
        s.append("\nOther creatures near (within ").append((int) (AROUND * 2)).append(" blocks): ").append(others.length() == 0 ? "none" : others.toString());
        return s.toString();
    }
}
