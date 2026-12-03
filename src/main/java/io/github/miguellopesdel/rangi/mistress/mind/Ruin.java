package io.github.miguellopesdel.rangi.mistress.mind;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import io.github.miguellopesdel.rangi.mistress.Mistress;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * Destruction Amaya notices: blocks the world loses near her, gathered into one happening per place and moment, told
 * by how large it was (a creeper's pit to land torn away to the horizon), and whether it looked natural (a creature,
 * lightning, fire) or not (a set charge, a blast with no source, ground that simply vanished). She turns to look when
 * it is in sight, and feels the largest from far off.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class Ruin {
    /** Read by the chunk hook on every block written: false unless she is with someone (nothing else is done). */
    public static volatile boolean watching;

    /** A happening ends after this quiet (ticks); fewer blocks than this, with no blast, is nothing (a sand fall, a dug hole). */
    static final int QUIET = 40, LEAST = 12;
    /** Changes this close to a happening (blocks) are part of it. */
    static final int JOINS = 16;
    /** How far she sees destruction plainly, and how far a destruction of n blocks is felt: SEEN + FELT * sqrt(n). */
    static final double SEEN = 128, FELT = 6, FARTHEST = 3000;
    /** Happenings followed at once, and blasts remembered to give a happening its cause (ticks). */
    static final int MOST = 32, BLAST_KEPT = 200;

    private static final class Happening {
        final ServerLevel level;
        int minX, minY, minZ, maxX, maxY, maxZ;
        int vanished, burned, flooded;
        double sx, sy, sz;
        long last;

        Happening(ServerLevel level, BlockPos p, long now) {
            this.level = level;
            minX = maxX = p.getX();
            minY = maxY = p.getY();
            minZ = maxZ = p.getZ();
            last = now;
        }

        boolean near(BlockPos p) {
            return p.getX() >= minX - JOINS && p.getX() <= maxX + JOINS && p.getY() >= minY - JOINS && p.getY() <= maxY + JOINS
                    && p.getZ() >= minZ - JOINS && p.getZ() <= maxZ + JOINS;
        }

        void add(BlockPos p, BlockState after, long now) {
            minX = Math.min(minX, p.getX());
            minY = Math.min(minY, p.getY());
            minZ = Math.min(minZ, p.getZ());
            maxX = Math.max(maxX, p.getX());
            maxY = Math.max(maxY, p.getY());
            maxZ = Math.max(maxZ, p.getZ());
            if (after.is(BlockTags.FIRE)) burned++;
            else if (!after.getFluidState().isEmpty()) flooded++;
            else vanished++;
            sx += p.getX();
            sy += p.getY();
            sz += p.getZ();
            last = now;
        }

        int count() {
            return vanished + burned + flooded;
        }

        Vec3 center() {
            int n = count();
            return new Vec3(sx / n + .5, sy / n + .5, sz / n + .5);
        }

        int across() {
            return Math.max(maxX - minX, maxZ - minZ) + 1;
        }
    }

    /** A blast seen go off: what set it, and whether that is a thing of the world. */
    private record Blast(ServerLevel level, Vec3 at, String cause, boolean natural, long tick) {
    }

    private static final List<Happening> HAPPENINGS = new ArrayList<>();
    private static final List<Blast> BLASTS = new ArrayList<>();

    private Ruin() {
    }

    /** From the chunk hook: a block changed. Only a solid block lost (to air, fire or a fluid) counts. */
    public static void changed(Level level, BlockPos pos, BlockState before, BlockState after) {
        if (!(level instanceof ServerLevel server) || !server.getServer().isSameThread()) return;
        if (!lost(before, after)) return;
        long now = server.getGameTime();
        for (Happening h : HAPPENINGS) {
            if (h.level == server && h.near(pos)) {
                h.add(pos, after, now);
                return;
            }
        }
        if (HAPPENINGS.size() >= MOST) return;
        Happening h = new Happening(server, pos, now);
        h.add(pos, after, now);
        HAPPENINGS.add(h);
    }

    static boolean lost(BlockState before, BlockState after) {
        if (before.isAir() || !before.getFluidState().isEmpty() || before.canBeReplaced() || before.is(BlockTags.LEAVES)
                || before.is(BlockTags.FIRE)) return false;
        return after.isAir() || after.is(BlockTags.FIRE) || !after.getFluidState().isEmpty();
    }

    @SubscribeEvent
    public static void blast(ExplosionEvent.Detonate event) {
        if (!watching || !(event.getLevel() instanceof ServerLevel level)) return;
        Entity direct = event.getExplosion().getDirectSourceEntity();
        Entity indirect = event.getExplosion().getIndirectSourceEntity();
        String cause;
        boolean natural;
        if (direct instanceof Creeper) {
            cause = "a creeper's blast";
            natural = true;
        } else if (indirect instanceof Ghast) {
            cause = "a ghast's fireball";
            natural = true;
        } else if (direct instanceof PrimedTnt) {
            cause = "TNT" + (indirect instanceof Player p ? " set off by " + p.getGameProfile().getName() : "");
            natural = false;
        } else if (direct == null && indirect == null) {
            cause = "a blast with no source you could see";
            natural = false;
        } else {
            Entity by = indirect != null ? indirect : direct;
            String name = by.getDisplayName().getString();
            String kind = by instanceof net.minecraft.world.entity.LivingEntity l ? Foes.kind(l) : by.getType().getDescription().getString();
            cause = "a blast from " + name + (kind.equals(name) ? "" : " (" + kind + ")");
            natural = false;
        }
        BLASTS.add(new Blast(level, event.getExplosion().getPosition(), cause, natural, level.getGameTime()));
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        Mistress m = Mistress.get(server);
        UUID id = m.wild() ? m.wildFor() : m.owner();
        ServerPlayer player = id == null ? null : server.getPlayerList().getPlayer(id);
        ArmsMistress her = player == null ? null : Sight.herFor(player);
        watching = her != null;
        if (!watching) {
            HAPPENINGS.clear();
            BLASTS.clear();
            return;
        }
        long now = server.overworld().getGameTime();
        BLASTS.removeIf(b -> now - b.tick() > BLAST_KEPT);
        for (Iterator<Happening> it = HAPPENINGS.iterator(); it.hasNext(); ) {
            Happening h = it.next();
            if (now - h.last < QUIET) continue;
            it.remove();
            tell(m, player, her, h, now);
        }
    }

    private static void tell(Mistress m, ServerPlayer player, ArmsMistress her, Happening h, long now) {
        if (h.level != her.level()) return;
        Blast blast = null;
        for (Blast b : BLASTS) {
            if (b.level() == h.level && b.at().x >= h.minX - 8 && b.at().x <= h.maxX + 8 && b.at().z >= h.minZ - 8 && b.at().z <= h.maxZ + 8) blast = b;
        }
        int n = h.count();
        if (n < LEAST && blast == null) return;
        Vec3 at = h.center();
        double far = her.position().distanceTo(at);
        boolean seen = far <= SEEN + h.across() / 2.0;
        if (!seen && far > Math.min(FARTHEST, SEEN + FELT * Math.sqrt(n))) return;
        String what = describe(n, h.across(), h.burned, h.flooded, blast == null ? null : blast.cause(), blast != null && blast.natural(),
                Math.round(far), direction(her.position(), at), seen);
        if (seen) her.glance(at, 80);
        Sight.tell(player.getUUID(), what, true);
        if (n >= 400) m.hear(what, now);
    }

    /** The words for a destruction: where, how large, by what, and whether that is natural. */
    static String describe(int blocks, int across, int burned, int flooded, String blast, boolean natural, long far, String way, boolean seen) {
        StringBuilder s = new StringBuilder(seen ? "You saw destruction " : "You felt the ground shake with destruction far off, ");
        s.append(far < 6 ? "right by you" : "about " + far + " blocks " + way).append(": ");
        s.append(scale(blocks, across)).append(" (about ").append(blocks).append(" blocks lost");
        if (across > 3) s.append(", some ").append(across).append(" blocks across");
        s.append(")");
        if (blast != null) {
            s.append(", by ").append(blast).append(natural ? " (natural: a thing of this world)" : " (not natural)");
        } else if (burned * 2 > blocks) {
            s.append(", by fire (natural, unless someone set it)");
        } else if (flooded * 2 > blocks) {
            s.append(", swallowed by a fluid");
        } else {
            s.append(", with no blast, fire or creature: the ground simply vanished (not natural, some power)");
        }
        return s.append(".").toString();
    }

    static String scale(int blocks, int across) {
        if (blocks < 40) return "a small pit, like a creeper's";
        if (blocks < 400) return "a large crater";
        if (blocks < 5000) return "a huge devastation";
        if (blocks < 100000) return "a catastrophe, a great stretch of land torn away";
        return "a cataclysm, land torn away as far as the eye goes";
    }

    static String direction(Vec3 from, Vec3 to) {
        double angle = Math.toDegrees(Math.atan2(to.x - from.x, from.z - to.z));
        String[] ways = {"to the north", "to the north-east", "to the east", "to the south-east", "to the south",
                "to the south-west", "to the west", "to the north-west"};
        return ways[(int) Math.floorMod(Math.round(angle / 45), 8)];
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        watching = false;
        HAPPENINGS.clear();
        BLASTS.clear();
    }
}
