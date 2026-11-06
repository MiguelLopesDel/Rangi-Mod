package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.registry.ModFlora;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid=Rangi.MOD_ID,bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class FloraVisuals {
    @SubscribeEvent public static void colors(RegisterColorHandlersEvent.Block event){
        event.register((state,world,pos,index)->0x59BE65,ModFlora.LIVING_LEAVES.get());
        event.register((state,world,pos,index)->pos==null?0x59BE65:transcendent(pos,state.hasProperty(io.github.miguellopesdel.rangi.germination.AncestralBlocks.LIT)&&state.getValue(io.github.miguellopesdel.rangi.germination.AncestralBlocks.LIT)),ModFlora.ANCESTRAL_LEAVES.get());
    }
    /** The crown's colours drift across it, block by block: teal, emerald, gold and violet, brighter when lit. */
    private static final int[] CROWN={0x3FE0C8,0x59D47A,0xE8D16A,0xA77BFF,0x3FE0C8};
    static int transcendent(net.minecraft.core.BlockPos pos,boolean lit){
        double wave=(Math.sin(pos.getX()*.045)+Math.sin(pos.getZ()*.039+1.3)+Math.sin(pos.getY()*.06+pos.getX()*.02))/3*.5+.5; // 0..1
        double at=wave*(CROWN.length-1);int i=Math.min(CROWN.length-2,(int)at);double f=at-i;
        int a=CROWN[i],b=CROWN[i+1];
        int r=(int)((a>>16&255)*(1-f)+(b>>16&255)*f),g=(int)((a>>8&255)*(1-f)+(b>>8&255)*f),bl=(int)((a&255)*(1-f)+(b&255)*f);
        if(lit){r=Math.min(255,r+40);g=Math.min(255,g+40);bl=Math.min(255,bl+40);}
        return r<<16|g<<8|bl;
    }
    @SubscribeEvent public static void renderers(net.minecraftforge.client.event.EntityRenderersEvent.RegisterRenderers event){
        event.registerEntityRenderer(io.github.miguellopesdel.rangi.registry.ModEntities.ANCESTRAL_SPIRIT.get(),AncestralRenderer::new);
    }
    @SubscribeEvent public static void setup(FMLClientSetupEvent event){event.enqueueWork(()->{
        ItemBlockRenderTypes.setRenderLayer(ModFlora.LIVING_LEAVES.get(),RenderType.cutoutMipped());
        // ancestral leaves are opaque (solid layer): see AncestralBlocks.Leaves
        ItemBlockRenderTypes.setRenderLayer(ModFlora.ROOT_LADDER.get(),RenderType.cutout());
        ItemBlockRenderTypes.setRenderLayer(ModFlora.LIVING_BLOSSOM.get(),RenderType.cutout());
    });}
}
