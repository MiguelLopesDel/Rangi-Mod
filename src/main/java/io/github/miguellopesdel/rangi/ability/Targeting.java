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

    private static net.minecraft.world.level.chunk.ChunkAccess loadedChunk(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        if (level instanceof net.minecraft.server.level.ServerLevel server) {
            return server.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        }
        return level.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4,
                net.minecraft.world.level.chunk.ChunkStatus.FULL, false);
    }

    /** Clips against loaded terrain only; shape lookups cannot request new chunks. */
    public static BlockHitResult clip(net.minecraft.world.level.Level level, ClipContext context) {
        net.minecraft.world.level.BlockGetter loaded = new net.minecraft.world.level.BlockGetter() {
            @Override public net.minecraft.world.level.block.state.BlockState getBlockState(net.minecraft.core.BlockPos pos) {
                var chunk = loadedChunk(level, pos);
                return chunk == null ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
            }
            @Override public net.minecraft.world.level.material.FluidState getFluidState(net.minecraft.core.BlockPos pos) {
                return getBlockState(pos).getFluidState();
            }
            @Override public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(net.minecraft.core.BlockPos pos) {
                var chunk = loadedChunk(level, pos);
                return chunk == null ? null : chunk.getBlockEntity(pos);
            }
            @Override public int getHeight() { return level.getHeight(); }
            @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
        };
        return net.minecraft.world.level.BlockGetter.traverseBlocks(context.getFrom(), context.getTo(), context,
                (ray, pos) -> {
                    if (loadedChunk(level, pos) == null) {
                        Vec3 boundary = new AABB(pos).clip(ray.getFrom(), ray.getTo()).orElse(ray.getFrom());
                        return BlockHitResult.miss(boundary, net.minecraft.core.Direction.getNearest(
                                ray.getFrom().x - ray.getTo().x, ray.getFrom().y - ray.getTo().y,
                                ray.getFrom().z - ray.getTo().z), pos.immutable());
                    }
                    var state = loaded.getBlockState(pos);
                    var block = loaded.clipWithInteractionOverride(ray.getFrom(), ray.getTo(), pos,
                            ray.getBlockShape(state, loaded, pos), state);
                    var fluid = ray.getFluidShape(loaded.getFluidState(pos), loaded, pos)
                            .clip(ray.getFrom(), ray.getTo(), pos);
                    double blockDistance = block == null ? Double.MAX_VALUE : ray.getFrom().distanceToSqr(block.getLocation());
                    double fluidDistance = fluid == null ? Double.MAX_VALUE : ray.getFrom().distanceToSqr(fluid.getLocation());
                    return blockDistance <= fluidDistance ? block : fluid;
                }, ray -> BlockHitResult.miss(ray.getTo(), net.minecraft.core.Direction.getNearest(
                        ray.getFrom().x - ray.getTo().x, ray.getFrom().y - ray.getTo().y,
                        ray.getFrom().z - ray.getTo().z), net.minecraft.core.BlockPos.containing(ray.getTo())));
    }

    public static HitResult pick(Player player, double range, boolean entities) {
        Vec3 from = player.getEyePosition();
        Vec3 to = from.add(player.getLookAngle().scale(range));
        BlockHitResult block = clip(player.level(), new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        to = block.getLocation();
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
