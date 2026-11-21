package net.minecraft.server.level;

/** Test stand-in: the world, with its inner collections. */
public class ServerLevel {
    public net.minecraft.world.level.entity.EntityTickList entityTickList = new net.minecraft.world.level.entity.EntityTickList();
    public java.util.Set<Object> navigatingMobs = new java.util.HashSet<>();
}
