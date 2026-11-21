package io.github.miguellopesdel.rangi.keeper;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Finds and rewrites the code of other mods that could erase what is kept behind the game's back. Each such
 * place becomes a call to the mod's runtime (Keep), which does exactly what the code did for anything else,
 * and refuses it for what is kept:
 * <ul>
 *     <li>writing a kept field (an entity's identity, or whether it has left the world);</li>
 *     <li>putting a new collection in place of one of the world's own (the kept one is put back in it);</li>
 *     <li>removing from a collection, in code that reaches into the world's inner collections;</li>
 *     <li>writing a field by reflection or through Unsafe;</li>
 *     <li>cancelling an event about something kept (its tick, its joining the world);</li>
 *     <li>reading whether something kept has left the world, right after being refused to write it: it reads
 *     as having left, so code that goes on from there does not fall over (what it then does is refused).</li>
 * </ul>
 */
public final class Rewriter {
    /** The runtime the rewritten code calls (in the mod). */
    static final String KEEP = "io/github/miguellopesdel/rangi/keep/Keep";
    private static final byte[][] HINTS = {bytes("net/minecraft/"), bytes("sun/misc/Unsafe"), bytes("java/lang/reflect/Field")};

    private final Map<String, Kept.Field> written, world;

    /** @param readable whether the game runs with readable names (development) or intermediate ones. */
    public Rewriter(boolean readable) {
        written = Kept.byName(Kept.WRITTEN, readable);
        world = Kept.byName(Kept.WORLD, readable);
    }

    // ------------------------------------------------------------------ finding

    /** Whether a class needs rewriting (a quick look at its bytes first, then at what its code does). */
    public boolean wants(byte[] bytes) {
        boolean hinted = false;
        for (byte[] hint : HINTS) if (contains(bytes, hint)) hinted = true;
        if (!hinted) return false;
        boolean[] found = {false};
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitFieldInsn(int opcode, String owner, String fname, String fdesc) {
                        if (opcode == Opcodes.PUTFIELD && kept(written, owner, fname, fdesc) != null) found[0] = true;
                        if (reachesWorld(owner, fname, fdesc)) found[0] = true;
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String mname, String mdesc, boolean itf) {
                        if (reflective(owner, mname, mdesc) != null || unsafe(owner, mname, mdesc) != null) found[0] = true;
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found[0];
    }

    // ------------------------------------------------------------------ rewriting

    /** Rewrites a class in place; how many places it changed. */
    public int rewrite(ClassNode node) {
        int changed = 0;
        for (MethodNode m : node.methods) {
            if (m.instructions == null || m.instructions.size() == 0) continue;
            boolean world = false;
            for (AbstractInsnNode i : m.instructions) {
                if (i instanceof FieldInsnNode f && (reachesWorld(f.owner, f.name, f.desc) || kept(written, f.owner, f.name, f.desc) != null)) world = true;
            }
            for (AbstractInsnNode i = m.instructions.getFirst(); i != null; ) {
                AbstractInsnNode next = i.getNext();
                if (i instanceof FieldInsnNode f && f.getOpcode() == Opcodes.PUTFIELD) {
                    Kept.Field k = kept(written, f.owner, f.name, f.desc);
                    if (k != null) {
                        if (k.index() < Kept.TICK_ACTIVE) guardWrite(m.instructions, f, k.index());
                        else adjustWrite(m.instructions, f, k.index());
                        changed++;
                    }
                } else if (i instanceof FieldInsnNode f && f.getOpcode() == Opcodes.GETFIELD) {
                    Kept.Field k = kept(written, f.owner, f.name, f.desc);
                    if (k != null && k.index() == Kept.REMOVAL) {
                        InsnList read = new InsnList();
                        read.add(new MethodInsnNode(Opcodes.INVOKESTATIC, KEEP, "removalOf", "(Ljava/lang/Object;)Ljava/lang/Object;", false));
                        read.add(new TypeInsnNode(Opcodes.CHECKCAST, Type.getType(f.desc).getInternalName()));
                        m.instructions.insert(f, read);
                        m.instructions.remove(f);
                        changed++;
                    }
                } else if (i instanceof MethodInsnNode c) {
                    String replacement = reflective(c.owner, c.name, c.desc);
                    if (replacement == null && c.name.equals("setCanceled") && c.desc.equals("(Z)V") && c.owner.startsWith("net/minecraftforge/"))
                        replacement = "setCanceled";
                    if (replacement == null) replacement = unsafe(c.owner, c.name, c.desc);
                    if (replacement == null && world) replacement = removal(c);
                    if (replacement != null) {
                        m.instructions.set(c, new MethodInsnNode(Opcodes.INVOKESTATIC, KEEP, replacement, staticDesc(c), false));
                        changed++;
                    }
                }
                i = next;
            }
            if (changed > 0) m.maxStack += 4;
        }
        return changed;
    }

    /** obj, value -> (refused ? drop both : PUTFIELD). A long or double value takes two slots. */
    private static void guardWrite(InsnList code, FieldInsnNode put, int index) {
        LabelNode write = new LabelNode(), done = new LabelNode();
        boolean wide = Type.getType(put.desc).getSize() == 2;
        InsnList before = new InsnList();
        if (wide) {
            // obj, vv -> vv, obj, vv -> vv, obj -> obj, vv, obj
            before.add(new InsnNode(Opcodes.DUP2_X1));
            before.add(new InsnNode(Opcodes.POP2));
            before.add(new InsnNode(Opcodes.DUP_X2));
        } else {
            // obj, v -> obj, v, obj, v -> obj, v, obj
            before.add(new InsnNode(Opcodes.DUP2));
            before.add(new InsnNode(Opcodes.POP));
        }
        before.add(new LdcInsnNode(index));
        before.add(new MethodInsnNode(Opcodes.INVOKESTATIC, KEEP, "refuses", "(Ljava/lang/Object;I)Z", false));
        before.add(new JumpInsnNode(Opcodes.IFEQ, write));
        if (wide) {
            before.add(new InsnNode(Opcodes.POP2));
            before.add(new InsnNode(Opcodes.POP));
        } else {
            before.add(new InsnNode(Opcodes.POP2));
        }
        before.add(new JumpInsnNode(Opcodes.GOTO, done));
        before.add(write);
        code.insertBefore(put, before);
        code.insert(put, done);
    }

    /** obj, value -> obj, adjust(obj, value) -> PUTFIELD. */
    private static void adjustWrite(InsnList code, FieldInsnNode put, int index) {
        InsnList before = new InsnList();
        before.add(new InsnNode(Opcodes.DUP2));
        before.add(new InsnNode(Opcodes.POP));
        before.add(new InsnNode(Opcodes.SWAP));
        before.add(new LdcInsnNode(index));
        before.add(new MethodInsnNode(Opcodes.INVOKESTATIC, KEEP, "adjust", "(Ljava/lang/Object;Ljava/lang/Object;I)Ljava/lang/Object;", false));
        before.add(new TypeInsnNode(Opcodes.CHECKCAST, Type.getType(put.desc).getInternalName()));
        code.insertBefore(put, before);
    }

    /** The receiver joins the arguments, every reference typed as Object (the runtime checks what it is). */
    private static String staticDesc(MethodInsnNode c) {
        Type[] args = Type.getArgumentTypes(c.desc);
        StringBuilder d = new StringBuilder("(Ljava/lang/Object;");
        for (Type a : args) d.append(a.getSort() == Type.OBJECT || a.getSort() == Type.ARRAY ? "Ljava/lang/Object;" : a.getDescriptor());
        Type r = Type.getReturnType(c.desc);
        d.append(')').append(r.getSort() == Type.OBJECT || r.getSort() == Type.ARRAY ? "Ljava/lang/Object;" : r.getDescriptor());
        return d.toString();
    }

    // ------------------------------------------------------------------ what is what

    /** The kept field this use is, or null (same name, type and owner: see Kept.Field#matches). */
    private static Kept.Field kept(Map<String, Kept.Field> fields, String owner, String name, String desc) {
        Kept.Field f = fields.get(name);
        return f != null && f.matches(owner, desc) ? f : null;
    }

    private boolean reachesWorld(String owner, String name, String desc) {
        Kept.Field w = kept(written, owner, name, desc);
        return kept(world, owner, name, desc) != null || w != null && w.index() >= Kept.TICK_ACTIVE;
    }

    /** The runtime's stand-in for a removal from a collection, or null. */
    static String removal(MethodInsnNode c) {
        if (!c.name.equals("remove") || !(c.owner.startsWith("java/util/") || c.owner.startsWith("it/unimi/dsi/fastutil/"))) return null;
        return switch (c.desc) {
            case "(Ljava/lang/Object;)Ljava/lang/Object;" -> "remove";
            case "(Ljava/lang/Object;)Z" -> "removes";
            case "(I)Ljava/lang/Object;" -> "removeInt";
            case "(J)Ljava/lang/Object;" -> "removeLong";
            default -> null;
        };
    }

    /** The runtime's stand-in for a field written by reflection, or null. */
    static String reflective(String owner, String name, String desc) {
        if (!owner.equals("java/lang/reflect/Field")) return null;
        return switch (name + desc) {
            case "set(Ljava/lang/Object;Ljava/lang/Object;)V" -> "fieldSet";
            case "setInt(Ljava/lang/Object;I)V" -> "fieldSetInt";
            case "setBoolean(Ljava/lang/Object;Z)V" -> "fieldSetBoolean";
            default -> null;
        };
    }

    /** The runtime's stand-in for a field written through Unsafe, or null. */
    static String unsafe(String owner, String name, String desc) {
        if (!owner.equals("sun/misc/Unsafe")) return null;
        return switch (name + desc) {
            case "putObject(Ljava/lang/Object;JLjava/lang/Object;)V" -> "unsafePutObject";
            case "putObjectVolatile(Ljava/lang/Object;JLjava/lang/Object;)V" -> "unsafePutObjectVolatile";
            case "putOrderedObject(Ljava/lang/Object;JLjava/lang/Object;)V" -> "unsafePutOrderedObject";
            case "putInt(Ljava/lang/Object;JI)V" -> "unsafePutInt";
            case "putIntVolatile(Ljava/lang/Object;JI)V" -> "unsafePutIntVolatile";
            case "putOrderedInt(Ljava/lang/Object;JI)V" -> "unsafePutOrderedInt";
            case "putBoolean(Ljava/lang/Object;JZ)V" -> "unsafePutBoolean";
            case "putBooleanVolatile(Ljava/lang/Object;JZ)V" -> "unsafePutBooleanVolatile";
            default -> null;
        };
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static boolean contains(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= hay.length; i++) {
            for (int j = 0; j < needle.length; j++) if (hay[i + j] != needle[j]) continue outer;
            return true;
        }
        return false;
    }
}
