package io.github.miguellopesdel.rangi.keeper;

import java.util.HashMap;
import java.util.Map;

/**
 * What is kept: the fields of an entity that make it what it is (its identity, whether it has left the world),
 * and the world's own collections that hold it. Each has a number, shared with the runtime that decides
 * (io.github.miguellopesdel.rangi.keep.Keep in the mod): the rewritten code passes it along.
 *
 * <p>Fields are known by both their names: the readable ones (development) and the intermediate ones the
 * game uses everywhere else.
 */
public final class Kept {
    /** The entity's own fields: writing them is refused for what is kept. */
    public static final int REMOVAL = 0, UUID = 1, STRING_UUID = 2, ID = 3, LEVEL_CALLBACK = 4, ADDED = 5, DEAD = 6, DEATH_TIME = 7, HURT_TIME = 8,
            STATE = 9;
    /** The world's collections: a new one put in their place keeps what is kept in it. */
    public static final int TICK_ACTIVE = 10, TICK_PASSIVE = 11, LOOKUP_BY_ID = 12, LOOKUP_BY_UUID = 13;

    /**
     * A field: its owner, its two names, its type (null: any), and its number (or -1 when only reading it
     * matters). A use of a field matches only with the same name, the same type and the same owner: the
     * entity's fields also through any of the game's own entity classes, as code names them by the type it
     * holds (readable names are not unique: a button has an "active" too).
     */
    record Field(String owner, String name, String intermediate, String desc, int index) {
        Field(String owner, String name, String intermediate, int index) {
            this(owner, name, intermediate, null, index);
        }

        boolean matches(String useOwner, String useDesc) {
            if (desc != null && !desc.equals(useDesc)) return false;
            if (useOwner.equals(owner)) return true;
            return (owner.equals(ENTITY) || owner.equals(LIVING)) && useOwner.startsWith("net/minecraft/world/entity/");
        }
    }

    static final String ENTITY = "net/minecraft/world/entity/Entity", LIVING = "net/minecraft/world/entity/LivingEntity";

    /** Fields whose writing is guarded. */
    static final Field[] WRITTEN = {
            new Field(ENTITY, "removalReason", "f_146795_", "Lnet/minecraft/world/entity/Entity$RemovalReason;", REMOVAL),
            new Field(ENTITY, "uuid", "f_19820_", "Ljava/util/UUID;", UUID),
            new Field(ENTITY, "stringUUID", "f_19821_", "Ljava/lang/String;", STRING_UUID),
            new Field(ENTITY, "id", "f_19848_", "I", ID),
            new Field(ENTITY, "levelCallback", "f_146801_", "Lnet/minecraft/world/level/entity/EntityInLevelCallback;", LEVEL_CALLBACK),
            // (added by the loader itself: one name only)
            new Field(ENTITY, "isAddedToWorld", "isAddedToWorld", "Z", ADDED),
            // (a living thing's death, as the game marks it: never for what is kept)
            new Field(LIVING, "dead", "f_20890_", "Z", DEAD),
            new Field(LIVING, "deathTime", "f_20919_", "I", DEATH_TIME),
            new Field(LIVING, "hurtTime", "f_20916_", "I", HURT_TIME),
            // (whether the game ticks it at all, added by the loader: one name only)
            new Field(ENTITY, "canUpdate", "canUpdate", "Z", STATE),
            // (its tick count and where it was last tick: written as NaN, its movement and drawing turn NaN too)
            new Field(ENTITY, "tickCount", "f_19797_", "I", STATE),
            new Field(ENTITY, "xo", "f_19854_", "D", STATE),
            new Field(ENTITY, "yo", "f_19855_", "D", STATE),
            new Field(ENTITY, "zo", "f_19856_", "D", STATE),
            new Field(ENTITY, "xOld", "f_19790_", "D", STATE),
            new Field(ENTITY, "yOld", "f_19791_", "D", STATE),
            new Field(ENTITY, "zOld", "f_19792_", "D", STATE),
            new Field(ENTITY, "xRotO", "f_19860_", "F", STATE),
            new Field(ENTITY, "yRotO", "f_19859_", "F", STATE),
            new Field(LIVING, "oAttackAnim", "f_20920_", "F", STATE),
            new Field("net/minecraft/world/level/entity/EntityTickList", "active", "f_156903_", "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;", TICK_ACTIVE),
            new Field("net/minecraft/world/level/entity/EntityTickList", "passive", "f_156904_", "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;", TICK_PASSIVE),
            new Field("net/minecraft/world/level/entity/EntityLookup", "byId", "f_156807_", "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;", LOOKUP_BY_ID),
            new Field("net/minecraft/world/level/entity/EntityLookup", "byUuid", "f_156808_", "Ljava/util/Map;", LOOKUP_BY_UUID),
    };

    /** The world's inner collections: a class that reaches into them has its removals looked at. */
    static final Field[] WORLD = {
            new Field("net/minecraft/server/level/ServerLevel", "entityTickList", "f_143243_", -1),
            new Field("net/minecraft/server/level/ServerLevel", "entityManager", "f_143244_", -1),
            new Field("net/minecraft/server/level/ServerLevel", "navigatingMobs", "f_143246_", -1),
            new Field("net/minecraft/server/level/ServerLevel", "players", "f_8546_", -1),
            new Field("net/minecraft/server/level/ServerLevel", "dragonParts", "f_143247_", -1),
            new Field("net/minecraft/server/level/ChunkMap", "entityMap", "f_140150_", -1),
            new Field("net/minecraft/world/level/entity/PersistentEntitySectionManager", "knownUuids", "f_157491_", -1),
            new Field("net/minecraft/world/level/entity/PersistentEntitySectionManager", "visibleEntityStorage", "f_157494_", -1),
            new Field("net/minecraft/world/level/entity/PersistentEntitySectionManager", "sectionStorage", "f_157495_", -1),
            new Field("net/minecraft/world/level/entity/PersistentEntitySectionManager", "callbacks", "f_157492_", -1),
            new Field("net/minecraft/world/level/entity/PersistentEntitySectionManager$Callback", "currentSection", "f_157611_", -1),
            new Field("net/minecraft/world/level/entity/EntitySectionStorage", "sections", "f_156852_", -1),
            new Field("net/minecraft/world/level/entity/EntitySectionStorage", "sectionIds", "f_156853_", -1),
    };

    private Kept() {
    }

    /** The guarded fields by name, in the naming the game runs with (readable or intermediate). */
    static Map<String, Field> byName(Field[] fields, boolean readable) {
        Map<String, Field> out = new HashMap<>();
        for (Field f : fields) out.put(readable ? f.name() : f.intermediate(), f);
        return out;
    }
}
