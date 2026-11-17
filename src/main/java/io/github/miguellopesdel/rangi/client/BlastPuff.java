package io.github.miguellopesdel.rangi.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * One billow of a great impact's fireball and cloud: a big soft puff of smoke, glowing as it starts if it was made
 * hot (white, then yellow, orange, deep red) and cooling into dark smoke, rising as long as it is hot, swelling and
 * slowing as it goes, and fading at the last. Hundreds of them make the cloud, each cooling at its own pace.
 */
public final class BlastPuff extends TextureSheetParticle {
    /** The colours a hot billow cools through (by how much of its heat it has lost), and the smoke it ends as. */
    private static final float[][] HEAT = {{1, 0.98F, 0.9F}, {1, 0.85F, 0.45F}, {1, 0.5F, 0.15F}, {0.7F, 0.18F, 0.06F}, {0.22F, 0.19F, 0.17F}};
    private final float heat, cools, grows, start, smoke;
    private final double lift;

    /**
     * A billow at a place, going so fast, so big (blocks), lasting so long; hot (0 cold smoke to 1 white hot),
     * cooling over so many ticks; rising so strongly while hot; swelling by so much over its life; this grey once cold.
     */
    public BlastPuff(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, float size, int life,
                     float heat, float cools, double lift, float grows, float smoke) {
        super(level, x, y, z);
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.quadSize = size;
        this.start = size;
        this.lifetime = life;
        this.heat = heat;
        this.cools = Math.max(1, cools);
        this.lift = lift;
        this.grows = grows;
        this.smoke = smoke;
        this.hasPhysics = false;
        this.gravity = 0;
        this.friction = 0.94F;
        this.roll = this.oRoll = (float) (Math.random() * Math.PI * 2);
        // ParticleEngine registers its atlas with TextureManager, outside the model atlases.
        var atlas = (TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES);
        setSprite(atlas.getSprite(new ResourceLocation("minecraft", "big_smoke_" + level.random.nextInt(12))));
        colour();
    }

    /** How hot it still is (0 cold). */
    private float hot() {
        return heat * Math.max(0, 1 - age / cools);
    }

    private void colour() {
        float h = hot();
        if (h <= 0) {
            rCol = gCol = bCol = smoke;
            rCol *= 1.08F;
            bCol *= 0.92F;
        } else {
            float k = (1 - h) * (HEAT.length - 1);
            int i = Math.min(HEAT.length - 2, (int) k);
            float f = k - i;
            rCol = Mth.lerp(f, HEAT[i][0], HEAT[i + 1][0]);
            gCol = Mth.lerp(f, HEAT[i][1], HEAT[i + 1][1]);
            bCol = Mth.lerp(f, HEAT[i][2], HEAT[i + 1][2]);
        }
        float left = 1 - age / (float) lifetime;
        alpha = Math.min(0.92F, left * 3) * (0.75F + 0.25F * Math.min(1, hot() * 2));
    }

    @Override
    public void tick() {
        super.tick();
        // rising while hot, swelling as it goes, turning slowly
        yd += lift * hot();
        quadSize = start * (1 + grows * age / (float) lifetime);
        oRoll = roll;
        roll += 0.004F;
        colour();
    }

    @Override
    public int getLightColor(float partial) {
        // (its own light while it glows; lit as smoke is after)
        int glow = (int) (15 * Math.min(1, hot() * 1.5F + 0.35F));
        return glow << 20 | glow << 4;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    @Override
    public boolean shouldCull() {
        return true;
    }
}
