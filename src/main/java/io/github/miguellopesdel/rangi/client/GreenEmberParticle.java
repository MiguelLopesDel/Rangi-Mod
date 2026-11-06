package io.github.miguellopesdel.rangi.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;

/** Tiny glowing ember thrown up by the flames: fast, wandering, flickering. */
public class GreenEmberParticle extends TextureSheetParticle {
    private final float flicker;

    protected GreenEmberParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz,
                                 SpriteSet sprites) {
        super(level, x, y, z, 0.0, 0.0, 0.0);
        this.xd = dx;
        this.yd = dy;
        this.zd = dz;
        this.lifetime = 20 + random.nextInt(25);
        this.quadSize = 0.035F + random.nextFloat() * 0.04F;
        this.flicker = random.nextFloat() * Mth.TWO_PI;
        this.hasPhysics = false;
        this.gravity = 0.0F;
        pickSprite(sprites);
    }

    @Override
    public void tick() {
        super.tick();
        if (removed) {
            return;
        }
        yd = yd * 0.97 + 0.002;
        xd = xd * 0.95 + (random.nextFloat() - 0.5F) * 0.01;
        zd = zd * 0.95 + (random.nextFloat() - 0.5F) * 0.01;
        float life = (float) age / lifetime;
        alpha = (1.0F - life) * (0.6F + 0.4F * Mth.sin(age * 1.3F + flicker));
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
            return new GreenEmberParticle(level, x, y, z, dx, dy, dz, sprites);
        }
    }
}
