package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.limbo.LimboProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Carries the authenticated player through item callbacks and their nested block writes. */
@Mixin(ServerPlayerGameMode.class)
public abstract class LimboGameModeMixin {
    @Shadow @Final protected ServerPlayer player;
    @Inject(method = "destroyBlock", at = @At("HEAD"))
    private void rangi$beginBreak(BlockPos pos, CallbackInfoReturnable<Boolean> ci) { LimboProtection.push(player); }
    @Inject(method = "destroyBlock", at = @At("RETURN"))
    private void rangi$endBreak(BlockPos pos, CallbackInfoReturnable<Boolean> ci) { LimboProtection.pop(); }
    @Inject(method = "useItem", at = @At("HEAD"))
    private void rangi$beginItem(ServerPlayer p, Level l, ItemStack s, InteractionHand h, CallbackInfoReturnable<InteractionResult> ci) { LimboProtection.push(player); }
    @Inject(method = "useItem", at = @At("RETURN"))
    private void rangi$endItem(ServerPlayer p, Level l, ItemStack s, InteractionHand h, CallbackInfoReturnable<InteractionResult> ci) { LimboProtection.pop(); }
    @Inject(method = "useItemOn", at = @At("HEAD"))
    private void rangi$beginUse(ServerPlayer p, Level l, ItemStack s, InteractionHand h, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> ci) { LimboProtection.push(player); }
    @Inject(method = "useItemOn", at = @At("RETURN"))
    private void rangi$endUse(ServerPlayer p, Level l, ItemStack s, InteractionHand h, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> ci) { LimboProtection.pop(); }
}
