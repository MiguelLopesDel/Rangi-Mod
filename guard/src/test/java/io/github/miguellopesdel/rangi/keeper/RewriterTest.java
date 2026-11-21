package io.github.miguellopesdel.rangi.keeper;

import io.github.miguellopesdel.rangi.keep.Keep;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RewriterTest {
    private static final Rewriter REWRITER = new Rewriter(true);
    private Class<?> attacker;

    @BeforeEach
    void rewriteTheAttacker() throws Exception {
        Keep.CALLS.clear();
        Keep.KEPT = null;
        byte[] original;
        try (InputStream in = RewriterTest.class.getResourceAsStream("/sample/Attacker.class")) {
            original = in.readAllBytes();
        }
        assertTrue(REWRITER.wants(original), "the attacker is found");
        ClassNode node = new ClassNode();
        new ClassReader(original).accept(node, 0);
        assertTrue(REWRITER.rewrite(node) > 0);
        ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected ClassLoader getClassLoader() {
                return RewriterTest.class.getClassLoader();
            }
        };
        node.accept(w);
        byte[] rewritten = w.toByteArray();
        attacker = new ClassLoader(RewriterTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.equals("sample.Attacker")) return defineClass(name, rewritten, 0, rewritten.length);
                return super.loadClass(name, resolve);
            }
        }.loadClass("sample.Attacker");
    }

    private void call(String method, Object... args) throws Exception {
        for (Method m : attacker.getMethods()) if (m.getName().equals(method)) {
            m.invoke(null, args);
            return;
        }
        throw new NoSuchMethodException(method);
    }

    @Test
    void theKeptEntitysFieldsAreNotWritten() throws Exception {
        Entity kept = new Entity();
        Keep.KEPT = kept;
        var uuid = kept.uuid;
        call("erase", kept);
        assertNull(kept.removalReason);
        assertEquals(uuid, kept.uuid);
        assertEquals(7, kept.id);
    }

    @Test
    void anyOtherEntityIsWrittenAsBefore() throws Exception {
        Entity other = new Entity();
        Keep.KEPT = new Entity();
        call("erase", other);
        assertEquals(Entity.RemovalReason.KILLED, other.removalReason);
        assertNull(other.uuid);
        assertEquals(-2147483647, other.id);
    }

    @Test
    void aNewTickMapKeepsTheKeptOne() throws Exception {
        Entity kept = new Entity();
        Keep.KEPT = kept;
        ServerLevel level = new ServerLevel();
        level.entityTickList.active.put(kept.id, kept);
        call("swap", level, kept);
        assertTrue(Keep.CALLS.contains("adjust " + Kept.TICK_ACTIVE));
        assertNotNull(level.entityTickList.active.get(kept.id));
    }

    @Test
    void removalsFromTheWorldGoThroughTheKeep() throws Exception {
        Entity kept = new Entity();
        Keep.KEPT = kept;
        ServerLevel level = new ServerLevel();
        level.navigatingMobs.add(kept);
        call("pull", level, kept);
        assertTrue(level.navigatingMobs.contains(kept));
        assertTrue(Keep.CALLS.contains("removes"));
        assertTrue(Keep.CALLS.contains("removeInt"));
    }

    @Test
    void reflectionAndUnsafeGoThroughTheKeep() throws Exception {
        Entity kept = new Entity();
        Keep.KEPT = kept;
        call("reflect", kept);
        call("unsafe", kept);
        assertEquals(7, kept.id);
        assertNotNull(kept.uuid);
        assertTrue(Keep.CALLS.containsAll(java.util.List.of("fieldSetInt", "fieldSet", "unsafePutInt")));
    }

    @Test
    void codeThatDoesNotReachTheWorldIsLeftAsItIs() throws Exception {
        Map<String, Integer> m = new HashMap<>(Map.of("x", 1));
        Method harmless = attacker.getMethod("harmless", Map.class);
        assertEquals(0, harmless.invoke(null, m));
        assertFalse(Keep.CALLS.contains("remove"));
    }

    @Test
    void aFieldThatOnlySharesItsNameIsNotTouched() throws Exception {
        byte[] screen;
        try (InputStream in = RewriterTest.class.getResourceAsStream("/sample/Screen.class")) {
            screen = in.readAllBytes();
        }
        assertFalse(REWRITER.wants(screen));
        ClassNode node = new ClassNode();
        new ClassReader(screen).accept(node, 0);
        assertEquals(0, REWRITER.rewrite(node));
    }

    @Test
    void readingTheRefusedRemovalDoesNotFallOver() throws Exception {
        Entity kept = new Entity();
        Keep.KEPT = kept;
        for (Method m : attacker.getMethods()) if (m.getName().equals("shouldDestroy")) assertTrue((Boolean) m.invoke(null, kept));
        assertNull(kept.removalReason);
    }

    @Test
    void eventsAboutTheKeptAreNotCancelled() throws Exception {
        Entity kept = new Entity();
        Keep.KEPT = kept;
        var about = new net.minecraftforge.event.entity.EntityEvent(kept);
        var other = new net.minecraftforge.event.entity.EntityEvent(new Entity());
        call("stopTick", about);
        call("stopTick", other);
        assertFalse(about.canceled);
        assertTrue(other.canceled);
    }

    @Test
    void theKeptIsNotMarkedDead() throws Exception {
        var kept = new net.minecraft.world.entity.LivingEntity();
        Keep.KEPT = kept;
        call("markDead", kept);
        assertFalse(kept.dead);
        assertEquals(0, kept.deathTime);
    }

    @Test
    void theKeptIsNotFrozen() throws Exception {
        var kept = new net.minecraft.world.entity.LivingEntity();
        Keep.KEPT = kept;
        call("freeze", kept);
        assertTrue(kept.canUpdate);
        assertEquals(40, kept.tickCount);
        assertEquals(1.5, kept.xo);
        assertEquals(.25F, kept.oAttackAnim);
    }

    @Test
    void anyOtherIsFrozenAsBefore() throws Exception {
        var other = new net.minecraft.world.entity.LivingEntity();
        Keep.KEPT = new net.minecraft.world.entity.LivingEntity();
        call("freeze", other);
        assertFalse(other.canUpdate);
        assertEquals(0, other.tickCount);
        assertTrue(Double.isNaN(other.xo));
        assertEquals(Float.MAX_VALUE, other.oAttackAnim);
    }
}
