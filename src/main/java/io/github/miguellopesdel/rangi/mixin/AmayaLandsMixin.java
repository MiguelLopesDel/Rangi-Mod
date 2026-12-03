package io.github.miguellopesdel.rangi.mixin;

import io.github.miguellopesdel.rangi.mistress.wild.AmayaBiome;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.stream.Stream;

/**
 * Her lands in the overworld: where the overworld's biome source answers, a point inside one of them gets her biome
 * (see {@link AmayaBiome#instead}). Only the overworld's own preset is touched, never the nether or another source.
 */
@Mixin(MultiNoiseBiomeSource.class)
public abstract class AmayaLandsMixin {
    @Unique
    private Boolean rangi$overworld;

    @Unique
    private boolean rangi$isOverworld() {
        Boolean known = rangi$overworld;
        if (known == null) {
            known = ((MultiNoiseBiomeSource) (Object) this).stable(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
            rangi$overworld = known;
        }
        return known;
    }

    @Inject(method = "getNoiseBiome(IIILnet/minecraft/world/level/biome/Climate$Sampler;)Lnet/minecraft/core/Holder;",
            at = @At("RETURN"), cancellable = true)
    private void rangi$herLands(int x, int y, int z, Climate.Sampler sampler, CallbackInfoReturnable<Holder<Biome>> cir) {
        if (!rangi$isOverworld()) return;
        Holder<Biome> hers = AmayaBiome.instead((MultiNoiseBiomeSource) (Object) this, sampler, x, z, cir.getReturnValue());
        if (hers != null) cir.setReturnValue(hers);
    }

    @Inject(method = "collectPossibleBiomes", at = @At("RETURN"), cancellable = true)
    private void rangi$herBiomeIsPossible(CallbackInfoReturnable<Stream<Holder<Biome>>> cir) {
        Holder<Biome> hers = AmayaBiome.holder();
        if (hers != null && rangi$isOverworld()) cir.setReturnValue(Stream.concat(cir.getReturnValue(), Stream.of(hers)));
    }
}
