package io.github.miguellopesdel.rangi.firmament;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A beast of the end: a serpent of the void, tens of blocks long, swimming through the hyperversal
 * space. It hunts whatever lives there and is not a player, closing in in long waving strokes
 * and tearing at it; it never turns on players, though they may fight it. The entity is its
 * head; the body is drawn behind it along the path the head has taken.
 */
public class EndBeast extends Mob {
    private static final double HUNT_RANGE = 160, BITE_RANGE = 7;
    private static final double HUNT_SPEED = 1.1, ROAM_SPEED = 0.4;
    private LivingEntity prey;
    private Vec3 roamTo;
    private int biteCooldown;

    public EndBeast(EntityType<? extends EndBeast> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
        this.noPhysics = true;
        this.xpReward = 80;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 2000)
                .add(Attributes.ARMOR, 20)
                .add(Attributes.ATTACK_DAMAGE, 150)
                .add(Attributes.FOLLOW_RANGE, HUNT_RANGE)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    @Override
    public void tick() {
        this.noPhysics = true;
        this.setNoGravity(true);
        super.tick();
    }

    @Override
    protected void customServerAiStep() {
        if (biteCooldown > 0) biteCooldown--;
        if (prey != null && (!prey.isAlive() || prey.level() != level() || prey.distanceToSqr(this) > HUNT_RANGE * HUNT_RANGE * 1.5)) prey = null;
        if (tickCount % 20 == 0 || prey == null) seek();
        Vec3 goal;
        double speed;
        if (prey != null) {
            goal = prey.position().add(0, prey.getBbHeight() * 0.5, 0);
            speed = HUNT_SPEED;
        } else {
            if (roamTo == null || roamTo.distanceToSqr(position()) < 400 || tickCount % 400 == 0) {
                roamTo = position().add((random.nextDouble() - 0.5) * 300, (random.nextDouble() - 0.5) * 80, (random.nextDouble() - 0.5) * 300);
            }
            goal = roamTo;
            speed = ROAM_SPEED;
        }
        Vec3 toward = goal.subtract(position());
        Vec3 dir = toward.lengthSqr() < 1.0E-4 ? getLookAngle() : toward.normalize();
        // long waving strokes, like something swimming
        Vec3 side = dir.cross(new Vec3(0, 1, 0));
        if (side.lengthSqr() < 1.0E-4) side = new Vec3(1, 0, 0);
        side = side.normalize();
        double sway = Math.sin(tickCount * 0.12) * 0.35;
        Vec3 want = dir.add(side.scale(sway)).add(0, Math.cos(tickCount * 0.09) * 0.15, 0).normalize().scale(speed);
        setDeltaMovement(getDeltaMovement().lerp(want, 0.07));
        if (prey != null && biteCooldown == 0 && prey.distanceToSqr(this) < BITE_RANGE * BITE_RANGE) bite(prey);
    }

    /** The nearest living thing that is neither a player nor one of its own kind. */
    private void seek() {
        LivingEntity best = null;
        double bestD = HUNT_RANGE * HUNT_RANGE;
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, new AABB(blockPosition()).inflate(HUNT_RANGE),
                e -> e.isAlive() && !(e instanceof Player) && !(e instanceof EndBeast) && !e.isInvulnerable())) {
            double d = e.distanceToSqr(this);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        prey = best;
    }

    private void bite(LivingEntity target) {
        float damage = (float) Math.max(getAttributeValue(Attributes.ATTACK_DAMAGE), target.getMaxHealth() * 0.4);
        target.invulnerableTime = 0;
        target.hurt(damageSources().mobAttack(this), damage);
        // and drags it in toward the jaws
        Vec3 pull = position().subtract(target.position()).normalize().scale(0.8);
        target.setDeltaMovement(target.getDeltaMovement().add(pull));
        target.hurtMarked = true;
        biteCooldown = 14;
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.RAVAGER_ATTACK, SoundSource.HOSTILE, 3.0F, 0.4F);
    }

    /** It goes straight where it swims: nothing holds it, nothing slows it. */
    @Override
    public void travel(Vec3 input) {
        move(MoverType.SELF, getDeltaMovement());
        Vec3 v = getDeltaMovement();
        if (v.lengthSqr() > 1.0E-4) {
            float yaw = (float) (Mth.atan2(-v.x, v.z) * Mth.RAD_TO_DEG);
            float pitch = (float) (-Mth.atan2(v.y, Math.sqrt(v.x * v.x + v.z * v.z)) * Mth.RAD_TO_DEG);
            setYRot(Mth.rotLerp(0.25F, getYRot(), yaw));
            setXRot(Mth.rotLerp(0.25F, getXRot(), pitch));
            yHeadRot = getYRot();
            yBodyRot = getYRot();
        }
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity entity) {
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 512 * 512;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.ELDER_GUARDIAN_AMBIENT;
    }

    @Override
    public float getVoicePitch() {
        return 0.4F;
    }

    @Override
    protected float getSoundVolume() {
        return 4.0F;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.ELDER_GUARDIAN_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.ENDER_DRAGON_DEATH;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return distance > 600 * 600;
    }
}
