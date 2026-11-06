package io.github.miguellopesdel.rangi.germination;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
@Mod.EventBusSubscriber(modid=Rangi.MOD_ID,bus=Mod.EventBusSubscriber.Bus.MOD)
public final class AncestralAttributes {
    @SubscribeEvent public static void attributes(EntityAttributeCreationEvent event){event.put(ModEntities.ANCESTRAL_SPIRIT.get(),IronGolem.createAttributes().build());event.put(ModEntities.END_BEAST.get(),io.github.miguellopesdel.rangi.firmament.EndBeast.attributes().build());}
}
