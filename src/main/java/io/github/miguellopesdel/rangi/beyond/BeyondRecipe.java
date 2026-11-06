package io.github.miguellopesdel.rangi.beyond;

import com.mojang.datafixers.util.Pair;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Kind;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Place;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.world.level.levelgen.VerticalAnchor;
import net.minecraftforge.common.Tags;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * How a world of the beyond is made, on the server: the shape of its land (one of the game's
 * own terrain shapes), what it is made of, its ground cover and its seas, which biomes grow on it,
 * and what lives there. The kind sets the theme; the place's seed varies it; a twisted world
 * takes its blocks and biomes from anything loaded.
 */
final class BeyondRecipe {
    private BeyondRecipe() {
    }

    /** The seed its terrain grows from. */
    static long terrainSeed(Place p) {
        return BeyondAtlas.mix(p.seed() ^ 0x7E44A1L);
    }

    private record Palette(ResourceKey<NoiseGeneratorSettings> shape, BlockState stone, BlockState top, BlockState under, BlockState fluid, int sea) { }

    static ChunkGenerator generator(RegistryAccess access, long atlas, Place p) {
        if (BeyondRealms.special(p)) {
            return new BeyondRealmGenerator(access.registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.THE_VOID), atlas, p.cx(), p.cz());
        }
        RandomSource r = RandomSource.create(p.seed() ^ 0x5EA1EDL);
        Palette palette = palette(p, r);
        Registry<NoiseGeneratorSettings> shapes = access.registryOrThrow(Registries.NOISE_SETTINGS);
        NoiseGeneratorSettings base = shapes.getOrThrow(palette.shape());
        boolean grounded = palette.shape() == NoiseGeneratorSettings.OVERWORLD || palette.shape() == NoiseGeneratorSettings.LARGE_BIOMES
                || palette.shape() == NoiseGeneratorSettings.AMPLIFIED;
        boolean ores = palette.stone().is(Blocks.STONE);
        NoiseGeneratorSettings settings = new NoiseGeneratorSettings(base.noiseSettings(), palette.stone(), palette.fluid(), base.noiseRouter(),
                surface(palette, grounded), base.spawnTarget(), palette.sea(), false, base.aquifersEnabled(), ores, base.useLegacyRandomSource());
        List<Holder<Biome>> biomes = biomes(access, p, r);
        List<Pair<Climate.ParameterPoint, Holder<Biome>>> points = new ArrayList<>();
        Climate.Parameter any = Climate.Parameter.span(-2, 2);
        for (Holder<Biome> b : biomes) {
            // each biome its own spot of warmth and wetness: the land is split among them by those alone
            points.add(Pair.of(Climate.parameters(Climate.Parameter.point(r.nextFloat() * 2 - 1), Climate.Parameter.point(r.nextFloat() * 2 - 1),
                    any, any, any, any, 0), b));
        }
        MultiNoiseBiomeSource source = MultiNoiseBiomeSource.createFromList(new Climate.ParameterList<>(points));
        return new BeyondChunkGenerator(source, Holder.direct(settings), atlas, p.cx(), p.cz());
    }

    /** A floor of bedrock, the ground cover on top, and what lies just under it. */
    private static SurfaceRules.RuleSource surface(Palette palette, boolean grounded) {
        SurfaceRules.RuleSource floor = SurfaceRules.ifTrue(
                SurfaceRules.verticalGradient("rangi:beyond_floor", VerticalAnchor.bottom(), VerticalAnchor.aboveBottom(5)),
                SurfaceRules.state(Blocks.BEDROCK.defaultBlockState()));
        SurfaceRules.RuleSource cover = SurfaceRules.sequence(
                SurfaceRules.ifTrue(SurfaceRules.ON_FLOOR, SurfaceRules.ifTrue(SurfaceRules.waterBlockCheck(-1, 0), SurfaceRules.state(palette.top()))),
                SurfaceRules.ifTrue(SurfaceRules.ON_FLOOR, SurfaceRules.state(palette.under())),
                SurfaceRules.ifTrue(SurfaceRules.UNDER_FLOOR, SurfaceRules.state(palette.under())));
        // on land shaped like ours, cover only the surface, not every cave floor
        return SurfaceRules.sequence(floor, grounded ? SurfaceRules.ifTrue(SurfaceRules.abovePreliminarySurface(), cover) : cover);
    }

    private static Palette palette(Place p, RandomSource r) {
        BlockState water = Blocks.WATER.defaultBlockState(), lava = Blocks.LAVA.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
        if (p.bizarre()) {
            List<Block> any = BeyondPieces.anyBlocks();
            List<ResourceKey<NoiseGeneratorSettings>> shapes = List.of(NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.AMPLIFIED,
                    NoiseGeneratorSettings.LARGE_BIOMES, NoiseGeneratorSettings.FLOATING_ISLANDS, NoiseGeneratorSettings.CAVES,
                    NoiseGeneratorSettings.END, NoiseGeneratorSettings.NETHER);
            BlockState[] fluids = {water, lava, air};
            return new Palette(shapes.get(r.nextInt(shapes.size())), any.get(r.nextInt(any.size())).defaultBlockState(),
                    any.get(r.nextInt(any.size())).defaultBlockState(), any.get(r.nextInt(any.size())).defaultBlockState(),
                    fluids[r.nextInt(fluids.length)], 20 + r.nextInt(70));
        }
        return switch (p.kind()) {
            case TERRA -> new Palette(oneOf(r, NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.LARGE_BIOMES, NoiseGeneratorSettings.AMPLIFIED),
                    st(Blocks.STONE), st(Blocks.GRASS_BLOCK), st(Blocks.DIRT), water, 63);
            case GAS -> new Palette(NoiseGeneratorSettings.FLOATING_ISLANDS, pick(r, Blocks.CLAY, Blocks.MOSS_BLOCK, Blocks.WHITE_TERRACOTTA, Blocks.PRISMARINE, Blocks.LIGHT_BLUE_TERRACOTTA),
                    pick(r, Blocks.MOSS_BLOCK, Blocks.CLAY, Blocks.WHITE_CONCRETE), pick(r, Blocks.CLAY, Blocks.CALCITE), water, 0);
            case ICE -> new Palette(oneOf(r, NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.AMPLIFIED),
                    pick(r, Blocks.PACKED_ICE, Blocks.CALCITE, Blocks.STONE), st(Blocks.SNOW_BLOCK), st(Blocks.PACKED_ICE), water, 63);
            case LAVA -> new Palette(oneOf(r, NoiseGeneratorSettings.AMPLIFIED, NoiseGeneratorSettings.OVERWORLD),
                    pick(r, Blocks.BASALT, Blocks.BLACKSTONE, Blocks.SMOOTH_BASALT), pick(r, Blocks.MAGMA_BLOCK, Blocks.BLACKSTONE, Blocks.NETHERRACK),
                    st(Blocks.BASALT), lava, 50 + r.nextInt(40));
            case MOON -> new Palette(oneOf(r, NoiseGeneratorSettings.END, NoiseGeneratorSettings.OVERWORLD),
                    pick(r, Blocks.END_STONE, Blocks.TUFF, Blocks.SMOOTH_BASALT, Blocks.CALCITE, Blocks.ANDESITE),
                    pick(r, Blocks.WHITE_CONCRETE, Blocks.LIGHT_GRAY_CONCRETE, Blocks.TUFF, Blocks.CALCITE), pick(r, Blocks.TUFF, Blocks.ANDESITE), air, -64);
            case MARS -> new Palette(oneOf(r, NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.AMPLIFIED),
                    pick(r, Blocks.RED_SANDSTONE, Blocks.TERRACOTTA, Blocks.ORANGE_TERRACOTTA), st(Blocks.RED_SAND), st(Blocks.RED_SANDSTONE), air, -64);
            case RINGED -> new Palette(NoiseGeneratorSettings.AMPLIFIED, pick(r, Blocks.AMETHYST_BLOCK, Blocks.CALCITE, Blocks.PURPUR_BLOCK),
                    pick(r, Blocks.AMETHYST_BLOCK, Blocks.PURPLE_CONCRETE), st(Blocks.CALCITE), water, 40);
            case EYE -> new Palette(NoiseGeneratorSettings.OVERWORLD, pick(r, Blocks.NETHER_WART_BLOCK, Blocks.NETHERRACK, Blocks.RED_TERRACOTTA),
                    pick(r, Blocks.CRIMSON_NYLIUM, Blocks.NETHER_WART_BLOCK), st(Blocks.NETHERRACK), water, 55);
            case HOLE -> new Palette(oneOf(r, NoiseGeneratorSettings.END, NoiseGeneratorSettings.FLOATING_ISLANDS),
                    pick(r, Blocks.OBSIDIAN, Blocks.BLACKSTONE, Blocks.BLACK_CONCRETE), pick(r, Blocks.CRYING_OBSIDIAN, Blocks.BLACK_CONCRETE), st(Blocks.OBSIDIAN), air, -64);
            case TESSERACT -> new Palette(NoiseGeneratorSettings.FLOATING_ISLANDS, pick(r, Blocks.WHITE_CONCRETE, Blocks.LIGHT_BLUE_CONCRETE, Blocks.QUARTZ_BLOCK, Blocks.SMOOTH_QUARTZ),
                    pick(r, Blocks.QUARTZ_BRICKS, Blocks.WHITE_CONCRETE, Blocks.CYAN_CONCRETE), st(Blocks.SMOOTH_QUARTZ), water, 0);
            case TREE -> new Palette(oneOf(r, NoiseGeneratorSettings.FLOATING_ISLANDS, NoiseGeneratorSettings.OVERWORLD),
                    st(Blocks.STONE), st(Blocks.GRASS_BLOCK), st(Blocks.DIRT), water, 40);
            case CHAINS -> new Palette(NoiseGeneratorSettings.AMPLIFIED, pick(r, Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE, Blocks.POLISHED_BLACKSTONE),
                    pick(r, Blocks.DEEPSLATE_TILES, Blocks.POLISHED_DEEPSLATE), st(Blocks.DEEPSLATE), lava, -32);
            case SKELETON -> new Palette(NoiseGeneratorSettings.OVERWORLD, pick(r, Blocks.SANDSTONE, Blocks.SMOOTH_SANDSTONE),
                    pick(r, Blocks.SAND, Blocks.SMOOTH_SANDSTONE), st(Blocks.SANDSTONE), water, 30);
            case RUINS -> new Palette(oneOf(r, NoiseGeneratorSettings.LARGE_BIOMES, NoiseGeneratorSettings.OVERWORLD),
                    pick(r, Blocks.DEEPSLATE, Blocks.STONE), pick(r, Blocks.MOSS_BLOCK, Blocks.GRASS_BLOCK), st(Blocks.DIRT), water, 63);
        };
    }

    // ------------------------------------------------------------------ biomes

    private static List<Holder<Biome>> biomes(RegistryAccess access, Place p, RandomSource r) {
        Registry<Biome> registry = access.registryOrThrow(Registries.BIOME);
        Predicate<Holder<Biome>> fits;
        if (p.bizarre()) {
            fits = h -> true;
        } else {
            fits = switch (p.kind()) {
                case TERRA, RINGED, RUINS -> is(BiomeTags.IS_OVERWORLD);
                case GAS -> h -> h.is(BiomeTags.IS_OVERWORLD) && h.value().getBaseTemperature() >= 0.7F && h.value().hasPrecipitation();
                case ICE -> h -> h.is(BiomeTags.IS_OVERWORLD) && h.value().getBaseTemperature() < 0.15F;
                case LAVA, EYE -> is(BiomeTags.IS_NETHER);
                case MARS -> h -> h.is(BiomeTags.IS_BADLANDS) || h.is(Biomes.DESERT);
                case MOON -> is(BiomeTags.IS_END);
                case HOLE -> h -> h.is(BiomeTags.IS_END) || h.is(Biomes.DEEP_DARK);
                case TESSERACT -> h -> true;
                case TREE -> h -> h.is(BiomeTags.IS_FOREST) || h.is(BiomeTags.IS_JUNGLE) || h.is(BiomeTags.IS_TAIGA);
                case CHAINS -> h -> h.is(BiomeTags.IS_NETHER) || h.is(Biomes.DEEP_DARK);
                case SKELETON -> h -> (h.is(BiomeTags.IS_OVERWORLD) && h.value().getBaseTemperature() >= 1.5F) || h.is(Biomes.SOUL_SAND_VALLEY);
            };
        }
        List<Holder<Biome>> pool = new ArrayList<>(registry.holders()
                .filter(h -> !h.key().location().getNamespace().equals(Rangi.MOD_ID) && !h.is(Biomes.THE_VOID))
                .filter(fits::test)
                .sorted(Comparator.comparing(h -> h.key().location().toString()))
                .<Holder<Biome>>map(h -> h)
                .toList());
        List<Holder<Biome>> out = new ArrayList<>();
        int want = 3 + r.nextInt(5);
        while (!pool.isEmpty() && out.size() < want) out.add(pool.remove(r.nextInt(pool.size())));
        if (out.isEmpty()) out.add(registry.getHolderOrThrow(Biomes.PLAINS));
        return out;
    }

    private static Predicate<Holder<Biome>> is(TagKey<Biome> tag) {
        return h -> h.is(tag);
    }

    // ------------------------------------------------------------------ life

    /**
     * What lives there: a handful of creatures and monsters drawn from everything loaded (bosses,
     * the very large and this mod's own left out). The dark worlds keep only monsters.
     */
    static List<EntityType<?>> roster(Place p) {
        RandomSource r = RandomSource.create(p.seed() ^ 0x11FEL);
        boolean dark = !p.bizarre() && (p.kind() == Kind.HOLE || p.kind() == Kind.CHAINS || p.kind() == Kind.RUINS || p.kind() == Kind.EYE);
        List<EntityType<?>> pool = new ArrayList<>();
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            MobCategory c = type.getCategory();
            if (c != MobCategory.MONSTER && (dark || c != MobCategory.CREATURE)) continue;
            if (type.is(Tags.EntityTypes.BOSSES) || !type.canSummon() || type.getWidth() > 3.5F) continue;
            if (BuiltInRegistries.ENTITY_TYPE.getKey(type).getNamespace().equals(Rangi.MOD_ID)) continue;
            pool.add(type);
        }
        pool.sort(Comparator.comparing(t -> BuiltInRegistries.ENTITY_TYPE.getKey(t).toString()));
        List<EntityType<?>> out = new ArrayList<>();
        int want = 5 + r.nextInt(5);
        while (!pool.isEmpty() && out.size() < want) out.add(pool.remove(r.nextInt(pool.size())));
        return out;
    }

    // ------------------------------------------------------------------ helpers

    @SafeVarargs
    private static <T> T oneOf(RandomSource r, T... options) {
        return options[r.nextInt(options.length)];
    }

    private static BlockState pick(RandomSource r, Block... blocks) {
        return blocks[r.nextInt(blocks.length)].defaultBlockState();
    }

    private static BlockState st(Block block) {
        return block.defaultBlockState();
    }
}
