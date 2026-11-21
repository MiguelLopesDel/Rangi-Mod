package net.minecraftforge.event.entity;

/** Test stand-in: an event about an entity. */
public class EntityEvent extends net.minecraftforge.eventbus.api.Event {
    public final Object entity;

    public EntityEvent(Object entity) {
        this.entity = entity;
    }
}
