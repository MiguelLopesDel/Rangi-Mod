package io.github.miguellopesdel.rangi.devtools;

import com.sun.jdi.Bootstrap;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.connect.AttachingConnector;
import com.sun.management.HotSpotDiagnosticMXBean;
import javax.tools.ToolProvider;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Verifies real structural replacement on a live object in a disposable JBR, without starting a game. */
public final class StructuralHotswapCheck {
    private StructuralHotswapCheck() { }

    public static void main(String[] args) throws Exception {
        if (!System.getProperty("java.vendor").contains("JetBrains"))
            throw new IllegalStateException("Use the project's JetBrains Runtime toolchain");
        Path work = Files.createTempDirectory("rangi-structural-hotswap-");
        Path classes = work.resolve("classes"); Files.createDirectories(classes);
        compile(work, classes, false);
        int port;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) { port = socket.getLocalPort(); }
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-XX:+AllowEnhancedClassRedefinition", "-XX:HotswapAgent=external",
                "-javaagent:" + Path.of(args[0]).toAbsolutePath() + "=propertiesFilePath=" + Path.of(args[1]).toAbsolutePath(),
                "-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:" + port));
        for (String module : List.of("java.base/java.lang", "java.base/java.lang.reflect", "java.base/java.io",
                "java.base/java.net", "java.base/jdk.internal.loader", "java.base/sun.security.action",
                "java.desktop/java.beans", "java.desktop/com.sun.beans", "java.desktop/com.sun.beans.introspect",
                "java.desktop/com.sun.beans.util")) command.add("--add-opens=" + module + "=ALL-UNNAMED");
        command.addAll(List.of("-cp", System.getProperty("java.class.path"), Target.class.getName(), classes.toString()));
        Process child = new ProcessBuilder(command).redirectErrorStream(true).start();
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(child.getInputStream()))) {
            boolean ready = false;
            for (String line; (line = reader.readLine()) != null;) {
                output.append(line).append('\n');
                if (line.equals("READY")) { ready = true; break; }
            }
            if (!ready) throw new IllegalStateException("Probe failed to start:\n" + output);
            compile(work, classes, true);
            AttachingConnector connector = Bootstrap.virtualMachineManager().attachingConnectors().stream()
                    .filter(c -> c.transport().name().equals("dt_socket")).findFirst().orElseThrow();
            var options = connector.defaultArguments();
            options.get("hostname").setValue("127.0.0.1"); options.get("port").setValue(Integer.toString(port));
            boolean hierarchyChanged = false;
            VirtualMachine vm = connector.attach(options);
            try {
                Map<ReferenceType, byte[]> changes = new HashMap<>();
                for (String name : List.of("Second", "Subject")) {
                    ReferenceType type = vm.classesByName("capabilities." + name).get(0);
                    changes.put(type, Files.readAllBytes(classes.resolve("capabilities/" + name + ".class")));
                }
                vm.redefineClasses(changes);
                Path subject = work.resolve("Subject.java");
                Files.writeString(subject, Files.readString(subject).replace("extends OldBase", "extends NewBase"));
                if (ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "17", "-cp",
                        classes.toString(), "-d", classes.toString(), subject.toString()) != 0)
                    throw new IllegalStateException("Unable to compile superclass fixture");
                try {
                    vm.redefineClasses(Map.of(vm.classesByName("capabilities.Subject").get(0),
                            Files.readAllBytes(classes.resolve("capabilities/Subject.class"))));
                    hierarchyChanged = true;
                } catch (UnsupportedOperationException expected) {
                    if (!expected.getMessage().contains("hierarchy")) throw expected;
                }
            } finally { vm.dispose(); }
            child.getOutputStream().write(((hierarchyChanged ? "NewBase" : "OldBase") + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8)); child.getOutputStream().flush();
            if (!child.waitFor(10, TimeUnit.SECONDS)) throw new IllegalStateException("Probe timed out");
            for (String line; (line = reader.readLine()) != null;) output.append(line).append('\n');
            if (child.exitValue() != 0 || !output.toString().contains("STRUCTURAL_HOTSWAP_OK"))
                throw new IllegalStateException("Structural replacement failed:\n" + output);
            System.out.println("STRUCTURAL_HOTSWAP_OK: existing instance; fields; method bodies; added/removed methods;");
            System.out.println("  interface default methods; adding implements; loading a new class.");
            System.out.println(hierarchyChanged ? "SUPERCLASS_CHANGE_OK" : "SUPERCLASS_CHANGE_REQUIRES_RESTART");
            System.out.println("Runtime: " + System.getProperty("java.runtime.version"));
        } finally {
            child.destroyForcibly();
            try (var paths = Files.walk(work)) {
                for (Path p : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }

    private static void compile(Path work, Path output, boolean updated) throws Exception {
        Map<String, String> sources = new java.util.LinkedHashMap<>();
        sources.put("First", "public interface First {}");
        sources.put("Second", updated ? "public interface Second { default String addedDefault() { return \"interface\"; } }" : "public interface Second {}");
        sources.put("OldBase", "public class OldBase { public String base() { return \"old-base\"; } }");
        sources.put("NewBase", "public class NewBase { public String base() { return \"new-base\"; } }");
        sources.put("Subject", updated
                ? "public class Subject extends OldBase implements First, Second { public int addedField; public String value() { return \"after\"; } public String added() { return new LateType().value(); } }"
                : "public class Subject extends OldBase implements First { public int removedField; public String value() { return \"before\"; } public String removed() { return \"removed\"; } }");
        if (updated) sources.put("LateType", "public class LateType { public String value() { return \"late\"; } }");
        List<String> arguments = new ArrayList<>(List.of("--release", "17", "-d", output.toString()));
        for (var source : sources.entrySet()) {
            Path file = work.resolve(source.getKey() + ".java");
            Files.writeString(file, "package capabilities; " + source.getValue()); arguments.add(file.toString());
        }
        if (ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new)) != 0)
            throw new IllegalStateException("Unable to compile structural fixtures");
    }

    public static final class Target {
        public static void main(String[] args) throws Exception {
            var diagnostic = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
            if (!Boolean.parseBoolean(diagnostic.getVMOption("AllowEnhancedClassRedefinition").getValue()))
                throw new AssertionError("Enhanced redefinition is disabled");
            try (var loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()})) {
                Class<?> type = Class.forName("capabilities.Subject", true, loader);
                Object existing = type.getConstructor().newInstance();
                Class.forName("capabilities.NewBase", true, loader);
                Class<?> second = Class.forName("capabilities.Second", true, loader);
                // Populate reflection caches before redefining the same live instance.
                type.getDeclaredMethods(); type.getDeclaredFields();
                if (!type.getMethod("value").invoke(existing).equals("before")) throw new AssertionError();
                System.out.println("READY"); System.out.flush();
                String expectedBase = new BufferedReader(new InputStreamReader(System.in)).readLine();
                if (!type.getSuperclass().getSimpleName().equals(expectedBase)) throw new AssertionError("extends");
                if (!second.isInstance(existing)) throw new AssertionError("implements");
                if (!type.getMethod("base").invoke(existing).equals(expectedBase.equals("NewBase") ? "new-base" : "old-base")) throw new AssertionError("base dispatch");
                if (!type.getMethod("value").invoke(existing).equals("after")) throw new AssertionError("method body");
                if (!type.getMethod("added").invoke(existing).equals("late")) throw new AssertionError("added method/class");
                if (!second.getMethod("addedDefault").invoke(existing).equals("interface")) throw new AssertionError("interface method");
                type.getField("addedField");
                try { type.getField("removedField"); throw new AssertionError("removed field"); } catch (NoSuchFieldException expected) { }
                try { type.getMethod("removed"); throw new AssertionError("removed method"); } catch (NoSuchMethodException expected) { }
                System.out.println("STRUCTURAL_HOTSWAP_OK");
            }
        }
    }
}
