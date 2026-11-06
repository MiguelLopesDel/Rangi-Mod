package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.client.ClientEyeEffects;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Local night: only the client's view of the time changes, the world clock is untouched. */
@Mixin(ClientLevel.ClientLevelData.class)
public abstract class ClientLevelDataMixin {
    @Inject(method = "getDayTime", at = @At("RETURN"), cancellable = true)
    private void rangi$cosmicNight(CallbackInfoReturnable<Long> cir) {
        cir.setReturnValue(io.github.miguellopesdel.rangi.client.ClientFirmament.adjustDayTime(ClientEyeEffects.adjustDayTime(cir.getReturnValue())));
    }
}
