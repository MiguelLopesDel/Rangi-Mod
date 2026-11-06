package io.github.miguellopesdel.rangi.pocket;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.UUID;

/** One player's pocket, saved in the world (data/rangi_pocket_<uuid>.dat), whatever dimension they are in. */
public final class PocketData extends SavedData {
    private final PocketStorage storage;

    private PocketData(PocketStorage storage) {
        this.storage = storage;
        storage.onDirty(this::setDirty);
    }

    public static PocketStorage of(MinecraftServer server, UUID owner) {
        return server.overworld().getDataStorage().computeIfAbsent(
                tag -> new PocketData(PocketStorage.load(tag)),
                () -> new PocketData(new PocketStorage()),
                "rangi_pocket_" + owner).storage;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        return storage.save().copy();
    }
}
