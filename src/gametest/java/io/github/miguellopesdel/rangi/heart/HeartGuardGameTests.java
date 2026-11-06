package io.github.miguellopesdel.rangi.heart;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("rangi")
@PrefixGameTestTemplate(false)
public final class HeartGuardGameTests {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static FakePlayer rangi(GameTestHelper h, String name) {
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        io.github.miguellopesdel.rangi.ability.RangiPowers.set(p, true); // the hearts guard only one who holds the Heart
        p.setHealth(p.getMaxHealth());
        for (HeartBond b : HeartRegistry.get(h.getLevel().getServer()).bondsOf(p.getUUID())) {
            HeartRegistry.get(h.getLevel().getServer()).remove(b.bearer);
        }
        return p;
    }

    private static Cow bear(GameTestHelper h, FakePlayer owner, boolean owned) {
        Cow cow = h.spawnWithNoFreeWill(EntityType.COW, new BlockPos(2, 1, 2));
        HeartRegistry.get(h.getLevel().getServer()).add(new HeartBond(cow.getUUID(), owner.getUUID(), false, owned,
                h.getLevel().dimension(), 20.0F, "Cow"));
        return cow;
    }

    /** What some boss attacks do: lower health directly, then call die(). */
    private static void laser(FakePlayer p, float damage) {
        float next = p.getHealth() - damage;
        p.setHealth(next);
        if (next <= 0) {
            p.die(p.damageSources().generic());
        }
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void aDirectHealthWriteIsTransferredToTheBearers(GameTestHelper h) {
        FakePlayer p = rangi(h, "alice-heart");
        Cow cow = bear(h, p, false);
        float cowBefore = cow.getHealth();
        laser(p, 6.0F);
        check(p.getHealth() == p.getMaxHealth(), "The laser's health write reached the player");
        check(cow.getHealth() < cowBefore, "The bearer did not take the laser's damage");
        laser(p, 1000.0F);
        check(p.isAlive() && !p.isDeadOrDying(), "A direct kill went through the heart");
        HeartRegistry.get(h.getLevel().getServer()).remove(cow.getUUID());
        cow.discard();
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void anOwnBearerShieldsFromDirectHealthWrites(GameTestHelper h) {
        FakePlayer p = rangi(h, "bob-heart");
        Cow cow = bear(h, p, true);
        laser(p, 1000.0F);
        check(p.getHealth() == p.getMaxHealth() && cow.getHealth() == cow.getMaxHealth(), "An own bearer did not shield");
        HeartRegistry.get(h.getLevel().getServer()).remove(cow.getUUID());
        cow.discard();
        h.succeed();
    }

    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void theCosmicEyeStaysAbsoluteAndWithoutBearersNothingChanges(GameTestHelper h) {
        FakePlayer p = rangi(h, "carol-heart");
        Cow cow = bear(h, p, true);
        HeartGuard.absolute(() -> p.setHealth(3.0F));
        check(p.getHealth() == 3.0F, "The eye's absolute damage was stopped by the heart");
        HeartRegistry.get(h.getLevel().getServer()).remove(cow.getUUID());
        cow.discard();
        p.setHealth(p.getMaxHealth());
        laser(p, 5.0F);
        check(p.getHealth() == p.getMaxHealth() - 5.0F, "Without bearers a direct write must behave as vanilla");
        p.setHealth(p.getMaxHealth());
        h.succeed();
    }

    /** Revoking the power ends every guard it gave: hearts lie dormant, a held body lets go. */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 100)
    public static void revokingThePowerEndsItsGuard(GameTestHelper h) {
        FakePlayer p = rangi(h, "dave-heart-revoke");
        Cow cow = bear(h, p, true);
        io.github.miguellopesdel.rangi.launch.BodyLock.hold(p);
        io.github.miguellopesdel.rangi.ability.RangiPowers.set(p, false);
        boolean released = !io.github.miguellopesdel.rangi.launch.BodyLock.locked(p);
        laser(p, 6.0F);
        boolean hurt = p.getHealth() == p.getMaxHealth() - 6.0F;
        boolean dormant = HeartRegistry.get(h.getLevel().getServer()).bondsOf(p.getUUID()).size() == 1;
        // and given back, they wake again
        io.github.miguellopesdel.rangi.ability.RangiPowers.set(p, true);
        p.setHealth(p.getMaxHealth());
        laser(p, 6.0F);
        boolean guardedAgain = p.getHealth() == p.getMaxHealth();
        HeartRegistry.get(h.getLevel().getServer()).remove(cow.getUUID());
        cow.discard();
        check(released, "The body stayed held in time after the power was revoked");
        check(hurt, "The hearts still guarded a player whose power was revoked: " + p.getHealth());
        check(dormant, "Revoking should leave the hearts in their bearers, dormant");
        check(guardedAgain, "The hearts did not guard again when the power came back");
        h.succeed();
    }

    /** Logging in with less than full health restores it as saved: not damage for the hearts to take (it once crashed the login). */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 60)
    public static void loadingSavedHealthIsNotDamage(GameTestHelper h) {
        FakePlayer owner = rangi(h, "erin-heart-load");
        Cow cow = bear(h, owner, true);
        // a player as the server builds it on login: no connection yet
        var loading = new net.minecraft.server.level.ServerPlayer(h.getLevel().getServer(), h.getLevel(), owner.getGameProfile());
        var tag = owner.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        tag.putFloat("Health", 5.0F);
        Throwable failed = null;
        try {
            loading.load(tag);
        } catch (Throwable t) {
            failed = t;
        }
        HeartRegistry.get(h.getLevel().getServer()).remove(cow.getUUID());
        cow.discard();
        check(failed == null, "Loading the player failed: " + failed);
        check(loading.getHealth() == 5.0F, "The saved health was not restored: " + loading.getHealth());
        h.succeed();
    }

    /** Pull out: your heart leaves the bearer (and only yours can be pulled); the variants are picked directly. */
    @GameTest(template = "limbo_test_empty", timeoutTicks = 60)
    public static void aHeartCanBePulledBackOut(GameTestHelper h) {
        FakePlayer p = rangi(h, "frank-heart-pull");
        FakePlayer other = rangi(h, "gina-heart-pull");
        Cow mine = bear(h, p, false);
        Cow theirs = bear(h, other, false);
        boolean notTheirs = !Hearts.pullOut(p, theirs);
        boolean pulled = Hearts.pullOut(p, mine);
        boolean gone = HeartRegistry.get(h.getLevel().getServer()).bond(mine.getUUID()) == null && !Hearts.isBearer(mine);
        Hearts.selectVariant(p, Hearts.PULL_OUT);
        boolean pick = Hearts.variant(p) == Hearts.PULL_OUT;
        Hearts.selectVariant(p, Hearts.PLANT_SINGLE);
        boolean plant = Hearts.variant(p) == Hearts.PLANT_SINGLE
                && io.github.miguellopesdel.rangi.ability.RangiPowers.heartMode(p) == io.github.miguellopesdel.rangi.ability.HeartMode.SINGLE;
        Hearts.selectVariant(p, Hearts.PLANT_DIVIDE);
        HeartRegistry.get(h.getLevel().getServer()).remove(theirs.getUUID());
        mine.discard();
        theirs.discard();
        check(notTheirs, "Someone else's heart was pulled out");
        check(pulled && gone, "Your heart did not leave the bearer");
        check(pick && plant, "The Heart's variants were not picked as chosen");
        h.succeed();
    }
}
