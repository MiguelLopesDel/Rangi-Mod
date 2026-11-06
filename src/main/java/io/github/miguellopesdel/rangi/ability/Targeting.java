package io.github.miguellopesdel.rangi.ability;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.entity.PartEntity;

/** What a player is aiming at: the first block or creature on the crosshair ray. */
public final class Targeting {
    private Targeting() {
    }

    /** The creature under the crosshair within range (a boss part resolves to the boss), or null. */
    public static LivingEntity creature(Player player, double range) {
        HitResult hit = pick(player, range, true);
        if (hit instanceof EntityHitResult e) {
            Entity target = e.getEntity() instanceof PartEntity<?> part ? part.getParent() : e.getEntity();
            return target instanceof LivingEntity living && living != player ? living : null;
        }
        return null;
    }

    /** The block face under the crosshair, or null. */
    public static BlockHitResult block(Player player, double range) {
        HitResult hit = pick(player, range, false);
        return hit instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK ? b : null;
    }

    /** Where the crosshair ray stops (a block, a creature, or the end of the range). */
    public static Vec3 point(Player player, double range) {
        return pick(player, range, true).getLocation();
    }

    public static HitResult pick(Player player, double range, boolean entities) {
        Vec3 from = player.getEyePosition();
        Vec3 to = from.add(player.getLookAngle().scale(range));
        BlockHitResult block = player.level().clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (block.getType() != HitResult.Type.MISS) {
            to = block.getLocation();
        }
        if (entities) {
            EntityHitResult hit = ProjectileUtil.getEntityHitResult(player.level(), player, from, to, new AABB(from, to).inflate(1.0),
                    e -> e.isAlive() && !e.isSpectator() && e != player && (e instanceof LivingEntity || e instanceof PartEntity<?>));
            if (hit != null) {
                return hit;
            }
        }
        return block;
    }
}
