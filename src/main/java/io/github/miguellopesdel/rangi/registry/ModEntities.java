package io.github.miguellopesdel.rangi.registry;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.entity.CosmicEyeEntity;
import io.github.miguellopesdel.rangi.launch.LaunchedObjectEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, Rangi.MOD_ID);

    public static final RegistryObject<EntityType<CosmicEyeEntity>> COSMIC_EYE = ENTITIES.register("cosmic_eye",
            () -> EntityType.Builder.<CosmicEyeEntity>of(CosmicEyeEntity::new, MobCategory.MISC)
                    .sized(1.0F, 1.0F)
                    .noSave()
                    .fireImmune()
                    // The eye is huge: keep it tracked as far as the server allows
                    .clientTrackingRange(32)
                    .updateInterval(1)
                    .build(Rangi.id("cosmic_eye").toString()));

    public static final RegistryObject<EntityType<LaunchedObjectEntity>> LAUNCHED_OBJECT = ENTITIES.register("launched_object",
            () -> EntityType.Builder.<LaunchedObjectEntity>of(LaunchedObjectEntity::new, MobCategory.MISC)
                    .sized(1.0F, 1.0F)
                    .fireImmune()
                    .clientTrackingRange(10)
                    .updateInterval(1)
                    .build(Rangi.id("launched_object").toString()));

    public static final RegistryObject<EntityType<io.github.miguellopesdel.rangi.germination.AncestralEntity>> ANCESTRAL_SPIRIT=ENTITIES.register("ancestral_spirit",
            ()->EntityType.Builder.<io.github.miguellopesdel.rangi.germination.AncestralEntity>of(io.github.miguellopesdel.rangi.germination.AncestralEntity::new,MobCategory.CREATURE)
                    .sized(2.5F,4.5F).fireImmune().clientTrackingRange(12).updateInterval(2).build(Rangi.id("ancestral_spirit").toString()));

    public static final RegistryObject<EntityType<io.github.miguellopesdel.rangi.firmament.EndBeast>> END_BEAST = ENTITIES.register("end_beast",
            () -> EntityType.Builder.<io.github.miguellopesdel.rangi.firmament.EndBeast>of(io.github.miguellopesdel.rangi.firmament.EndBeast::new, MobCategory.MONSTER)
                    .sized(5.0F, 5.0F).fireImmune().clientTrackingRange(32).updateInterval(1).build(Rangi.id("end_beast").toString()));

    /** The hands that carry their owner through the air (tall enough to keep the one standing on them out of walls). */
    public static final RegistryObject<EntityType<io.github.miguellopesdel.rangi.arms.BorneHands>> BORNE_HANDS = ENTITIES.register("borne_hands",
            () -> EntityType.Builder.<io.github.miguellopesdel.rangi.arms.BorneHands>of(io.github.miguellopesdel.rangi.arms.BorneHands::new, MobCategory.MISC)
                    .sized(1.0F, 2.2F).fireImmune().noSave().clientTrackingRange(10).updateInterval(1).build(Rangi.id("borne_hands").toString()));

    private ModEntities() {
    }
}
