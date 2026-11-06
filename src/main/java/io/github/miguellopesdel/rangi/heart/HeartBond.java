package io.github.miguellopesdel.rangi.heart;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.UUID;

/** One creature or player carrying a Rangi's heart. */
public final class HeartBond {
    public final UUID bearer;
    public final UUID owner;
    public final boolean player;
    /** The bearer belongs to the heart's owner (pet, summon...): it shields from normal damage. */
    public boolean owned;
    public ResourceKey<Level> dimension;
    /** The heart: a second health pool. The bond only breaks when it reaches zero. */
    public float heart;
    public float maxHeart;
    /** Damage waiting for an unloaded/offline bearer. */
    public float pending;
    public String name;
    /** Chunk (ChunkPos.toLong) where the bearer was last seen, or UNKNOWN. */
    public long chunk = UNKNOWN;
    public static final long UNKNOWN = Long.MIN_VALUE;

    public HeartBond(UUID bearer, UUID owner, boolean player, boolean owned, ResourceKey<Level> dimension,
                     float heart, String name) {
        this.bearer = bearer;
        this.owner = owner;
        this.player = player;
        this.owned = owned;
        this.dimension = dimension;
        this.heart = heart;
        this.maxHeart = heart;
        this.name = name;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("bearer", bearer);
        tag.putUUID("owner", owner);
        tag.putBoolean("player", player);
        tag.putBoolean("owned", owned);
        tag.putString("dimension", dimension.location().toString());
        tag.putFloat("heart", heart);
        tag.putFloat("maxHeart", maxHeart);
        tag.putFloat("pending", pending);
        tag.putString("name", name);
        if (chunk != UNKNOWN) tag.putLong("chunk", chunk);
        return tag;
    }

    public static HeartBond load(CompoundTag tag) {
        HeartBond bond = new HeartBond(tag.getUUID("bearer"), tag.getUUID("owner"), tag.getBoolean("player"),
                tag.getBoolean("owned"),
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(tag.getString("dimension"))),
                tag.getFloat("heart"), tag.getString("name"));
        bond.maxHeart = tag.getFloat("maxHeart");
        bond.pending = tag.getFloat("pending");
        bond.chunk = tag.contains("chunk") ? tag.getLong("chunk") : UNKNOWN;
        return bond;
    }
}
