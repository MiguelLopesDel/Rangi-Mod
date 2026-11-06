package io.github.miguellopesdel.rangi.beyond;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Kind;
import io.github.miguellopesdel.rangi.beyond.BeyondAtlas.Place;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * How a world of the beyond looks and weighs, drawn from its place alone (so the client needs
 * nothing sent): the colour of its day sky and of its haze, its suns, and its gravity.
 *
 * @param sky      the day sky (rgb)
 * @param fog      the haze at the horizon (rgb)
 * @param sun      the suns' colour (rgb)
 * @param suns     how many suns cross its sky
 * @param sunSize  how large they look
 * @param gravity  a multiple of the usual pull
 * @param type     which dimension type it is made with (day and night, scorched, or endless night)
 */
public record BeyondLook(int sky, int fog, int sun, int suns, float sunSize, float gravity, ResourceKey<DimensionType> type) {
    public static final ResourceKey<DimensionType> WORLD = type("beyond_world");
    public static final ResourceKey<DimensionType> HOT = type("beyond_hot");
    public static final ResourceKey<DimensionType> DARK = type("beyond_dark");

    private static ResourceKey<DimensionType> type(String name) {
        return ResourceKey.create(Registries.DIMENSION_TYPE, Rangi.id(name));
    }

    public static BeyondLook of(Place p) {
        RandomSource r = RandomSource.create(p.seed() ^ 0x10C0FFEEL);
        // hue, saturation and value of the day sky; the haze is the same, paler
        float hue, sat, val, gravity;
        ResourceKey<DimensionType> type = WORLD;
        switch (p.kind()) {
            case TERRA -> { hue = 0.56F; sat = 0.55F; val = 0.95F; gravity = 1.0F; }
            case GAS -> { hue = 0.09F; sat = 0.6F; val = 0.95F; gravity = 0.5F; }
            case ICE -> { hue = 0.5F; sat = 0.25F; val = 1.0F; gravity = 0.9F; }
            case LAVA -> { hue = 0.02F; sat = 0.85F; val = 0.55F; gravity = 1.2F; type = HOT; }
            case MOON -> { hue = 0.62F; sat = 0.3F; val = 0.08F; gravity = 0.3F; type = DARK; }
            case MARS -> { hue = 0.07F; sat = 0.55F; val = 0.85F; gravity = 0.6F; }
            case RINGED -> { hue = 0.76F; sat = 0.5F; val = 0.8F; gravity = 0.8F; }
            case EYE -> { hue = 0.96F; sat = 0.6F; val = 0.75F; gravity = 1.0F; }
            case HOLE -> { hue = 0.72F; sat = 0.7F; val = 0.12F; gravity = 0.4F; type = DARK; }
            // these two hang in the dark: their own light is all there is
            case TESSERACT -> { hue = 0.5F; sat = 0.7F; val = 0.3F; gravity = 0.7F; type = DARK; }
            case TREE -> { hue = 0.5F; sat = 0.45F; val = 0.3F; gravity = 0.8F; type = DARK; }
            case CHAINS -> { hue = 0.03F; sat = 0.2F; val = 0.25F; gravity = 1.3F; type = DARK; }
            case SKELETON -> { hue = 0.12F; sat = 0.45F; val = 0.8F; gravity = 1.0F; type = HOT; }
            case RUINS -> { hue = 0.7F; sat = 0.45F; val = 0.55F; gravity = 1.0F; }
            default -> { hue = 0.56F; sat = 0.5F; val = 0.9F; gravity = 1.0F; }
        }
        // no two worlds of a kind quite alike
        hue += (r.nextFloat() - 0.5F) * 0.08F;
        sat = Mth.clamp(sat + (r.nextFloat() - 0.5F) * 0.2F, 0, 1);
        gravity *= 0.85F + r.nextFloat() * 0.3F;
        if (p.bizarre()) {
            hue = r.nextFloat();
            sat = 0.4F + r.nextFloat() * 0.6F;
            val = 0.3F + r.nextFloat() * 0.7F;
            gravity = 0.25F + r.nextFloat() * 1.5F;
        }
        hue = hue - (float) Math.floor(hue);
        int sky = Mth.hsvToRgb(hue, sat, val);
        int fog = Mth.hsvToRgb(hue, sat * 0.6F, Math.min(1, val * 1.1F + 0.05F));
        float sunHue = r.nextFloat() < 0.6F ? 0.1F + r.nextFloat() * 0.06F : r.nextFloat();
        int sun = Mth.hsvToRgb(sunHue, 0.25F + r.nextFloat() * 0.5F, 1.0F);
        int suns = r.nextFloat() < 0.3F ? 2 : 1;
        float sunSize = 6 + r.nextFloat() * 14;
        if (p.kind() == Kind.HOLE) suns = 0; // what light there is falls into the hole
        return new BeyondLook(sky, fog, sun, suns, sunSize, gravity, type);
    }
}
