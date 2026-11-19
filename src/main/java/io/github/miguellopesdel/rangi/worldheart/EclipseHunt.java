package io.github.miguellopesdel.rangi.worldheart;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Aurelia's hunt: she steps behind the nearest hostile mob and swings her scythe, calling a violet beam down from
 * the sky onto the spot where it stood.
 */
final class EclipseHunt extends Goal {
    private static final int FALL_TICKS = 10;
    private static final int COOLDOWN = 50;
    private final WorldHeartCreature aurelia;
    private int cooldown = 20;
    private int strikeIn = -1;
    private Vec3 strikeAt;

    EclipseHunt(WorldHeartCreature aurelia) {
        this.aurelia = aurelia;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return aurelia.foe() != null;
    }

    @Override
    public boolean canContinueToUse() {
        return strikeIn >= 0 || aurelia.foe() != null;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (strikeIn >= 0) {
            if (strikeIn-- == 0) aurelia.landStrike(strikeAt);
            return;
        }
        LivingEntity foe = aurelia.foe();
        if (foe == null) return;
        aurelia.getLookControl().setLookAt(foe, 30, 30);
        if (--cooldown > 0) return;
        if (aurelia.stepBehind(foe)) {
            strikeAt = foe.position();
            strikeIn = FALL_TICKS;
            cooldown = COOLDOWN;
            aurelia.beginStrike(strikeAt, FALL_TICKS);
        } else {
            cooldown = 10;
        }
    }
}
