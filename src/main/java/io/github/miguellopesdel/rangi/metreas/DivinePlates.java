package io.github.miguellopesdel.rangi.metreas;

import io.github.miguellopesdel.rangi.Rangi;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import javax.annotation.Nullable;

import java.util.List;

/**
 * The Divine Plates, Metreas's heavy dark armour. Worn whole, it lets no ordinary blow through: a strike or a shot
 * of the common kinds (named by the damage type tag rangi:divine_plate_nullifies, so packs may add theirs) is
 * turned aside entirely, and everything else is lessened by RESIST. A piece alone is only a heavy piece of armour.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DivinePlates {
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Rangi.MOD_ID);

    /** The kinds of damage the whole armour turns aside entirely: the common strikes and shots. */
    public static final TagKey<DamageType> NULLIFIES = TagKey.create(Registries.DAMAGE_TYPE, Rangi.id("divine_plate_nullifies"));
    /** How much of any other damage the whole armour lets through. */
    public static final float RESIST = 0.6F;

    /** Heavy plate: more defence, toughness and footing than netherite, and long-lasting. */
    public static final ArmorMaterial MATERIAL = new ArmorMaterial() {
        @Override
        public int getDurabilityForType(ArmorItem.Type type) {
            return switch (type) {
                case HELMET -> 13;
                case CHESTPLATE -> 16;
                case LEGGINGS -> 15;
                case BOOTS -> 11;
            } * 45;
        }

        @Override
        public int getDefenseForType(ArmorItem.Type type) {
            return switch (type) {
                case HELMET -> 4;
                case CHESTPLATE -> 10;
                case LEGGINGS -> 8;
                case BOOTS -> 4;
            };
        }

        @Override
        public int getEnchantmentValue() {
            return 15;
        }

        @Override
        public SoundEvent getEquipSound() {
            return SoundEvents.ARMOR_EQUIP_NETHERITE;
        }

        @Override
        public Ingredient getRepairIngredient() {
            return Ingredient.EMPTY;
        }

        @Override
        public String getName() {
            return Rangi.MOD_ID + ":divine_plate";
        }

        @Override
        public float getToughness() {
            return 4.0F;
        }

        @Override
        public float getKnockbackResistance() {
            return 0.25F;
        }
    };

    public static final RegistryObject<Item> HELMET = ITEMS.register("divine_plate_helmet", () -> new Plate(ArmorItem.Type.HELMET));
    public static final RegistryObject<Item> CHESTPLATE = ITEMS.register("divine_plate_chestplate", () -> new Plate(ArmorItem.Type.CHESTPLATE));
    public static final RegistryObject<Item> LEGGINGS = ITEMS.register("divine_plate_leggings", () -> new Plate(ArmorItem.Type.LEGGINGS));
    public static final RegistryObject<Item> BOOTS = ITEMS.register("divine_plate_boots", () -> new Plate(ArmorItem.Type.BOOTS));

    private DivinePlates() {
    }

    /** Whether it wears the whole armour, closed (Metreas staggered, her posture broken, has hers open). */
    public static boolean worn(LivingEntity e) {
        if (e instanceof Metreas m && m.open()) return false;
        return e.getItemBySlot(EquipmentSlot.HEAD).is(HELMET.get()) && e.getItemBySlot(EquipmentSlot.CHEST).is(CHESTPLATE.get())
                && e.getItemBySlot(EquipmentSlot.LEGS).is(LEGGINGS.get()) && e.getItemBySlot(EquipmentSlot.FEET).is(BOOTS.get());
    }

    /** Whether the whole armour turns this aside entirely. */
    public static boolean nullifies(DamageSource source) {
        return source.is(NULLIFIES);
    }

    /** An ordinary blow on the whole armour: turned aside, as if it never landed. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void turnAside(LivingAttackEvent event) {
        if (!event.getEntity().level().isClientSide && nullifies(event.getSource()) && worn(event.getEntity())) event.setCanceled(true);
    }

    /** Anything else on the whole armour: lessened. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void lessen(LivingHurtEvent event) {
        if (!nullifies(event.getSource()) && worn(event.getEntity())) event.setAmount(event.getAmount() * RESIST);
    }

    /** A piece of the Divine Plates. */
    static final class Plate extends ArmorItem {
        Plate(Type type) {
            super(MATERIAL, type, new Item.Properties().rarity(Rarity.EPIC).fireResistant());
        }

        @Override
        public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
            tooltip.add(Component.translatable("item.rangi.divine_plate.set").withStyle(ChatFormatting.DARK_AQUA));
            tooltip.add(Component.translatable("item.rangi.divine_plate.nullifies").withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("item.rangi.divine_plate.resist", Math.round((1 - RESIST) * 100)).withStyle(ChatFormatting.GRAY));
        }
    }
}
