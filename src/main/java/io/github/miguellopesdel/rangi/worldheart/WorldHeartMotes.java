package io.github.miguellopesdel.rangi.worldheart;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;

@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class WorldHeartMotes {
    private static final ResourceKey<Level> WORLD_HEART =
            ResourceKey.create(Registries.DIMENSION, Rangi.id("world_heart"));
    private static final String MOTE_TAG = "rangi.world_heart_mote";
    private static final int SPAWN_INTERVAL = 100;

    private WorldHeartMotes() {
    }

    @SubscribeEvent
    public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)
                || !level.dimension().equals(WORLD_HEART) || level.getGameTime() % SPAWN_INTERVAL != 0) return;

        var distantMotes = new ArrayList<Allay>();
        for (var entity : level.getAllEntities()) {
            if (entity instanceof Allay mote && mote.getTags().contains(MOTE_TAG)
                    && level.getNearestPlayer(mote, 80) == null) distantMotes.add(mote);
        }
        distantMotes.forEach(Allay::discard);

        for (var player : level.players()) {
            if (player.isSpectator()) continue;
            BlockPos center = WorldHeartGenerator.atriumCenter(player.blockPosition());
            if (player.distanceToSqr(center.getX() + 0.5, center.getY(), center.getZ() + 0.5) > 20 * 20
                    || !level.hasChunkAt(center)) continue;
            populate(level, ModEntities.AURELIA_LUCIS.get(), center.offset(3, 0, 4), 20);
            populate(level, ModEntities.PEARL_MANTA.get(), center.offset(12, -12, 38), 28);
            AABB area = new AABB(center).inflate(34, 24, 34);
            int count = level.getEntitiesOfClass(Allay.class, area, allay -> allay.getTags().contains(MOTE_TAG)).size();
            if (count >= 3) continue;

            double x = center.getX() + 0.5 + level.random.nextInt(7) - 3;
            double y = center.getY() + 2 + level.random.nextInt(3);
            double z = center.getZ() + 0.5 + level.random.nextInt(7) - 3;
            if (!level.hasChunkAt(BlockPos.containing(x, y, z))) continue;
            Allay mote = EntityType.ALLAY.create(level);
            if (mote == null) continue;
            mote.moveTo(x, y, z, level.random.nextFloat() * 360, 0);
            if (!level.noCollision(mote)) continue;
            mote.addTag(MOTE_TAG);
            mote.setCustomName(Component.translatable("entity.rangi.world_heart_mote"));
            level.addFreshEntity(mote);
        }
    }
    private static void populate(ServerLevel level, EntityType<WorldHeartCreature> type, BlockPos pos, int radius) {
        if (!level.hasChunkAt(pos) || !level.getEntitiesOfClass(WorldHeartCreature.class, new AABB(pos).inflate(radius),
                creature -> creature.getType() == type).isEmpty()) return;
        WorldHeartCreature creature = type.create(level);
        if (creature == null) return;
        creature.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
        if (!level.noCollision(creature) || (!creature.isManta() && level.isEmptyBlock(pos.below()))) return;
        creature.setPersistenceRequired();
        level.addFreshEntity(creature);
    }
}
