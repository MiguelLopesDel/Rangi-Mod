package net.minecraft.world.level.entity;

import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;

/** Test stand-in: the world's list of what ticks, with the game's type. */
public class EntityTickList {
    public Int2ObjectMap<Object> active = new Int2ObjectLinkedOpenHashMap<>();
}
