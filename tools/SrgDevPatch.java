import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Second step for obfuscated mods that resolve Minecraft methods at runtime by SRG name
 * (invokedynamic bootstraps calling {@code Lookup.findVirtual(owner, "m_123_", type)}): fine in
 * production, where the game runs on SRG names, but "no such method" in a dev run.
 *
 * <p>Every {@code Lookup.findVirtual/findStatic/findSpecial} call in the jar is redirected to a
 * helper class added to the jar, which translates SRG method names to Mojang ones (a table
 * built from the dev mappings, stored in the jar) before looking them up.
 *
 * <p>usage: java -cp asm.jar SrgDevPatch.java &lt;jar&gt; &lt;namedToIntermediate.tsrg&gt; &lt;helper package, a/b/c&gt;
 */
public final class SrgDevPatch {
    private static final String LOOKUP = "java/lang/invoke/MethodHandles$Lookup";
    private static final Set<String> FINDS = Set.of("findVirtual", "findStatic", "findSpecial");
    private static final String TABLE = "rangi_dev_srg_methods.txt";

    public static void main(String[] args) throws Exception {
        Path jar = Path.of(args[0]);
        Path tsrg = Path.of(args[1]);
        String pkg = args[2];
        String helper = pkg + "/RangiDevSrgLookup";

        Path out = Files.createTempFile("srgdev", ".jar");
        int redirected = 0;
        try (ZipFile src = new ZipFile(jar.toFile());
             ZipOutputStream dst = new ZipOutputStream(Files.newOutputStream(out))) {
            var entries = src.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (e.getName().equals(helper + ".class") || e.getName().equals(TABLE)) {
                    continue; // re-run: replaced below
                }
                byte[] data = src.getInputStream(e).readAllBytes();
                if (e.getName().endsWith(".class")) {
                    int[] count = {0};
                    byte[] patched = redirect(data, helper, count);
                    if (count[0] > 0) {
                        data = patched;
                        redirected += count[0];
                    }
                }
                dst.putNextEntry(new ZipEntry(e.getName()));
                dst.write(data);
                dst.closeEntry();
            }
            dst.putNextEntry(new ZipEntry(TABLE));
            dst.write(table(tsrg));
            dst.closeEntry();
            dst.putNextEntry(new ZipEntry(helper + ".class"));
            dst.write(compileHelper(pkg));
            dst.closeEntry();
        }
        Files.move(out, jar, StandardCopyOption.REPLACE_EXISTING);
        System.out.println(jar.getFileName() + ": " + redirected + " runtime lookups redirected");
    }

    private static byte[] redirect(byte[] data, String helper, int[] count) {
        ClassReader reader = new ClassReader(data);
        ClassWriter writer = new ClassWriter(reader, 0);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, desc, sig, ex)) {
                    @Override
                    public void visitMethodInsn(int op, String owner, String m, String d, boolean itf) {
                        if (op == Opcodes.INVOKEVIRTUAL && owner.equals(LOOKUP) && FINDS.contains(m)) {
                            count[0]++;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, helper, m, "(L" + LOOKUP + ";" + d.substring(1), false);
                        } else {
                            super.visitMethodInsn(op, owner, m, d, itf);
                        }
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }

    /** "srg mojang" per line, methods only (SRG method names are unique across the game). */
    private static byte[] table(Path tsrg) throws IOException {
        Pattern member = Pattern.compile("^\\t(\\S+) \\(\\S* (m_\\d+_)$");
        StringBuilder sb = new StringBuilder();
        for (String line : Files.readAllLines(tsrg)) {
            Matcher m = member.matcher(line);
            if (m.find()) {
                sb.append(m.group(2)).append(' ').append(m.group(1)).append('\n');
            }
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] compileHelper(String pkg) throws IOException {
        String source = """
                package %s;

                import java.lang.invoke.MethodHandle;
                import java.lang.invoke.MethodHandles;
                import java.lang.invoke.MethodType;
                import java.util.HashMap;
                import java.util.Map;

                /** Dev runs only (added by Rangi's SrgDevPatch): SRG method names to Mojang ones. */
                public final class RangiDevSrgLookup {
                    private static volatile Map<String, String> names;

                    private RangiDevSrgLookup() {
                    }

                    static String remap(String name) {
                        if (name == null || !name.startsWith("m_")) {
                            return name;
                        }
                        Map<String, String> m = names;
                        if (m == null) {
                            m = new HashMap<>();
                            try (var in = RangiDevSrgLookup.class.getResourceAsStream("/%s")) {
                                for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\\n")) {
                                    int space = line.indexOf(' ');
                                    if (space > 0) {
                                        m.put(line.substring(0, space), line.substring(space + 1));
                                    }
                                }
                            } catch (Exception e) {
                                throw new IllegalStateException(e);
                            }
                            names = m;
                        }
                        return m.getOrDefault(name, name);
                    }

                    public static MethodHandle findVirtual(MethodHandles.Lookup l, Class<?> c, String n, MethodType t)
                            throws NoSuchMethodException, IllegalAccessException {
                        return l.findVirtual(c, remap(n), t);
                    }

                    public static MethodHandle findStatic(MethodHandles.Lookup l, Class<?> c, String n, MethodType t)
                            throws NoSuchMethodException, IllegalAccessException {
                        return l.findStatic(c, remap(n), t);
                    }

                    public static MethodHandle findSpecial(MethodHandles.Lookup l, Class<?> c, String n, MethodType t, Class<?> caller)
                            throws NoSuchMethodException, IllegalAccessException {
                        return l.findSpecial(c, remap(n), t, caller);
                    }
                }
                """.formatted(pkg.replace('/', '.'), TABLE);
        Path dir = Files.createTempDirectory("srgdev-helper");
        Path file = dir.resolve("RangiDevSrgLookup.java");
        Files.writeString(file, source);
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int rc = javac.run(null, null, err, "--release", "17", "-d", dir.toString(), file.toString());
        if (rc != 0) {
            throw new IllegalStateException(err.toString());
        }
        List<Path> classes = new ArrayList<>();
        try (var walk = Files.walk(dir)) {
            walk.filter(p -> p.toString().endsWith("RangiDevSrgLookup.class")).forEach(classes::add);
        }
        return Files.readAllBytes(classes.get(0));
    }
}
