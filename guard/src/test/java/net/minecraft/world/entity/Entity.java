package net.minecraft.world.entity;

/** Test stand-in for the game's entity: only the kept fields, with the game's types. */
public class Entity {
    public enum RemovalReason { KILLED, DISCARDED }

    public java.util.UUID uuid = java.util.UUID.randomUUID();
    public int id = 7;
    public RemovalReason removalReason;
    public boolean canUpdate = true;
    public int tickCount = 40;
    public double xo = 1.5;
}
