package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.entity.EraseState;
import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

/**
 * Erased creatures stop ticking on both sides: no vanilla death fall, no death animation,
 * no movement. They stay frozen where the beam hit them while the erase effect plays.
 * guardEntityTick is the single entry point both levels use to tick every entity.
 */
@Mixin(Level.class)
public abstract class LevelMixin {
    @Redirect(method = "guardEntityTick", at = @At(value = "INVOKE", target = "Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V"))
    private void rangi$entityWrites(Consumer<Entity> ticker, Object value) {
        Entity entity = (Entity) value;
        LimboProtection.push(entity);
        try { ticker.accept(entity); } finally { LimboProtection.pop(); }
    }

    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z", at = @At("HEAD"), cancellable = true)
    private void rangi$protectWrite(BlockPos pos, BlockState state, int flags, int recursion, CallbackInfoReturnable<Boolean> ci) {
        Level level = (Level) (Object) this;
        BlockState before = level.getBlockState(pos);
        if (!LimboProtection.allowWrite(level, pos, before, state)
                || !io.github.miguellopesdel.rangi.germination.AncestralLife.allowSeedWrite(level, pos, before, state, LimboProtection.actor())) ci.setReturnValue(false);
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void rangi$protectDestruction(BlockPos pos, boolean drops, Entity entity, int recursion, CallbackInfoReturnable<Boolean> ci) {
        Level level = (Level) (Object) this;
        Entity actor = entity == null ? LimboProtection.actor() : entity;
        if (!LimboProtection.allowed(level, pos, actor)
                || !io.github.miguellopesdel.rangi.germination.AncestralLife.allowSeedRemoval(level, pos, actor)) ci.setReturnValue(false);
    }

    /**
     * A player someone is actually playing: logged into the server, moved by their own client.
     * Players that mods make and drive with their own code (fighting NPCs built as server players)
     * are held like any creature, since no client would stop them.
     */
    private static boolean playedByClient(LivingEntity living) {
        if (!(living instanceof Player player)) return false;
        if (!(player instanceof net.minecraft.server.level.ServerPlayer server)) return true; // client side: left to the client
        return server.server.getPlayerList().getPlayer(server.getUUID()) == server;
    }

    @Inject(method = "guardEntityTick", at = @At("HEAD"), cancellable = true)
    private void rangi$freezeErased(Consumer<Entity> ticker, Entity entity, CallbackInfo ci) {
        if (entity instanceof LivingEntity living && !playedByClient(living) && EraseState.isErasing(living)) {
            EraseState.tickFrozen(living);
            ci.cancel();
        }
        // A body wholly of stone, or with a stone head, does nothing: no AI, no movement, no
        // regeneration, no abilities, whatever its own code would do (a boss's laser included).
        // (Players someone is playing are held by PetrifyEvents instead; a statue that dies still gets to die.)
        if (entity instanceof LivingEntity living && !playedByClient(living) && living.isAlive()
                && io.github.miguellopesdel.rangi.petrify.Petrify.isHelpless(living)) {
            living.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            living.setOldPosAndRot();
            living.yBodyRotO = living.yBodyRot;
            living.yHeadRotO = living.yHeadRot;
            ci.cancel();
        }
    }
}
