package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.arms.Build;
import io.github.miguellopesdel.rangi.arms.ManifestArms;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.SelectVariantPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Building, as its owner's client has it: the shape chosen (R steps to the next, the server told), and every
 * block the hand would lay from where one stands, looking where one looks, outlined one by one beforehand.
 */
public final class ClientBuild {
    private static int shape;
    private static BlockPos outlinedAt, outlinedFeet;
    private static Direction outlinedFace, outlinedFacing;
    private static int outlinedShape = -1, told = -1;
    private static long outlinedTick;
    private static float[] edges = new float[0], cells = new float[0];

    private ClientBuild() {
    }

    /** The shape building takes next. */
    /** Back to the first shape, as the server has it for one just come in. */
    static void reset() {
        shape = 0;
    }

    public static int shape() {
        return shape;
    }

    /** Whether one's own arms are set to build. */
    public static boolean chosen() {
        return ClientAbilityState.selected() == RangiAbility.ARMS
                && Math.floorMod(ClientAbilityState.mode(RangiAbility.ARMS), ManifestArms.MODES) == ManifestArms.BUILD;
    }

    /** R: the next shape. */
    public static void cycle(Minecraft mc) {
        shape = (shape + 1) % Build.Shape.values().length;
        RangiNetwork.CHANNEL.sendToServer(new SelectVariantPacket(RangiAbility.ARMS.ordinal(), 800 + shape));
        outlinedShape = -1;
    }

    /** The places a building would fill now, outlined (worked out again only when what is looked at, or the shape, changes). */
    static void outline(PoseStack pose, Vec3 cam, Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getViewVector(1);
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, eye.add(look.scale(Build.REACH)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        Build.Shape s = Build.Shape.values()[shape];
        boolean free = s == Build.Shape.DOME || s == Build.Shape.BRIDGE || s == Build.Shape.STAIR;
        if (hit.getType() != HitResult.Type.BLOCK && !free) return;
        BlockPos feet = mc.player.blockPosition();
        BlockPos looked = hit.getType() == HitResult.Type.BLOCK ? hit.getBlockPos() : feet;
        Direction face = hit.getType() == HitResult.Type.BLOCK ? hit.getDirection() : Direction.UP;
        long tick = mc.level.getGameTime();
        if (!looked.equals(outlinedAt) || face != outlinedFace || mc.player.getDirection() != outlinedFacing
                || !feet.equals(outlinedFeet) || outlinedShape != shape || tick - outlinedTick >= 20) {
            List<BlockPos> blocks = Build.blocks(mc.level, feet, mc.player.getDirection(), looked, face, s);
            blocks.removeIf(p -> !Build.placeable(mc.level, p));
            edges = ClientUproot.edges(blocks);
            cells = ClientExcavate.cells(blocks);
            if (blocks.size() != told || outlinedShape != shape) {
                told = blocks.size();
                mc.player.displayClientMessage(Component.translatable("rangi.build.preview", Build.name(shape), told).withStyle(ChatFormatting.AQUA), true);
            }
            outlinedAt = looked.immutable();
            outlinedFace = face;
            outlinedFacing = mc.player.getDirection();
            outlinedFeet = feet.immutable();
            outlinedShape = shape;
            outlinedTick = tick;
        }
        if (edges.length == 0) return;
        ClientUproot.drawEdges(pose, cam, mc, cells, 0.35F, 0.8F, 1.0F, RevelationRenderTypes.EDGES, 0.5F);
        ClientUproot.drawEdges(pose, cam, mc, edges, 0.35F, 0.8F, 1.0F);
    }
}
