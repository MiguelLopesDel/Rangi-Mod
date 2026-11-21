package io.github.miguellopesdel.rangi.keep;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Test stand-in for the mod's runtime: refuses for KEPT, records every call. */
public final class Keep {
    public static Object KEPT;
    public static final List<String> CALLS = new ArrayList<>();

    public static boolean refuses(Object o, int field) {
        CALLS.add("refuses " + field);
        return o == KEPT;
    }

    @SuppressWarnings("unchecked")
    public static Object adjust(Object owner, Object value, int field) {
        CALLS.add("adjust " + field);
        if (value instanceof Map<?, ?> m && KEPT instanceof net.minecraft.world.entity.Entity e) ((Map<Object, Object>) m).put(e.id, e);
        return value;
    }

    public static Object remove(Object map, Object key) {
        CALLS.add("remove");
        return key == KEPT ? null : ((Map<?, ?>) map).remove(key);
    }

    public static boolean removes(Object c, Object o) {
        CALLS.add("removes");
        return o != KEPT && ((Collection<?>) c).remove(o);
    }

    public static Object removeInt(Object map, int key) {
        CALLS.add("removeInt");
        var m = (it.unimi.dsi.fastutil.ints.Int2ObjectMap<?>) map;
        return m.get(key) == KEPT ? null : m.remove(key);
    }

    public static Object removeLong(Object map, long key) {
        CALLS.add("removeLong");
        return ((Map<?, ?>) map).remove(key);
    }

    public static void fieldSet(Object f, Object o, Object v) throws IllegalAccessException {
        CALLS.add("fieldSet");
        if (o != KEPT) ((java.lang.reflect.Field) f).set(o, v);
    }

    public static void fieldSetInt(Object f, Object o, int v) throws IllegalAccessException {
        CALLS.add("fieldSetInt");
        if (o != KEPT) ((java.lang.reflect.Field) f).setInt(o, v);
    }

    public static void fieldSetBoolean(Object f, Object o, boolean v) {
        CALLS.add("fieldSetBoolean");
    }

    public static void unsafePutObject(Object u, Object o, long offset, Object v) {
        CALLS.add("unsafePutObject");
        if (o != KEPT) ((sun.misc.Unsafe) u).putObject(o, offset, v);
    }

    public static void unsafePutInt(Object u, Object o, long offset, int v) {
        CALLS.add("unsafePutInt");
        if (o != KEPT) ((sun.misc.Unsafe) u).putInt(o, offset, v);
    }

    public static Object removalOf(Object e) {
        CALLS.add("removalOf");
        var r = ((net.minecraft.world.entity.Entity) e).removalReason;
        return r == null && e == KEPT ? net.minecraft.world.entity.Entity.RemovalReason.KILLED : r;
    }

    public static void setCanceled(Object event, boolean c) {
        CALLS.add("setCanceled");
        if (c && event instanceof net.minecraftforge.event.entity.EntityEvent e && e.entity == KEPT) return;
        ((net.minecraftforge.eventbus.api.Event) event).setCanceled(c);
    }

    private Keep() {
    }
}
