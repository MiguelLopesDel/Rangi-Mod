package io.github.miguellopesdel.rangi.mixin;

import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A player who respawns keeps their language. The game makes a new player object on respawn and copies much over,
 * but not the language the client told it on joining, and the client does not tell it again: the new object would
 * read as "en_us" until the player changes a setting, and Amaya would answer them in English.
 */
@Mixin(ServerPlayer.class)
public abstract class PlayerLanguageMixin {
    @Shadow
    private String language;

    @Inject(method = "restoreFrom", at = @At("TAIL"))
    private void rangi$keepLanguage(ServerPlayer that, boolean keepEverything, CallbackInfo ci) {
        this.language = that.getLanguage();
    }
}
