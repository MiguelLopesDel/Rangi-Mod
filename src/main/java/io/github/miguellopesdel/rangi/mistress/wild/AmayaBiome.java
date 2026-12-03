package io.github.miguellopesdel.rangi.mistress.wild;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Her biome in the overworld's generation. The overworld's biome source knows nothing of registries or seeds, so
 * both are taken when the server starts, before any chunk is made; until then (and with no server) nothing changes.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class AmayaBiome {
    public static final ResourceKey<Biome> KEY = ResourceKey.create(Registries.BIOME, Rangi.id("shadow_vale"));

    private static volatile Holder<Biome> biome;
    private static volatile long seed;
    /** The overworld's own answer to "is this dry land?", taken from its biome source the first time it is asked. */
    private static volatile AmayaLands.Ground ground;
    /** Each cell's land, worked out once per world (a handful of cells is all a game ever visits). */
    private static final java.util.concurrent.ConcurrentHashMap<Long, AmayaLands.Site> SITES = new java.util.concurrent.ConcurrentHashMap<>();
    private static final AmayaLands.Sites CACHED = (cx, cz) -> SITES.computeIfAbsent(cx << 32 ^ (cz & 0xFFFFFFFFL),
            k -> AmayaLands.site(seed, cx, cz, ground != null ? ground : AmayaLands.Ground.ANY));

    private AmayaBiome() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void starting(ServerAboutToStartEvent event) {
        seed = event.getServer().getWorldData().worldGenOptions().seed();
        ground = null;
        SITES.clear();
        biome = null;
        if (!io.github.miguellopesdel.rangi.mistress.mind.MindConfig.LANDS.get()) return; // feature flag: no lands at all
        biome = event.getServer().registryAccess().registryOrThrow(Registries.BIOME).getHolder(KEY).orElse(null);
        if (biome == null) Rangi.LOGGER.warn("Her biome {} is missing; her lands will not appear", KEY.location());
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        biome = null;
        ground = null;
        SITES.clear();
    }

    /** Her biome, or null while no server has started. */
    public static Holder<Biome> holder() {
        return biome;
    }

    /**
     * What the overworld places at these quart coordinates (4 blocks a step) instead of {@code beneath}, or null to keep
     * it. Seas, rivers, shores and the cave biomes are kept, so her land follows the coast and leaves the deep alone.
     */
    public static Holder<Biome> instead(net.minecraft.world.level.biome.MultiNoiseBiomeSource source,
                                        net.minecraft.world.level.biome.Climate.Sampler sampler,
                                        int quartX, int quartZ, Holder<Biome> beneath) {
        Holder<Biome> hers = biome;
        if (hers == null || beneath == null) return null;
        if (ground == null) ground = ground(source, sampler);
        if (!AmayaLands.inside(seed, CACHED, (quartX << 2) + 2, (quartZ << 2) + 2)) return null;
        if (wet(beneath) || beneath.is(Biomes.LUSH_CAVES) || beneath.is(Biomes.DRIPSTONE_CAVES) || beneath.is(Biomes.DEEP_DARK)) {
            return null;
        }
        return hers;
    }

    private static boolean wet(Holder<Biome> b) {
        return b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_RIVER) || b.is(BiomeTags.IS_BEACH);
    }

    /**
     * Dry land at sea level as the overworld's source decides it. It asks through the climate point, the one way
     * of asking that her mixin does not answer, so this never sees her own biome or calls back into itself.
     */
    private static AmayaLands.Ground ground(net.minecraft.world.level.biome.MultiNoiseBiomeSource source,
                                            net.minecraft.world.level.biome.Climate.Sampler sampler) {
        int seaQuart = net.minecraft.core.QuartPos.fromBlock(63);
        return (x, z) -> !wet(source.getNoiseBiome(sampler.sample(net.minecraft.core.QuartPos.fromBlock((int) x), seaQuart,
                net.minecraft.core.QuartPos.fromBlock((int) z))));
    }

    /** Her lands in this world, the overworld's ground known (asked of its generator if no chunk has been made yet). */
    public static AmayaLands.Sites sites(net.minecraft.server.level.ServerLevel overworld) {
        if (ground == null && overworld.getChunkSource().getGenerator().getBiomeSource()
                instanceof net.minecraft.world.level.biome.MultiNoiseBiomeSource source) {
            ground = ground(source, overworld.getChunkSource().randomState().sampler());
        }
        return CACHED;
    }

    /** Whether this block column lies in one of her lands (never while they are switched off, or her biome is missing). */
    public static boolean inside(net.minecraft.server.level.ServerLevel overworld, double x, double z) {
        return biome != null && AmayaLands.inside(seed, sites(overworld), x, z);
    }

    /**
     * {@code /rangi amaya lands} (operators): the nearest of her lands, how far, and what the overworld's generation
     * says lies at its centre, asked of the biome source directly, so no chunk is loaded.
     */
    @SubscribeEvent
    public static void commands(net.minecraftforge.event.RegisterCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("rangi")
                .then(net.minecraft.commands.Commands.literal("amaya")
                        .then(net.minecraft.commands.Commands.literal("lands")
                                .requires(source -> source.hasPermission(2))
                                .executes(ctx -> {
                                    var source = ctx.getSource();
                                    var pos = source.getPosition();
                                    var overworld = source.getServer().overworld();
                                    AmayaLands.Site site = AmayaLands.nearest(sites(overworld), pos.x, pos.z);
                                    Holder<Biome> there = overworld.getUncachedNoiseBiome((int) (site.x() >> 2), 16, (int) (site.z() >> 2));
                                    String name = there.unwrapKey().map(k -> k.location().toString()).orElse("?");
                                    source.sendSuccess(() -> net.minecraft.network.chat.Component.translatable(
                                            "rangi.command.amaya_lands", site.x(), site.z(),
                                            (long) site.distance(pos.x, pos.z), name), false);
                                    return 1;
                                }))));
    }

    /** The world's seed, as her lands use it. */
    public static long seed() {
        return seed;
    }
}
