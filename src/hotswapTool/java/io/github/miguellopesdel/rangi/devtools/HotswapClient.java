package io.github.miguellopesdel.rangi.devtools;

import com.sun.jdi.Bootstrap;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.connect.AttachingConnector;
import com.sun.jdi.connect.Connector;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.CRC32;

/**
 * Command-line hotswap: attaches to a running game over JDWP and redefines every compiled
 * class that changed since the last swap. With the JetBrains Runtime started with
 * -XX:+AllowEnhancedClassRedefinition this includes structural changes (new methods,
 * fields and additional interfaces; replacing a superclass still requires a restart).
 *
 * <p>Args: port, classes dir, resources dir, state file.
 */
public final class HotswapClient {
    private HotswapClient() {
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);
        Path classesDir = Path.of(args[1]);
        Path resourcesDir = Path.of(args[2]);
        Path stateFile = Path.of(args[3]);

        Properties state = new Properties();
        if (Files.exists(stateFile)) {
            try (InputStream in = Files.newInputStream(stateFile)) {
                state.load(in);
            }
        }
        Map<String, String> classHashes = hashes(classesDir, ".class");
        Map<String, String> resourceHashes = hashes(resourcesDir, "");

        // First run against this game: everything looks "changed". Reload the loaded classes
        // anyway (harmless), but don't report mixins/resources that were never edited.
        boolean baseline = state.isEmpty();
        List<String> changedClasses = changed(classHashes, state, "class:");
        List<String> changedResources = changed(resourceHashes, state, "res:");
        if (changedClasses.isEmpty() && changedResources.isEmpty()) {
            System.out.println("[hotswap] nothing changed");
            return;
        }

        VirtualMachine vm = attach(port);
        if (vm == null) {
            System.out.println("[hotswap] no game listening on 127.0.0.1:" + port
                    + " - start it with ./gradlew runClient (or runServer)");
            return;
        }

        Map<ReferenceType, byte[]> redefinitions = new HashMap<>();
        List<String> swapped = new ArrayList<>();
        List<String> notLoaded = new ArrayList<>();
        List<String> needRestart = new ArrayList<>();
        try {
            for (String rel : changedClasses) {
                String className = rel.substring(0, rel.length() - ".class".length()).replace('/', '.');
                if (className.contains(".mixin.")) {
                    if (!baseline) {
                        needRestart.add(className);
                    }
                    continue;
                }
                List<ReferenceType> types = vm.classesByName(className);
                if (types.isEmpty()) {
                    notLoaded.add(className);
                    continue;
                }
                byte[] bytes = Files.readAllBytes(classesDir.resolve(rel));
                for (ReferenceType type : types) {
                    redefinitions.put(type, bytes);
                }
                swapped.add(className);
            }
            if (!redefinitions.isEmpty()) {
                vm.redefineClasses(redefinitions);
            }
        } catch (Throwable t) {
            System.out.println("[hotswap] FAILED: " + t);
            System.out.println("[hotswap] the game keeps the previous code; fix it or restart the game");
            vm.dispose();
            System.exit(1);
            return;
        }
        vm.dispose();

        if (!baseline) {
            swapped.forEach(c -> System.out.println("[hotswap] reloaded   " + c));
            notLoaded.forEach(c -> System.out.println("[hotswap] new/unused " + c + " (loads from disk when first used)"));
        }
        needRestart.forEach(c -> System.out.println("[hotswap] RESTART   " + c + " (mixins are applied only at class load)"));
        if (baseline) {
            System.out.println("[hotswap] first run: baseline saved, " + swapped.size() + " loaded classes refreshed");
        } else if (!changedResources.isEmpty()) {
            System.out.println("[hotswap] " + changedResources.size()
                    + " resource(s) changed - press F3+T in game (or /reload for data)");
        }

        classHashes.forEach((k, v) -> state.setProperty("class:" + k, v));
        resourceHashes.forEach((k, v) -> state.setProperty("res:" + k, v));
        Files.createDirectories(stateFile.getParent());
        try (OutputStream out = Files.newOutputStream(stateFile)) {
            state.store(out, "hotswap state");
        }
    }

    private static VirtualMachine attach(int port) throws Exception {
        AttachingConnector connector = Bootstrap.virtualMachineManager().attachingConnectors().stream()
                .filter(c -> c.transport().name().equals("dt_socket"))
                .findFirst()
                .orElseThrow();
        Map<String, Connector.Argument> arguments = connector.defaultArguments();
        arguments.get("hostname").setValue("127.0.0.1");
        arguments.get("port").setValue(Integer.toString(port));
        if (arguments.containsKey("timeout")) {
            arguments.get("timeout").setValue("3000");
        }
        try {
            return connector.attach(arguments);
        } catch (IOException e) {
            return null;
        }
    }

    private static List<String> changed(Map<String, String> current, Properties state, String prefix) {
        List<String> out = new ArrayList<>();
        current.forEach((rel, hash) -> {
            if (!hash.equals(state.getProperty(prefix + rel))) {
                out.add(rel);
            }
        });
        return out;
    }

    private static Map<String, String> hashes(Path root, String suffix) throws IOException {
        Map<String, String> out = new TreeMap<>();
        if (!Files.isDirectory(root)) {
            return out;
        }
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
                String rel = root.relativize(file).toString().replace('\\', '/');
                if (rel.endsWith(suffix)) {
                    CRC32 crc = new CRC32();
                    byte[] bytes = Files.readAllBytes(file);
                    crc.update(bytes);
                    out.put(rel, bytes.length + ":" + Long.toHexString(crc.getValue()));
                }
            }
        }
        return out;
    }
}
