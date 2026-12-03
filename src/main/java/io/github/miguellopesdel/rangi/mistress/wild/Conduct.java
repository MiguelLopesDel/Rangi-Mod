package io.github.miguellopesdel.rangi.mistress.wild;

import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import io.github.miguellopesdel.rangi.mistress.mind.Conversation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * What Amaya does with her body in her vale when the model asks it as she speaks: a gesture, a face, a few steps
 * (closer, back, round them, after them, ahead of them to some place, to sit beside them, her back turned). The model
 * only asks; this decides how, keeps her inside her vale, and gives up on what cannot be done. One Amaya, so one
 * conduct at a time.
 */
final class Conduct {
    /** How long a face, a point, a turned back and a following last (ticks). */
    static final int FACE = 100, POINT = 60, TURNED = 160, FOLLOWING = 1200, LEADING = 1200, CIRCLING = 400, STEPPING = 100;
    /** How close she comes, how far she steps back, how wide she walks round them, how near she sits beside them. */
    static final double CLOSE = 2.2, BACK = 6, ROUND = 3.5, BESIDE = 1.6;
    /** How far she looks for a place to lead them to, and how far behind they may fall before she waits. */
    static final int LOOK_FOR = 32;
    static final double WAIT_FOR = 10;
    static final double WALK = .8, HURRY = 1.0;

    private static Judgement.Move move = Judgement.Move.NONE;
    private static Vec3 goal;
    private static String place;
    private static long until;
    private static int step;

    private Conduct() {
    }

    /** What her body is doing, in words, for the status command. */
    static String doing() {
        if (move == Judgement.Move.NONE) return "nothing asked";
        return move.name().toLowerCase(Locale.ROOT) + (place != null && !place.isEmpty() ? " to " + place : "");
    }

    /** She stops whatever she was doing with her body (a meeting ended, she was told to stop). */
    static void reset(ArmsMistress her) {
        move = Judgement.Move.NONE;
        goal = null;
        place = null;
        if (her != null) {
            her.getNavigation().stop();
            her.seat(false);
        }
    }

    /**
     * What she was asked to do as she spoke. Returns a game event for her to know (a place she could not find), or
     * null.
     */
    static String order(ArmsMistress her, ServerPlayer player, Judgement j, long now) {
        if (j.face() != Judgement.Face.NONE) her.face(j.face().ordinal(), FACE);
        String event = null;
        switch (j.gesture()) {
            case BOW -> her.react(ArmsMistress.REACT_BOW);
            case SCORN -> her.react(ArmsMistress.REACT_SCORN);
            case COVER -> her.react(ArmsMistress.REACT_COVER);
            case POINT -> {
                Vec3 at = target(her, player, j.pointAt());
                if (at != null) her.pointTo(at, POINT);
                else event = "You looked for " + j.pointAt() + " to point at, but it is not in sight.";
            }
            case SIT -> {
                begin(her, Judgement.Move.NONE, now, 0);
                her.seat(true);
            }
            case STAND -> her.seat(false);
            case LOOK_AWAY -> begin(her, Judgement.Move.TURN_AWAY, now, TURNED / 2);
            default -> {
            }
        }
        switch (j.move()) {
            case APPROACH -> begin(her, j.move(), now, STEPPING * 3);
            case STEP_BACK -> {
                Vec3 away = her.position().subtract(player.position()).multiply(1, 0, 1);
                if (away.lengthSqr() < 1e-4) away = Vec3.directionFromRotation(0, her.getYRot() + 180);
                Vec3 to = her.position().add(away.normalize().scale(BACK));
                if (inVale(her, to)) {
                    begin(her, j.move(), now, STEPPING);
                    goal = to;
                }
            }
            case CIRCLE -> {
                begin(her, j.move(), now, CIRCLING);
                step = 0;
            }
            case FOLLOW -> begin(her, j.move(), now, FOLLOWING);
            case SIT_BESIDE -> begin(her, j.move(), now, STEPPING * 4);
            case TURN_AWAY -> begin(her, j.move(), now, TURNED);
            case STOP -> reset(her);
            case LEAD -> {
                String wanted = j.leadTo().strip().toLowerCase(Locale.ROOT);
                Optional<BlockPos> found = findPlace(her, wanted);
                if (found.isEmpty()) {
                    event = "You meant to lead the player to " + (wanted.isEmpty() ? "somewhere" : wanted)
                            + ", but there is no such place near in your vale.";
                } else {
                    begin(her, j.move(), now, LEADING);
                    goal = Vec3.atBottomCenterOf(found.get().above());
                    place = wanted;
                }
            }
            default -> {
            }
        }
        return event;
    }

    /** A move she keeps up until told otherwise (her arms' work asks it: staying by the one she keeps). */
    static void keep(ArmsMistress her, Judgement.Move m) {
        begin(her, m, her.level().getGameTime(), Integer.MAX_VALUE / 2);
    }

    private static void begin(ArmsMistress her, Judgement.Move m, long now, int ticks) {
        move = m;
        goal = null;
        place = null;
        until = now + ticks;
        her.seat(false);
        her.getNavigation().stop();
    }

    /**
     * Drives her body each tick while she is with this player. Returns a game event for her to know (she arrived
     * where she led them), or null; {@code looking[0]} is set when she looks somewhere herself (not at the player).
     */
    static String drive(ArmsMistress her, ServerPlayer player, long now, boolean[] looking) {
        Vec3 pointed = her.pointed();
        if (pointed != null) {
            turnTo(her, pointed);
            looking[0] = true;
        }
        if (move == Judgement.Move.NONE) return null;
        if (now > until) {
            Judgement.Move was = move;
            reset(her);
            return was == Judgement.Move.LEAD ? "You gave up leading the player to " + placeName() + ": they did not follow." : null;
        }
        double gap = her.distanceTo(player);
        switch (move) {
            case APPROACH -> {
                if (gap <= CLOSE) done(her);
                else her.getNavigation().moveTo(player, HURRY);
            }
            case STEP_BACK -> {
                if (goal == null || her.position().distanceToSqr(goal) < 1.5) done(her);
                else her.getNavigation().moveTo(goal.x, goal.y, goal.z, WALK);
            }
            case CIRCLE -> {
                double angle = Math.atan2(her.getZ() - player.getZ(), her.getX() - player.getX()) + Math.PI / 3;
                Vec3 to = player.position().add(Math.cos(angle) * ROUND, 0, Math.sin(angle) * ROUND);
                if (her.position().distanceToSqr(to) < 2.5 && ++step >= 6) done(her);
                else her.getNavigation().moveTo(to.x, to.y, to.z, WALK);
            }
            case FOLLOW -> {
                if (gap > CLOSE + 1) her.getNavigation().moveTo(player, gap > 8 ? HURRY * 1.3 : HURRY);
                else her.getNavigation().stop();
            }
            case SIT_BESIDE -> {
                if (gap <= BESIDE + .6) {
                    done(her);
                    her.seat(true);
                } else {
                    Vec3 side = player.position().add(Vec3.directionFromRotation(0, player.getYRot() + 90).scale(BESIDE));
                    her.getNavigation().moveTo(side.x, side.y, side.z, WALK);
                }
            }
            case TURN_AWAY -> {
                Vec3 away = her.position().add(her.position().subtract(player.position()));
                turnTo(her, away);
                looking[0] = true;
            }
            case LEAD -> {
                if (her.position().distanceToSqr(goal) < 4) {
                    String reached = placeName();
                    boolean with = gap < WAIT_FOR;
                    done(her);
                    return with ? "You and the player reached " + reached + "." : "You reached " + reached + "; the player is still on the way.";
                }
                if (gap > WAIT_FOR) {
                    // she waits for them, looking back
                    her.getNavigation().stop();
                    return null;
                }
                her.getNavigation().moveTo(goal.x, goal.y, goal.z, WALK);
                looking[0] = true;
            }
            default -> {
            }
        }
        return null;
    }

    private static void done(ArmsMistress her) {
        move = Judgement.Move.NONE;
        goal = null;
        her.getNavigation().stop();
    }

    private static String placeName() {
        return place == null || place.isEmpty() ? "the place" : "the " + place;
    }

    private static void turnTo(ArmsMistress her, Vec3 at) {
        her.getLookControl().setLookAt(at.x, at.y, at.z, 40, 40);
        float yaw = (float) (Math.toDegrees(Math.atan2(at.z - her.getZ(), at.x - her.getX())) - 90);
        her.setYRot(yaw);
        her.setYBodyRot(yaw);
    }

    /** What she points at: the player, the sky, or the nearest creature whose name has those words. */
    static Vec3 target(ArmsMistress her, ServerPlayer player, String what) {
        String w = Conversation.fold(what.strip());
        if (w.isEmpty() || w.equals("player") || w.equals("you") || w.equals(Conversation.fold(player.getGameProfile().getName())))
            return player.getEyePosition();
        if (w.equals("sky") || w.equals("moon") || w.equals("sun") || w.equals("up"))
            return her.getEyePosition().add(Vec3.directionFromRotation(-60, her.getYRot()).scale(10));
        LivingEntity best = null;
        for (LivingEntity e : her.level().getEntitiesOfClass(LivingEntity.class, her.getBoundingBox().inflate(LOOK_FOR),
                e -> e != her && e.isAlive() && matches(e, w))) {
            if (best == null || her.distanceToSqr(e) < her.distanceToSqr(best)) best = e;
        }
        if (best != null) return best.getEyePosition();
        Predicate<BlockState> block = blockKind(w);
        if (block == null) return null;
        return BlockPos.findClosestMatch(her.blockPosition(), LOOK_FOR, 8, p -> block.test(her.level().getBlockState(p)))
                .map(Vec3::atCenterOf).orElse(null);
    }

    private static boolean matches(Entity e, String w) {
        return Conversation.fold(e.getDisplayName().getString()).contains(w)
                || Conversation.fold(e.getType().getDescription().getString()).contains(w)
                || e.getType().builtInRegistryHolder().key().location().getPath().replace('_', ' ').contains(w);
    }

    /** A kind of place she knows to look for, by the words for it (English or Portuguese), or null. */
    static Predicate<BlockState> blockKind(String w) {
        if (w.contains("water") || w.contains("agua") || w.contains("lake") || w.contains("lago") || w.contains("river") || w.contains("rio"))
            return s -> s.getFluidState().is(net.minecraft.tags.FluidTags.WATER);
        if (w.contains("flower") || w.contains("flor")) return s -> s.is(BlockTags.FLOWERS);
        if (w.contains("tree") || w.contains("arvore") || w.contains("wood") || w.contains("floresta"))
            return s -> s.is(BlockTags.LOGS);
        if (w.contains("snow") || w.contains("neve")) return s -> s.is(BlockTags.SNOW);
        return null;
    }

    /** Somewhere in her vale to lead them to, by the words for it; "high" (or "alto") is the highest ground near. */
    static Optional<BlockPos> findPlace(ArmsMistress her, String w) {
        ServerLevel level = (ServerLevel) her.level();
        if (w.contains("high") || w.contains("alto") || w.contains("hill") || w.contains("colina") || w.contains("view") || w.contains("vista")) {
            BlockPos best = null;
            for (int a = 0; a < 16; a++) {
                for (int r = 8; r <= LOOK_FOR; r += 8) {
                    double angle = a * Math.PI / 8;
                    int x = (int) Math.floor(her.getX() + Math.cos(angle) * r), z = (int) Math.floor(her.getZ() + Math.sin(angle) * r);
                    BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, 0, z)).below();
                    if (inVale(her, Vec3.atCenterOf(top)) && (best == null || top.getY() > best.getY())) best = top;
                }
            }
            return Optional.ofNullable(best);
        }
        Predicate<BlockState> kind = blockKind(w);
        if (kind == null) return Optional.empty();
        return BlockPos.findClosestMatch(her.blockPosition(), LOOK_FOR, 8,
                p -> kind.test(level.getBlockState(p)) && inVale(her, Vec3.atCenterOf(p))).map(p -> standing(level, p));
    }

    /** Where to stand at a found thing: on the ground beside it (water is stood by, not in). */
    private static BlockPos standing(ServerLevel level, BlockPos p) {
        for (BlockPos q : new BlockPos[]{p.north(), p.south(), p.east(), p.west(), p}) {
            BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, q).below();
            if (!level.getBlockState(top).getFluidState().isEmpty()) continue;
            return top;
        }
        return level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p).below();
    }

    private static boolean inVale(ArmsMistress her, Vec3 at) {
        return AmayaBiome.inside((ServerLevel) her.level(), at.x, at.z);
    }
}
