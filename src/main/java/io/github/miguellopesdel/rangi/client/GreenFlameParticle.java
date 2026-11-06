package io.github.miguellopesdel.rangi.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;

/**
 * Neon green flame tongue: rises faster and faster, sways in a little turbulence, swells
 * then shrinks, slowly spins and cools from almost white to deep green. Its 8 frames go
 * from a full flame to a dying wisp over its life. Drawn additively so flames glow.
 */
public class GreenFlameParticle extends TextureSheetParticle {
    private final SpriteSet sprites;
    private final float baseSize;
    private final float sway;
    private final float spin;

    protected GreenFlameParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz,
                                 SpriteSet sprites) {
        super(level, x, y, z, 0.0, 0.0, 0.0);
        this.sprites = sprites;
        this.xd = dx;
        this.yd = dy;
        this.zd = dz;
        this.lifetime = 16 + random.nextInt(14);
        this.baseSize = 0.18F + random.nextFloat() * 0.22F;
        this.quadSize = baseSize;
        this.sway = random.nextFloat() * Mth.TWO_PI;
        this.spin = (random.nextFloat() - 0.5F) * 0.12F;
        this.roll = random.nextFloat() * Mth.TWO_PI;
        this.oRoll = roll;
        this.hasPhysics = false;
        this.gravity = 0.0F;
        setSpriteFromAge(sprites);
    }

    @Override
    public void tick() {
        super.tick();
        if (removed) {
            return;
        }
        setSpriteFromAge(sprites);
        float life = (float) age / lifetime;
        yd = yd * 0.98 + 0.004;                                     // buoyancy
        xd = xd * 0.9 + Mth.sin(age * 0.55F + sway) * 0.006;        // turbulence
        zd = zd * 0.9 + Mth.cos(age * 0.47F + sway) * 0.006;
        oRoll = roll;
        roll += spin;
        // swell during the first third, then shrink away
        quadSize = baseSize * (life < 0.3F ? 0.7F + life : 1.0F - (life - 0.3F) * 1.1F);
        // cools from white-green to deep green
        rCol = Mth.lerp(life, 1.0F, 0.25F);
        gCol = 1.0F;
        bCol = Mth.lerp(life, 0.95F, 0.3F);
        alpha = Mth.clamp((1.0F - life) * 1.6F, 0.0F, 1.0F);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return AdditiveParticles.SHEET;
    }

    @Override
    protected int getLightColor(float partialTick) {
        return 0xF000F0;
    }

    public record Provider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double dx, double dy, double dz) {
            return new GreenFlameParticle(level, x, y, z, dx, dy, dz, sprites);
        }
    }
}
