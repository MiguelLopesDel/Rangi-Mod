package io.github.miguellopesdel.rangi.gift;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import io.github.miguellopesdel.rangi.arms.ArmLoot;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.animal.axolotl.Axolotl;
import net.minecraft.world.entity.animal.TropicalFish;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;
import java.util.function.Function;

/**
 * Now and then (a small chance each Minecraft day) a hand comes out of the air from afar with something
 * odd for whoever has the arms: a piece of cloud, a fallen star's shard, a live axolotl in a bucket...
 * and hands it over the way the arms hand over anything.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Gifts {
    /** The chance, each day, of a gift. */
    public static final double CHANCE = 0.06;
    private static final String DAY = "rangi:giftDay";

    /** A gift: what it is (made fresh each time) and how often it comes, against the others. */
    public record Gift(String id, int weight, Function<RandomSource, ItemStack> make) { }

    private static final Item[] DISCS = {Items.MUSIC_DISC_13, Items.MUSIC_DISC_CAT, Items.MUSIC_DISC_BLOCKS, Items.MUSIC_DISC_CHIRP,
            Items.MUSIC_DISC_FAR, Items.MUSIC_DISC_MALL, Items.MUSIC_DISC_MELLOHI, Items.MUSIC_DISC_STAL, Items.MUSIC_DISC_STRAD,
            Items.MUSIC_DISC_WARD, Items.MUSIC_DISC_WAIT, Items.MUSIC_DISC_OTHERSIDE, Items.MUSIC_DISC_RELIC, Items.MUSIC_DISC_5,
            Items.MUSIC_DISC_PIGSTEP};
    private static final Item[] HEADS = {Items.CREEPER_HEAD, Items.SKELETON_SKULL, Items.ZOMBIE_HEAD, Items.PIGLIN_HEAD};

    public static final List<Gift> ALL = List.of(
            new Gift("cloud_piece", 12, r -> new ItemStack(ModGifts.CLOUD_PIECE.get(), 1 + r.nextInt(3))),
            new Gift("star_fragment", 9, r -> new ItemStack(ModGifts.STAR_FRAGMENT.get())),
            new Gift("bottled_breeze", 10, r -> new ItemStack(ModGifts.BOTTLED_BREEZE.get(), 1 + r.nextInt(2))),
            new Gift("rainbow_shard", 7, r -> new ItemStack(ModGifts.RAINBOW_SHARD.get())),
            new Gift("moon_dust", 9, r -> new ItemStack(ModGifts.MOON_DUST.get(), 1 + r.nextInt(3))),
            new Gift("music_disc", 9, r -> new ItemStack(DISCS[r.nextInt(DISCS.length)])),
            new Gift("mob_head", 7, r -> new ItemStack(HEADS[r.nextInt(HEADS.length)])),
            new Gift("heart_of_the_sea", 5, r -> new ItemStack(Items.HEART_OF_THE_SEA)),
            new Gift("echo_shards", 7, r -> new ItemStack(Items.ECHO_SHARD, 2 + r.nextInt(3))),
            new Gift("axolotl", 7, Gifts::axolotl),
            new Gift("tropical_fish", 7, Gifts::tropicalFish),
            new Gift("sniffer_egg", 4, r -> new ItemStack(Items.SNIFFER_EGG)),
            new Gift("totem", 3, r -> new ItemStack(Items.TOTEM_OF_UNDYING)),
            new Gift("golden_apple", 2, r -> new ItemStack(Items.ENCHANTED_GOLDEN_APPLE)));

    private Gifts() {
    }

    private static ItemStack axolotl(RandomSource r) {
        ItemStack bucket = new ItemStack(Items.AXOLOTL_BUCKET);
        Axolotl.Variant[] variants = Axolotl.Variant.values();
        bucket.getOrCreateTag().putInt(Axolotl.VARIANT_TAG, variants[r.nextInt(variants.length)].getId());
        return bucket;
    }

    private static ItemStack tropicalFish(RandomSource r) {
        ItemStack bucket = new ItemStack(Items.TROPICAL_FISH_BUCKET);
        var common = TropicalFish.COMMON_VARIANTS;
        bucket.getOrCreateTag().putInt(TropicalFish.BUCKET_VARIANT_TAG, common.get(r.nextInt(common.size())).getPackedId());
        return bucket;
    }

    /** One gift, drawn by weight. */
    public static Gift draw(RandomSource random) {
        int total = 0;
        for (Gift g : ALL) total += g.weight();
        int roll = random.nextInt(total);
        for (Gift g : ALL) if ((roll -= g.weight()) < 0) return g;
        return ALL.get(0);
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player) || player.tickCount % 100 != 0
                || !player.isAlive() || player.isSpectator() || !RangiPowers.can(player, RangiAbility.ARMS)) return;
        long day = player.level().getDayTime() / 24000L;
        CompoundTag data = player.getPersistentData();
        if (!data.contains(DAY)) {
            // (counted from the first day seen: none on the very day the arms are had)
            data.putLong(DAY, day);
            return;
        }
        if (data.getLong(DAY) == day) return;
        data.putLong(DAY, day);
        if (player.getRandom().nextDouble() < CHANCE) bring(player, draw(player.getRandom()));
    }

    /** The gift brought: out of the air some way off, by a hand, to its owner. */
    public static void bring(ServerPlayer player, Gift gift) {
        ServerLevel level = player.serverLevel();
        RandomSource r = player.getRandom();
        ItemStack stack = gift.make().apply(r);
        double angle = r.nextDouble() * Math.PI * 2;
        Vec3 from = player.position().add(Math.cos(angle) * 14, 7 + r.nextDouble() * 4, Math.sin(angle) * 14);
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, from.x, from.y, from.z, 40, 0.4, 0.4, 0.4, 0.05);
        level.playSound(null, from.x, from.y, from.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.2F, 1.4F);
        ItemEntity item = new ItemEntity(level, from.x, from.y, from.z, stack);
        item.setDeltaMovement(Vec3.ZERO);
        level.addFreshEntity(item);
        ArmLoot.deliver(player, item);
        player.displayClientMessage(Component.translatable("rangi.gift.brought", stack.getHoverName())
                .withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

    /** A gift asked for (by its id, or any drawn by weight), for trying them out. */
    public static boolean bring(Player player, String id) {
        if (!(player instanceof ServerPlayer sp)) return false;
        if (id == null || id.isEmpty()) {
            bring(sp, draw(sp.getRandom()));
            return true;
        }
        for (Gift g : ALL) if (g.id().equals(id)) {
            bring(sp, g);
            return true;
        }
        return false;
    }
}
