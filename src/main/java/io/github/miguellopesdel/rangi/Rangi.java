package io.github.miguellopesdel.rangi;

import com.mojang.logging.LogUtils;
import io.github.miguellopesdel.rangi.command.RangiCommand;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import io.github.miguellopesdel.rangi.registry.ModParticles;
import io.github.miguellopesdel.rangi.registry.ModSounds;
import io.github.miguellopesdel.rangi.registry.ModWorldHeart;
import io.github.miguellopesdel.rangi.registry.ModWorldgen;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

@Mod(Rangi.MOD_ID)
public final class Rangi {
    public static final String MOD_ID = "rangi";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Rangi(FMLJavaModLoadingContext context) {
        IEventBus modBus = context.getModEventBus();
        io.github.miguellopesdel.rangi.impact.Impacts.init(); // (its world rule known before any world is)
        ModEntities.ENTITIES.register(modBus);
        io.github.miguellopesdel.rangi.registry.ModFlora.BLOCKS.register(modBus);
        io.github.miguellopesdel.rangi.registry.ModFlora.ITEMS.register(modBus);
        ModSounds.SOUNDS.register(modBus);
        ModParticles.PARTICLES.register(modBus);
        ModWorldgen.CHUNK_GENERATORS.register(modBus);
        ModWorldHeart.BLOCKS.register(modBus);
        ModWorldHeart.ITEMS.register(modBus);
        io.github.miguellopesdel.rangi.registry.ModShrine.BLOCKS.register(modBus);
        io.github.miguellopesdel.rangi.registry.ModShrine.ITEMS.register(modBus);
        io.github.miguellopesdel.rangi.gift.ModGifts.ITEMS.register(modBus);
        io.github.miguellopesdel.rangi.arms.CrushedBundle.ITEMS.register(modBus);
        io.github.miguellopesdel.rangi.registry.ModShrine.BLOCK_ENTITIES.register(modBus);
        io.github.miguellopesdel.rangi.registry.ModShrine.STRUCTURE_TYPES.register(modBus);
        io.github.miguellopesdel.rangi.registry.ModShrine.PIECES.register(modBus);
        io.github.miguellopesdel.rangi.metreas.DivinePlates.ITEMS.register(modBus);
        io.github.miguellopesdel.rangi.metreas.MetreasItems.ITEMS.register(modBus);
        modBus.addListener(Rangi::creativeTabs);
        io.github.miguellopesdel.rangi.registry.ModMenus.MENUS.register(modBus);
        modBus.addListener(this::commonSetup);
        context.registerConfig(net.minecraftforge.fml.config.ModConfig.Type.COMMON,
                io.github.miguellopesdel.rangi.mistress.mind.MindConfig.SPEC, "rangi-amaya.toml");
        MinecraftForge.EVENT_BUS.addListener(RangiCommand::register);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(RangiNetwork::register);
    }

    private static void creativeTabs(net.minecraftforge.event.BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == net.minecraft.world.item.CreativeModeTabs.COLORED_BLOCKS) {
            event.accept(ModWorldHeart.SOLID_LIGHT_ITEM);
        }
        if (event.getTabKey() == net.minecraft.world.item.CreativeModeTabs.COMBAT) {
            for (var plate : io.github.miguellopesdel.rangi.metreas.DivinePlates.ITEMS.getEntries()) event.accept(plate);
            event.accept(io.github.miguellopesdel.rangi.metreas.MetreasItems.TENENTE);
        }
        if (event.getTabKey() == net.minecraft.world.item.CreativeModeTabs.SPAWN_EGGS) {
            event.accept(io.github.miguellopesdel.rangi.metreas.MetreasItems.METREAS_SPAWN_EGG);
        }
        if (event.getTabKey() == net.minecraft.world.item.CreativeModeTabs.INGREDIENTS) {
            event.accept(io.github.miguellopesdel.rangi.registry.ModShrine.BLACK_SOUL_FRAGMENT);
            event.accept(io.github.miguellopesdel.rangi.registry.ModFlora.PRIMORDIAL_FRUIT);
            event.accept(io.github.miguellopesdel.rangi.registry.ModFlora.WORLD_NECTAR);
            for (var gift : io.github.miguellopesdel.rangi.gift.ModGifts.ITEMS.getEntries()) event.accept(gift);
        }
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
