package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.entity.ScanState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Creatures the caster's eye is scanning are outlined through walls; and, of those one's hands hold, the one looked at. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("RETURN"), cancellable = true)
    private void rangi$scanOutline(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue() && (ScanState.isScanned(entity.getId(), entity.level().getGameTime())
                || io.github.miguellopesdel.rangi.client.ClientGrasp.aimed(entity))) {
            cir.setReturnValue(true);
        }
    }
}
