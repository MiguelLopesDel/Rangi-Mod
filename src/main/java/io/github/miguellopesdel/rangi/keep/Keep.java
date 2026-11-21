package io.github.miguellopesdel.rangi.keep;

import io.github.miguellopesdel.rangi.mixin.EntityLookupAccessor;
import io.github.miguellopesdel.rangi.mixin.EntityTickListAccessor;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What decides, when other mods reach for what is kept. Two kinds of callers:
 *
 * <ul>
 *     <li>The game's own methods that take an entity out of the world (guarded by mixins): they ask
 *     {@link #foreign} whether the one asking is another mod reaching for something kept.</li>
 *     <li>Other mods' code, rewritten as it loads by the keeper (a separate transformation service): its
 *     writes to kept fields, its removals from the world's collections, its reflection and its Unsafe calls
 *     come here instead, and are done exactly as they were for anything not kept.</li>
 * </ul>
 *
 * <p>The numbers of the kept fields are shared with the keeper (its Kept class).
 */
public final class Keep {
    public static final int REMOVAL = 0, UUID_FIELD = 1, STRING_UUID = 2, ID = 3, LEVEL_CALLBACK = 4, ADDED = 5, STATE = 9;
    public static final int TICK_ACTIVE = 10, TICK_PASSIVE = 11, LOOKUP_BY_ID = 12, LOOKUP_BY_UUID = 13;

    /**
     * What is kept, alive in a world now (forgotten with it). Held by identity: entities are equal by their number,
     * and a client's copy has the same number as the server's, so a set by equality would hold only one of them.
     */
    private static final List<Held> KEPT = new ArrayList<>();
    /**
     * The game's and the loader's own code, looked through to the mod (if any) that called it. The launcher sits at
     * the bottom of the client's thread (the development one under net.neoforged): a stack with nothing but these
     * is the game alone, as when the client applies what the server sent.
     */
    private static final List<String> GAME = List.of("net.minecraft.", "net.minecraftforge.", "net.neoforged.", "com.mojang.", "cpw.mods.");
    /** This mod: trusted (its own ways of letting go of what is kept). */
    private static final String OWN = "io.github.miguellopesdel.rangi.";
    /** Frames looked through to the real caller: the runtime's own, reflection, lambdas' plumbing. */
    private static final List<String> THROUGH = List.of("java.", "javax.", "jdk.", "sun.", "it.unimi.dsi.fastutil.");

    private Keep() {
    }

    /**
     * Something kept, and the world's own tick list and index the game put it in: another mod may empty those
     * from the inside (their arrays, through reflection) and put the same collection back, so what the game put
     * there is remembered rather than read back from it.
     */
    private static final class Held {
        final WeakReference<Entity> body;
        WeakReference<Object> ticking, indexed;

        Held(Entity body) {
            this.body = new WeakReference<>(body);
        }
    }

    /** It is kept from now on (while it lives in a world). */
    public static void watch(Entity e) {
        held(e);
    }

    private static Held held(Entity e) {
        synchronized (KEPT) {
            KEPT.removeIf(h -> h.body.get() == null);
            for (Held h : KEPT) if (h.body.get() == e) return h;
            Held h = new Held(e);
            KEPT.add(h);
            return h;
        }
    }

    /** The game put a keepable thing in a tick list (in) or took it out (not in). */
    public static void ticking(Object list, Object entity, boolean in) {
        if (!(entity instanceof Keepable) || !(entity instanceof Entity e)) return;
        Held h = held(e);
        synchronized (KEPT) {
            if (in) h.ticking = new WeakReference<>(list);
            else if (h.ticking != null && h.ticking.get() == list) h.ticking = null;
        }
    }

    /** The game put a keepable thing in an index of the world (in) or took it out (not in). */
    public static void indexed(Object lookup, Object entity, boolean in) {
        if (!(entity instanceof Keepable) || !(entity instanceof Entity e)) return;
        Held h = held(e);
        synchronized (KEPT) {
            if (in) h.indexed = new WeakReference<>(lookup);
            else if (h.indexed != null && h.indexed.get() == lookup) h.indexed = null;
        }
    }

    /** What is kept now, on both sides. */
    private static List<Held> heldNow() {
        synchronized (KEPT) {
            if (KEPT.isEmpty()) return List.of();
            List<Held> now = new ArrayList<>(KEPT.size());
            for (Held h : KEPT) {
                Entity e = h.body.get();
                if (e != null && kept(e)) now.add(h);
            }
            return now;
        }
    }

    private static List<Entity> keptNow() {
        List<Held> held = heldNow();
        List<Entity> now = new ArrayList<>(held.size());
        for (Held h : held) {
            Entity e = h.body.get();
            if (e != null) now.add(e);
        }
        return now;
    }

    /** Whether this is kept now: something kept, not let go. */
    public static boolean kept(Object o) {
        return o instanceof Keepable k && !k.mayLeave();
    }

    /**
     * Whether another mod is reaching for this kept entity through the game's own methods: the nearest mod code
     * on the way here decides. The game's, the loader's and the Java runtime's frames (reflection, lambdas) are
     * looked through, so another mod going through the game's own wrappers is still seen; this mod is trusted,
     * and so is the game alone (its own tick, with no mod on the way). Walked only for what is kept.
     */
    public static boolean foreign(Object entity, Class<?> guarded) {
        if (!kept(entity)) return false;
        return foreignCaller(guarded.getName(), entity.getClass().getName());
    }

    /** For tests: the same decision, as asked from wherever the test calls it. */
    public static boolean foreignCallerForTest(String guarded) {
        return foreignCaller(guarded, guarded);
    }

    /** For tests: the same decision, for something kept whose own class is body. */
    public static boolean foreignCallerForTest(String guarded, String body) {
        return foreignCaller(guarded, body);
    }

    /**
     * Whether the nearest mod code on the way here (past this class and the guarded one, which ask on behalf of
     * whoever called them, and past the game's, the loader's and the Java runtime's own frames) is another mod's.
     */
    // the kept thing's own class is looked through as well: its overrides (remove, setInvisible...) only pass the
    // call on, and seen as this mod's code they would let another mod's call through
    static boolean foreignCaller(String guarded, String body) {
        String self = Keep.class.getName();
        String nearest = StackWalker.getInstance().walk(frames -> frames.map(StackWalker.StackFrame::getClassName)
                .filter(c -> !c.equals(self) && !c.startsWith(self + "$") && !c.equals(guarded) && !c.startsWith(guarded + "$")
                        && !c.equals(body) && !c.startsWith(body + "$")
                        && THROUGH.stream().noneMatch(c::startsWith) && GAME.stream().noneMatch(c::startsWith))
                .findFirst().orElse(""));
        return !nearest.isEmpty() && !nearest.startsWith(OWN);
    }

    // ------------------------------------------------------------------ rewritten writes

    /** A kept field written directly: refused for what is kept. */
    public static boolean refuses(Object target, int field) {
        return kept(target);
    }

    /**
     * A collection put in place of one of the world's own (a new one, or the same one emptied from the inside):
     * whatever kept the game put in that tick list or index is in it again. The spare tick map (passive, only
     * scratch while the game ticks) keeps what the old one held.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Object adjust(Object owner, Object value, int field) {
        if (value == null) return value;
        List<Held> now = heldNow();
        if (now.isEmpty()) return value;
        if (field == TICK_PASSIVE) {
            Object old = owner instanceof EntityTickList t ? ((EntityTickListAccessor) t).rangi$passive() : null;
            if (old == null || old == value) return value;
            for (Held h : now) {
                Entity e = h.body.get();
                if (e != null && old instanceof Int2ObjectMap o && value instanceof Int2ObjectMap v && o.get(e.getId()) == e && v.get(e.getId()) != e)
                    v.put(e.getId(), e);
            }
            return value;
        }
        for (Held h : now) {
            Entity e = h.body.get();
            WeakReference<Object> home = field == TICK_ACTIVE ? h.ticking : h.indexed;
            if (e == null || home == null || home.get() != owner) continue;
            if (field == LOOKUP_BY_UUID) {
                if (value instanceof Map v && v.get(e.getUUID()) != e) v.put(e.getUUID(), e);
            } else if (value instanceof Int2ObjectMap v && v.get(e.getId()) != e) {
                v.put(e.getId(), e);
            }
        }
        return value;
    }

    /**
     * Whether an entity has left the world, as other mods' rewritten code reads it: for something kept that it was
     * just refused to mark as gone, it reads as gone (killed), so that code goes on rather than falling over; all
     * it then does to it is refused as well.
     */
    public static Object removalOf(Object entity) {
        Entity e = (Entity) entity;
        return e.getRemovalReason() == null && kept(e) ? Entity.RemovalReason.KILLED : e.getRemovalReason();
    }

    /** An event cancelled by other mods' rewritten code: never one about something kept (its tick, its joining the world). */
    public static void setCanceled(Object event, boolean cancel) {
        if (cancel && event instanceof net.minecraftforge.event.entity.EntityEvent e && kept(e.getEntity())) return;
        ((net.minecraftforge.eventbus.api.Event) event).setCanceled(cancel);
    }

    // ------------------------------------------------------------------ rewritten removals

    /** Whether a key or an element stands for something kept (it, or its identity). */
    private static boolean standsForKept(Object o) {
        if (kept(o)) return true;
        if (!(o instanceof UUID id)) return false;
        for (Entity e : keptNow()) if (id.equals(e.getUUID())) return true;
        return false;
    }

    /** Whether a value stands for something kept: it, or the tracker that tells players about it. */
    private static boolean keeps(Object v) {
        return kept(v) || v instanceof io.github.miguellopesdel.rangi.mixin.TrackedEntityAccessor t && kept(t.rangi$entity());
    }

    @SuppressWarnings("rawtypes")
    public static Object remove(Object map, Object key) {
        if (map instanceof Map m) {
            Object v = m.get(key);
            if (keeps(v) || standsForKept(key)) return null;
            return m.remove(key);
        }
        return ((Collection) map).remove(key) ? key : null;
    }

    @SuppressWarnings("rawtypes")
    public static boolean removes(Object collection, Object o) {
        if (standsForKept(o)) return false;
        return ((Collection) collection).remove(o);
    }

    @SuppressWarnings("rawtypes")
    public static Object removeInt(Object map, int key) {
        if (map instanceof Int2ObjectMap m) return keeps(m.get(key)) ? null : m.remove(key);
        if (map instanceof List l) return kept(l.get(key)) ? l.get(key) : l.remove(key);
        return ((Map) map).remove(key);
    }

    @SuppressWarnings("rawtypes")
    public static Object removeLong(Object map, long key) {
        if (map instanceof it.unimi.dsi.fastutil.longs.Long2ObjectMap m) return kept(m.get(key)) ? null : m.remove(key);
        return ((Map) map).remove(key);
    }

    // ------------------------------------------------------------------ rewritten reflection

    /** The kept fields of an entity, and the world's collections, as reflection sees them (resolved once). */
    private static Field[] keptFields, worldFields;

    private static synchronized void resolve() {
        if (keptFields != null) return;
        keptFields = new Field[]{
                ObfuscationReflectionHelper.findField(Entity.class, "f_146795_"),
                ObfuscationReflectionHelper.findField(Entity.class, "f_19820_"),
                ObfuscationReflectionHelper.findField(Entity.class, "f_19821_"),
                ObfuscationReflectionHelper.findField(Entity.class, "f_19848_"),
                ObfuscationReflectionHelper.findField(Entity.class, "f_146801_"),
                field(Entity.class, "isAddedToWorld"),
                field(Entity.class, "canUpdate")};
        worldFields = new Field[]{
                ObfuscationReflectionHelper.findField(EntityTickList.class, "f_156903_"),
                ObfuscationReflectionHelper.findField(EntityTickList.class, "f_156904_"),
                ObfuscationReflectionHelper.findField(EntityLookup.class, "f_156807_"),
                ObfuscationReflectionHelper.findField(EntityLookup.class, "f_156808_")};
    }

    private static Field field(Class<?> type, String name) {
        try {
            return type.getDeclaredField(name);
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    /** Whether writing this field of this object is refused (a kept field of something kept). */
    private static boolean refusesField(Field f, Object target) {
        if (!kept(target)) return false;
        resolve();
        for (Field k : keptFields) if (f.equals(k)) return true;
        return false;
    }

    /** The world-collection number of this field, or -1. */
    private static int worldField(Field f) {
        resolve();
        for (int i = 0; i < worldFields.length; i++) if (f.equals(worldFields[i])) return TICK_ACTIVE + i;
        return -1;
    }

    public static void fieldSet(Object field, Object target, Object value) throws IllegalAccessException {
        Field f = (Field) field;
        if (refusesField(f, target)) return;
        int w = worldField(f);
        f.set(target, w < 0 ? value : adjust(target, value, w));
    }

    public static void fieldSetInt(Object field, Object target, int value) throws IllegalAccessException {
        Field f = (Field) field;
        if (!refusesField(f, target)) f.setInt(target, value);
    }

    public static void fieldSetBoolean(Object field, Object target, boolean value) throws IllegalAccessException {
        Field f = (Field) field;
        if (!refusesField(f, target)) f.setBoolean(target, value);
    }

    // ------------------------------------------------------------------ rewritten Unsafe

    private static long[] keptOffsets, worldOffsets;

    private static synchronized void offsets(sun.misc.Unsafe u) {
        if (keptOffsets != null) return;
        resolve();
        keptOffsets = new long[keptFields.length];
        for (int i = 0; i < keptFields.length; i++) keptOffsets[i] = keptFields[i] == null ? -1 : u.objectFieldOffset(keptFields[i]);
        worldOffsets = new long[worldFields.length];
        for (int i = 0; i < worldFields.length; i++) worldOffsets[i] = u.objectFieldOffset(worldFields[i]);
    }

    private static boolean refusesOffset(sun.misc.Unsafe u, Object target, long offset) {
        if (!kept(target)) return false;
        offsets(u);
        for (long k : keptOffsets) if (k == offset) return true;
        return false;
    }

    private static Object adjustOffset(sun.misc.Unsafe u, Object target, long offset, Object value) {
        if (!(target instanceof EntityTickList) && !(target instanceof EntityLookup<?>)) return value;
        offsets(u);
        for (int i = 0; i < worldOffsets.length; i++) if (worldOffsets[i] == offset) return adjust(target, value, TICK_ACTIVE + i);
        return value;
    }

    public static void unsafePutObject(Object unsafe, Object target, long offset, Object value) {
        sun.misc.Unsafe u = (sun.misc.Unsafe) unsafe;
        if (!refusesOffset(u, target, offset)) u.putObject(target, offset, adjustOffset(u, target, offset, value));
    }

    public static void unsafePutObjectVolatile(Object unsafe, Object target, long offset, Object value) {
        sun.misc.Unsafe u = (sun.misc.Unsafe) unsafe;
        if (!refusesOffset(u, target, offset)) u.putObjectVolatile(target, offset, adjustOffset(u, target, offset, value));
    }

    public static void unsafePutOrderedObject(Object unsafe, Object target, long offset, Object value) {
        sun.misc.Unsafe u = (sun.misc.Unsafe) unsafe;
        if (!refusesOffset(u, target, offset)) u.putOrderedObject(target, offset, adjustOffset(u, target, offset, value));
    }

    public static void unsafePutInt(Object unsafe, Object target, long offset, int value) {
        sun.misc.Unsafe u = (sun.misc.Unsafe) unsafe;
        if (!refusesOffset(u, target, offset)) u.putInt(target, offset, value);
    }

    public static void unsafePutIntVolatile(Object unsafe, Object target, long offset, int value) {
        sun.misc.Unsafe u = (sun.misc.Unsafe) unsafe;
        if (!refusesOffset(u, target, offset)) u.putIntVolatile(target, offset, value);
    }

    public static void unsafePutOrderedInt(Object unsafe, Object target, long offset, int value) {
        sun.misc.Unsafe u = (sun.misc.Unsafe) unsafe;
        if (!refusesOffset(u, target, offset)) u.putOrderedInt(target, offset, value);
    }

    public static void unsafePutBoolean(Object unsafe, Object target, long offset, boolean value) {
        sun.misc.Unsafe u = (sun.misc.Unsafe) unsafe;
        if (!refusesOffset(u, target, offset)) u.putBoolean(target, offset, value);
    }

    public static void unsafePutBooleanVolatile(Object unsafe, Object target, long offset, boolean value) {
        sun.misc.Unsafe u = (sun.misc.Unsafe) unsafe;
        if (!refusesOffset(u, target, offset)) u.putBooleanVolatile(target, offset, value);
    }
}
