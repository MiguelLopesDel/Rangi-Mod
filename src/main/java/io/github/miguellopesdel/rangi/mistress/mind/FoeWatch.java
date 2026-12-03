package io.github.miguellopesdel.rangi.mistress.mind;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;

import java.util.HashMap;
import java.util.Map;

/**
 * Watches the life of the foes about the one Amaya is with, second by second, so she can tell one that heals from
 * one that is going down (and how fast), as a fighter watching her blows land or not would.
 */
public final class FoeWatch {
    /** How far about the player foes are watched (blocks): bosses are seen from far off. */
    public static final double WATCHED = 160;
    /** How much each new reading counts in the running rate (the rest is what was seen before). */
    static final double FRESH = .5;

    private static final Map<Integer, double[]> SEEN = new HashMap<>();

    private FoeWatch() {
    }

    /** Once a second: a reading of every great foe (and every one at the player) about them. */
    public static void sampleAround(ServerPlayer player, long now) {
        if (now % 600 == 0) SEEN.keySet().removeIf(id -> player.serverLevel().getEntity(id) == null);
        for (Entity e : player.level().getEntities((Entity) null, player.getBoundingBox().inflate(WATCHED), EntitySelector.ENTITY_STILL_ALIVE)) {
            if (e instanceof LivingEntity l && l != player && (Foes.great(l) || player.distanceToSqr(l) < 32 * 32)) sample(l, now);
        }
    }

    /** One reading of its life now. */
    public static void sample(LivingEntity e, long now) {
        double life = e.getHealth() + e.getAbsorptionAmount();
        double[] s = SEEN.get(e.getId());
        if (s == null) {
            SEEN.put(e.getId(), new double[]{life, now, 0});
            return;
        }
        double dt = (now - s[1]) / 20.0;
        if (dt < .9) return;
        double rate = (life - s[0]) / dt;
        s[2] = s[2] == 0 ? rate : FRESH * rate + (1 - FRESH) * s[2];
        s[0] = life;
        s[1] = now;
    }

    /** How its life is going, in words ("healing fast: +40 life a second"), or "" when steady or unknown. */
    public static String trend(LivingEntity e) {
        double[] s = SEEN.get(e.getId());
        return s == null ? "" : trend(s[2], e.getHealth(), e.getMaxHealth());
    }

    static String trend(double perSecond, double life, double max) {
        if (max <= 0 || Math.abs(perSecond) < max * .002) return "";
        long rate = Math.round(Math.abs(perSecond));
        if (perSecond > 0) {
            long full = Math.round((max - life) / perSecond);
            return (perSecond > max * .02 ? "healing fast" : "healing") + ": +" + rate + " life a second"
                    + (life < max ? ", whole again in about " + full + " s unless struck harder" : "");
        }
        long gone = Math.round(life / -perSecond);
        return "losing life: -" + rate + " a second, down in about " + gone + " s at this pace";
    }
}
