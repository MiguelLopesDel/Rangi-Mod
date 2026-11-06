package io.github.miguellopesdel.rangi.client;
import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
@Mod.EventBusSubscriber(modid=Rangi.MOD_ID,value=Dist.CLIENT)
public final class AncestralFoodTooltip {
    @SubscribeEvent public static void tooltip(ItemTooltipEvent event){
        if(event.getItemStack().hasTag()&&event.getItemStack().getTag().contains("rangi:ancestral_potency"))event.getToolTip().add(Component.translatable("rangi.ancestral.food_power",event.getItemStack().getTag().getInt("rangi:ancestral_potency")).withStyle(ChatFormatting.LIGHT_PURPLE));
    }
}
