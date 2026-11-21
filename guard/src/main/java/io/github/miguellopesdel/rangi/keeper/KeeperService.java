package io.github.miguellopesdel.rangi.keeper;

import cpw.mods.modlauncher.api.IEnvironment;
import cpw.mods.modlauncher.api.ITransformationService;
import cpw.mods.modlauncher.api.ITransformer;
import cpw.mods.modlauncher.api.ITransformerVotingContext;
import cpw.mods.modlauncher.api.TransformerVoteResult;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.moddiscovery.ModFileInfo;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The keeper, as the launcher sees it. Once every mod has been found (and before any of their classes is
 * loaded), it looks through their code for what could erase what is kept behind the game's back (see Rewriter),
 * and has exactly those classes rewritten as they load. The game's own code, the loader's and the mod's are
 * left as they are.
 */
public final class KeeperService implements ITransformationService {
    private static final Logger LOG = LogManager.getLogger("rangi keeper");
    /** Mods whose code is never rewritten: the game, the loader, and the mod the keeper belongs to. */
    private static final Set<String> TRUSTED = Set.of("minecraft", "forge", "rangi");

    @Override
    public String name() {
        return "rangikeeper";
    }

    @Override
    public void initialize(IEnvironment environment) {
    }

    @Override
    public void onLoad(IEnvironment env, Set<String> otherServices) {
    }

    @Override
    @SuppressWarnings("rawtypes")
    public List<ITransformer> transformers() {
        long start = System.nanoTime();
        Rewriter rewriter = new Rewriter(!FMLLoader.isProduction());
        Set<String> targets = new HashSet<>();
        int looked = 0;
        for (ModFileInfo file : FMLLoader.getLoadingModList().getModFiles()) {
            if (file.getMods().stream().anyMatch(m -> TRUSTED.contains(m.getModId()))) continue;
            Path root = file.getFile().getSecureJar().getRootPath();
            try (Stream<Path> all = Files.walk(root)) {
                for (Path p : (Iterable<Path>) all.filter(q -> q.toString().endsWith(".class"))::iterator) {
                    looked++;
                    try {
                        if (rewriter.wants(Files.readAllBytes(p))) {
                            String name = root.relativize(p).toString().replace('\\', '/');
                            targets.add(name.substring(0, name.length() - ".class".length()).replace('/', '.'));
                        }
                    } catch (IOException | RuntimeException e) {
                        LOG.debug("Could not look at {}: {}", p, e.toString());
                    }
                }
            } catch (IOException e) {
                LOG.warn("Could not look through {}: {}", file.getFile().getFilePath(), e.toString());
            }
        }
        LOG.info("Looked at {} classes in {} ms: {} to keep watch in", looked, (System.nanoTime() - start) / 1_000_000, targets.size());
        targets.stream().sorted().forEach(t -> LOG.debug("watching {}", t));
        if (targets.isEmpty()) return List.of();
        return List.of(new Transformer(rewriter, targets));
    }

    /** Rewrites the classes found, as they load. */
    private record Transformer(Rewriter rewriter, Set<String> classes) implements ITransformer<ClassNode> {
        @Override
        public ClassNode transform(ClassNode input, ITransformerVotingContext context) {
            int changed = rewriter.rewrite(input);
            if (changed > 0) LOG.debug("{}: {} places kept watch over", input.name, changed);
            return input;
        }

        @Override
        public TransformerVoteResult castVote(ITransformerVotingContext context) {
            return TransformerVoteResult.YES;
        }

        @Override
        public Set<Target> targets() {
            Set<Target> out = new HashSet<>();
            for (String c : classes) out.add(Target.targetClass(c));
            return out;
        }
    }
}
