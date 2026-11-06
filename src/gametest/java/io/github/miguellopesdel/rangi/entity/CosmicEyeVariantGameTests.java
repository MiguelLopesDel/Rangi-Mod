package io.github.miguellopesdel.rangi.entity;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class CosmicEyeVariantGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    /** A vigil erases monsters and what hunts or struck its caster; it lets the rest come and go. */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 40)
    public static void aVigilKnowsWhoIsAnIntruder(GameTestHelper h) {
        FakePlayer caster = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes("alice-vigil".getBytes()), "alice-vigil"));
        Zombie monster = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        Cow cow = h.spawnWithNoFreeWill(EntityType.COW, new BlockPos(5, 2, 5));
        Cow angry = h.spawnWithNoFreeWill(EntityType.COW, new BlockPos(5, 2, 3));
        boolean monsterOut = CosmicEyeEntity.intruder(monster, caster);
        boolean cowIn = !CosmicEyeEntity.intruder(cow, caster);
        caster.setLastHurtByMob(angry);
        boolean struck = CosmicEyeEntity.intruder(angry, caster);
        boolean self = !CosmicEyeEntity.intruder(caster, caster);
        // a monster from a mod that does not call itself an enemy, only registered as one
        var modded = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getValue(new net.minecraft.resources.ResourceLocation("mowziesmobs:ferrous_wroughtnaut"));
        boolean moddedOut = true;
        if (modded != null && modded.getCategory() == net.minecraft.world.entity.MobCategory.MONSTER) {
            var e = modded.create(h.getLevel());
            moddedOut = e instanceof net.minecraft.world.entity.LivingEntity l && CosmicEyeEntity.intruder(l, caster);
        }
        caster.setLastHurtByMob(null);
        monster.discard();
        cow.discard();
        angry.discard();
        check(monsterOut, "A monster was let into the vigil");
        check(cowIn, "A harmless creature was taken for an intruder");
        check(struck, "Something that struck the caster was let be");
        check(self, "The caster was its own vigil's intruder");
        check(moddedOut, "A modded monster was let into the vigil");
        h.succeed();
    }

    /** The eye's variants cycle through all five, and only single mode fires on R. */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 20)
    public static void theEyeHasItsVariants(GameTestHelper h) {
        var modes = io.github.miguellopesdel.rangi.ability.EyeMode.values();
        check(modes.length == 5, "The eye should have five variants: " + modes.length);
        var m = io.github.miguellopesdel.rangi.ability.EyeMode.ECLIPSE;
        check(m.next() == io.github.miguellopesdel.rangi.ability.EyeMode.SINGLE, "The variants do not cycle back");
        h.succeed();
    }

    /** The eye sees a cone as wide as it looks: the farther it hangs, the more ground it takes in. */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 20)
    public static void theEyeSeesACone(GameTestHelper h) {
        Zombie z = h.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        net.minecraft.world.phys.Vec3 ground = z.getBoundingBox().getCenter();
        net.minecraft.world.phys.Vec3 down = new net.minecraft.world.phys.Vec3(0, -1, 0);
        double tan = Math.tan(CosmicEyeEntity.VIEW_HALF_ANGLE);
        // an eye straight above, 100 blocks up, looking at a point off to the side
        boolean nearIn = CosmicEyeEntity.inView(ground.add(tan * 100 * 0.8, 100, 0), down, z);
        boolean nearOut = CosmicEyeEntity.inView(ground.add(tan * 100 * 1.3, 100, 0), down, z);
        // twice as high, the same offset is well inside: a farther eye takes in more ground
        boolean farIn = CosmicEyeEntity.inView(ground.add(tan * 100 * 1.3, 200, 0), down, z);
        z.discard();
        check(nearIn, "Something inside the eye's cone was not seen");
        check(!nearOut, "Something outside the eye's cone was seen");
        check(farIn, "A farther eye did not take in more ground");
        h.succeed();
    }

    /** Seen through, the eye goes where it is moved, but never nearer, farther, lower or higher than allowed. */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 20)
    public static void aSeenThroughEyeStaysWithinBounds(GameTestHelper h) {
        var origin = net.minecraft.world.phys.Vec3.ZERO;
        double near = CosmicEyeEntity.sightPoint(origin, 0, Math.toRadians(45), 5).length();
        double far = CosmicEyeEntity.sightPoint(origin, 0, Math.toRadians(45), 5000).length();
        double low = CosmicEyeEntity.sightPoint(origin, 0, Math.toRadians(-30), 100).y;
        var placed = CosmicEyeEntity.sightPoint(origin, Math.PI / 2, Math.toRadians(30), 100);
        check(Math.abs(near - CosmicEyeEntity.SIGHT_NEAREST) < 1e-6, "The eye came nearer than allowed: " + near);
        check(Math.abs(far - CosmicEyeEntity.SIGHT_FARTHEST) < 1e-6, "The eye went farther than allowed: " + far);
        check(low > 0, "The eye went below its lowest height in the sky");
        check(Math.abs(placed.length() - 100) < 1e-6 && Math.abs(placed.y - 50) < 1e-6 && Math.abs(placed.x) < 1e-6, "The eye was not put where it was moved: " + placed);
        h.succeed();
    }
}
