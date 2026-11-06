package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.entity.CosmicEyeEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;

/** A per-tick snapshot of the current world's tracked eyes, never a separate entity registry. */
public final class ClientEyes {
    private static ClientLevel snapshotLevel;
    private static long snapshotTick = Long.MIN_VALUE;
    private static List<CosmicEyeEntity> snapshot = List.of();

    private ClientEyes() { }

    public static List<CosmicEyeEntity> get() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            snapshotLevel = null;
            snapshot = List.of();
            return snapshot;
        }
        if (snapshotLevel != level || snapshotTick != level.getGameTime()) {
            List<CosmicEyeEntity> eyes = new ArrayList<>();
            for (Entity entity : level.entitiesForRendering()) {
                if (entity instanceof CosmicEyeEntity eye && !eye.isRemoved()) {
                    eyes.add(eye);
                }
            }
            snapshotLevel = level;
            snapshotTick = level.getGameTime();
            snapshot = List.copyOf(eyes);
        }
        // Removal packets may arrive between the tick snapshot and the next rendered frame.
        return snapshot.stream().filter(eye -> !eye.isRemoved() && level.getEntity(eye.getId()) == eye).toList();
    }
}
