package io.github.miguellopesdel.rangi.firmament;

import com.mojang.authlib.GameProfile;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class FirmamentGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static FakePlayer caster(GameTestHelper h, String name) {
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        RangiPowers.set(p, true);
        BlockPos at = h.absolutePos(new BlockPos(1, 2, 1));
        p.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        p.setHealth(p.getMaxHealth());
        return p;
    }

    /** The bolt hurts and burns what stands where it falls; the meteor craters the ground and spares its caller. */
    @GameTest(template = "limbo_test_empty", batch = "revelation_powers", timeoutTicks = 100)
    public static void theSkyStrikesItsTargetsAndSparesItsCaller(GameTestHelper h) {
        FakePlayer p = caster(h, "firmament-caller");
        Zombie zombie = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(5, 2, 5));
        float before = zombie.getHealth();
        Firmament.strike(p, zombie.position(), false);
        check(zombie.getHealth() < before || !zombie.isAlive(), "The bolt did not hurt the zombie");
        check(zombie.getRemainingFireTicks() > 0 || !zombie.isAlive(), "The bolt did not set the zombie on fire");
        BlockPos ground = new BlockPos(5, 1, 2);
        h.setBlock(ground, Blocks.STONE);
        Vec3 at = Vec3.atBottomCenterOf(h.absolutePos(ground.above()));
        p.moveTo(at.x + 1, at.y, at.z);
        float hp = p.getHealth();
        Firmament.impact(h.getLevel(), p.getUUID(), at, 4);
        check(p.getHealth() >= hp, "The caller was hurt by its own meteor");
        // the crater is dug over the next ticks, from the impact outward
        h.succeedWhen(() -> {
            if (!h.getLevel().getBlockState(h.absolutePos(ground)).isAir()) {
                throw new net.minecraft.gametest.framework.GameTestAssertException("The meteor left the ground untouched");
            }
        });
    }
}
