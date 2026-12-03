package io.github.miguellopesdel.rangi.mistress.mind;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.Locale;

/**
 * How Amaya sizes up a foe, as a seasoned fighter would at a glance: its name, its build, how hurt it is, what stage
 * it has grown or fallen into, and how dangerous it is to the player in front of her, measured against them.
 */
public final class Foes {
    /** How far bosses and giants are noticed (blocks); ordinary foes are noticed nearer (see AmayaMind). */
    public static final double GREAT_FAR = 160;

    private Foes() {
    }

    /** A boss, or something built like one (a great deal of life, or a body far larger than a person). */
    public static boolean great(LivingEntity e) {
        return e.getType().is(net.minecraftforge.common.Tags.EntityTypes.BOSSES) || BossBars.has(e) || e.getMaxHealth() >= 150
                || e.getBbHeight() > 4 || e.getBbWidth() > 3;
    }

    /**
     * Still in the world to be reckoned with: alive, or a great being that acts on though its life reads nothing
     * (some mods keep such ones going: spirits, things that cannot die).
     */
    public static boolean present(LivingEntity e) {
        return !e.isRemoved() && (e.isAlive() || great(e));
    }

    /** A boss: tagged one, or carrying a boss bar of its own. */
    public static boolean boss(LivingEntity e) {
        return e.getType().is(net.minecraftforge.common.Tags.EntityTypes.BOSSES) || BossBars.has(e);
    }

    /**
     * A foe, however its mod files it: hostile by nature or by category, a boss, or a creature set on a player or on
     * her (some titans are filed as plain things and never marked hostile).
     */
    public static boolean hostile(LivingEntity e) {
        if (e instanceof net.minecraft.world.entity.player.Player) return false;
        if (e instanceof net.minecraft.world.entity.monster.Enemy || e.getType().getCategory() == net.minecraft.world.entity.MobCategory.MONSTER
                || boss(e)) return true;
        if (e instanceof Mob m && (m.getTarget() instanceof net.minecraft.world.entity.player.Player
                || m.getTarget() instanceof io.github.miguellopesdel.rangi.mistress.ArmsMistress)) return true;
        LivingEntity hit = e.getLastHurtMob();
        return hit != null && e.tickCount - e.getLastHurtMobTimestamp() < 200
                && (hit instanceof net.minecraft.world.entity.player.Player || hit instanceof io.github.miguellopesdel.rangi.mistress.ArmsMistress);
    }

    /**
     * What kind of being it is. A body in a player's shape put in the world by some mod is known by what its maker
     * called it ("GolemFakePlayer" is a Golem): its name alone, a person's name, would say nothing.
     */
    public static String kind(LivingEntity e) {
        if (e instanceof net.minecraft.world.entity.player.Player p && !io.github.miguellopesdel.rangi.mistress.Mistress.person(p)) {
            String k = kindOf(e.getClass().getSimpleName());
            return k.isEmpty() ? "being in a person's shape" : k + ", a being in a person's shape";
        }
        String said = e.getType().getDescription().getString();
        // (a mod that gave it no name in this language: its id, made readable)
        if (said.startsWith("entity.")) said = net.minecraft.world.entity.EntityType.getKey(e.getType()).getPath().replace('_', ' ');
        return said;
    }

    /** "GolemFakePlayer" -> "Golem"; "FakePlayer" -> "" (nothing told). */
    static String kindOf(String className) {
        String k = className.replaceAll("(Fake)?(Server)?(Player|Entity|Mob)$", "").replaceAll("^(Fake|Custom|Modded)", "");
        k = k.replaceAll("([a-z])([A-Z])", "$1 $2").strip();
        return k.equalsIgnoreCase("fake") ? "" : k;
    }

    /** Whether it is set on the player (a creature's target, or a being that struck them lately). */
    static boolean onPlayer(LivingEntity e, ServerPlayer player) {
        if (e instanceof Mob m) return m.getTarget() == player;
        return e.getLastHurtMob() == player && e.tickCount - e.getLastHurtMobTimestamp() < 200;
    }

    /** One foe, in words: "Zombie, 6 blocks, targeting the player; weak to them; ..." */
    public static String describe(LivingEntity mob, ServerPlayer player) {
        StringBuilder s = new StringBuilder(mob.getDisplayName().getString());
        String kind = kind(mob);
        if (!kind.equals(mob.getDisplayName().getString())) s.append(" (").append(kind).append(")");
        s.append(" at ").append(Math.round(player.distanceTo(mob))).append(" blocks");
        if (onPlayer(mob, player)) s.append(", targeting the player");
        if (boss(mob)) s.append(", a boss");
        String build = build(mob.getBbWidth(), mob.getBbHeight());
        if (!build.isEmpty()) s.append(", ").append(build);
        String stage = stage(mob);
        if (!stage.isEmpty()) s.append(", ").append(stage);
        String hurt = mob.isAlive() ? hurt(mob.getHealth(), mob.getMaxHealth()) : "";
        if (!hurt.isEmpty()) s.append(", ").append(hurt);
        if (!mob.isAlive()) s.append(", its life reads nothing yet it moves and acts: a thing beyond dying (a spirit draining life to rise "
                + "again); no blow harms it, but your arms can tear it apart (strike it)");
        else if (great(mob) && mob.getMaxHealth() >= 1.0E7F) s.append(", life beyond measure");
        else if (great(mob)) s.append(", life ").append(Math.round(mob.getHealth())).append("/").append(Math.round(mob.getMaxHealth()));
        if (mob.isAlive() && !hostile(mob)) s.append(", not set on anyone yet");
        FoeWatch.sample(mob, mob.level().getGameTime());
        String trend = mob.isAlive() ? FoeWatch.trend(mob) : "";
        if (!trend.isEmpty()) s.append(", ").append(trend);
        s.append("; ").append(danger(power(mob), power(player)));
        return s.toString();
    }

    static String build(float width, float height) {
        float size = Math.max(width, height);
        if (size > 20) return "colossal (" + Math.round(size) + " blocks)";
        if (size > 8) return "gigantic (" + Math.round(size) + " blocks)";
        if (size > 3.5) return "huge";
        if (size < .8) return "small";
        return "";
    }

    static String hurt(float health, float max) {
        float part = max <= 0 ? 1 : health / max;
        if (part >= .95f) return "";
        if (part > .6f) return "lightly wounded";
        if (part > .3f) return "wounded";
        return "nearly dead";
    }

    /** Its stage or phase, from what it keeps of itself, if it keeps one under such a name. */
    static String stage(LivingEntity mob) {
        CompoundTag saved;
        try {
            saved = mob.saveWithoutId(new CompoundTag());
        } catch (RuntimeException e) {
            return "";
        }
        return stage(saved);
    }

    static String stage(CompoundTag saved) {
        for (String key : saved.getAllKeys()) {
            String k = key.toLowerCase(Locale.ROOT);
            if (!(k.contains("stage") || k.contains("phase") || k.equals("tier") || k.equals("evolution"))) continue;
            if (saved.get(key) instanceof NumericTag n) return k.contains("phase") ? "in phase " + n.getAsInt() : "at stage " + n.getAsInt();
        }
        return "";
    }

    /** How much harm it could do and take: life, armour and the blow it strikes. */
    static double power(LivingEntity e) {
        double attack = e.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE) ? e.getAttributeValue(Attributes.ATTACK_DAMAGE) : 1;
        double armor = e.getAttributes().hasAttribute(Attributes.ARMOR) ? e.getAttributeValue(Attributes.ARMOR) : 0;
        return power(e.getMaxHealth(), armor, attack);
    }

    static double power(double health, double armor, double attack) {
        return health * (1 + armor / 20) * Math.max(1, attack);
    }

    /** Its danger to the player, by their strengths side by side. */
    static String danger(double foe, double player) {
        double r = foe / Math.max(1, player);
        if (r < .1) return "harmless to them";
        if (r < .4) return "weak against them";
        if (r < 1.5) return "a fair fight for them";
        if (r < 6) return "dangerous to them";
        if (r < 40) return "deadly to them";
        return "far beyond them: no fight they can win";
    }
}
