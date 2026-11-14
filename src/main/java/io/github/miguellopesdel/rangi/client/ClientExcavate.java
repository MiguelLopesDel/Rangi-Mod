package io.github.miguellopesdel.rangi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.miguellopesdel.rangi.ability.RangiAbility;
import io.github.miguellopesdel.rangi.arms.Excavate;
import io.github.miguellopesdel.rangi.arms.ManifestArms;
import io.github.miguellopesdel.rangi.network.RangiNetwork;
import io.github.miguellopesdel.rangi.network.SelectVariantPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Digging, as its owner's client has it: the shape chosen (R steps to the next, the server told), and an
 * outline of just the blocks the hand would break from where one stands, looking where one looks, so one
 * sees beforehand what a dig takes.
 */
public final class ClientExcavate {
    /** The shape digging takes next. */
    private static int shape;
    private static BlockPos outlinedAt;
    private static net.minecraft.core.Direction outlinedFace, outlinedFacing;
    private static BlockPos outlinedFeet;
    private static int outlinedShape = -1;
    private static long outlinedTick;
    private static float[] edges = new float[0], cells = new float[0];
    /** How many blocks the outline was last told to take (shown when it changes). */
    private static int told = -1;

    private ClientExcavate() {
    }

    /** The shape digging takes next. */
    /** Back to the first shape, as the server has it for one just come in. */
    static void reset() {
        shape = 0;
    }

    public static int shape() {
        return shape;
    }

    /** Whether one's own arms are set to dig. */
    public static boolean chosen() {
        return ClientAbilityState.selected() == RangiAbility.ARMS
                && Math.floorMod(ClientAbilityState.mode(RangiAbility.ARMS), ManifestArms.MODES) == ManifestArms.EXCAVATE;
    }

    /** R: the next shape. */
    public static void cycle(Minecraft mc) {
        shape = (shape + 1) % Excavate.Shape.values().length;
        RangiNetwork.CHANNEL.sendToServer(new SelectVariantPacket(RangiAbility.ARMS.ordinal(), 600 + shape));
        if (mc.player != null)
            mc.player.displayClientMessage(Component.translatable("rangi.excavate.shape", Excavate.name(shape)).withStyle(ChatFormatting.DARK_PURPLE), true);
        outlinedShape = -1;
    }

    /** The blocks a dig would take now, outlined (worked out again only when what is looked at, or the shape, changes). */
    static void outline(PoseStack pose, Vec3 cam, Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getViewVector(1);
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, eye.add(look.scale(Excavate.REACH)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK) return;
        BlockPos looked = hit.getBlockPos(), feet = mc.player.blockPosition();
        long tick = mc.level.getGameTime();
        if (!looked.equals(outlinedAt) || hit.getDirection() != outlinedFace || mc.player.getDirection() != outlinedFacing
                || !feet.equals(outlinedFeet) || outlinedShape != shape || tick - outlinedTick >= 20) {
            List<BlockPos> blocks = Excavate.blocks(mc.level, feet, mc.player.getDirection(), looked, hit.getDirection(), Excavate.Shape.values()[shape]);
            blocks.removeIf(p -> !Excavate.diggable(mc.level, p));
            edges = ClientUproot.edges(blocks);
            cells = cells(blocks);
            if (blocks.size() != told || outlinedShape != shape) {
                told = blocks.size();
                mc.player.displayClientMessage(Component.translatable("rangi.excavate.preview", Excavate.name(shape), told)
                        .withStyle(ChatFormatting.GOLD), true);
            }
            outlinedAt = looked.immutable();
            outlinedFace = hit.getDirection();
            outlinedFacing = mc.player.getDirection();
            outlinedFeet = feet.immutable();
            outlinedShape = shape;
            outlinedTick = tick;
        }
        if (edges.length == 0) return;
        // every block it would take, one by one, seen through what stands before it (faint); then the whole, bright
        ClientUproot.drawEdges(pose, cam, mc, cells, 0.95F, 0.62F, 0.2F, RevelationRenderTypes.EDGES, 0.5F);
        ClientUproot.drawEdges(pose, cam, mc, edges, 0.95F, 0.62F, 0.2F);
    }

    /** The twelve edges of each block, drawn a little in from its sides so that blocks side by side stay apart. */
    static float[] cells(List<BlockPos> blocks) {
        float in = 0.06F;
        float[] out = new float[blocks.size() * 12 * 6];
        int k = 0;
        for (BlockPos p : blocks) {
            float x0 = p.getX() + in, y0 = p.getY() + in, z0 = p.getZ() + in, x1 = p.getX() + 1 - in, y1 = p.getY() + 1 - in, z1 = p.getZ() + 1 - in;
            float[][] c = {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}, {x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}};
            int[][] e = {{0, 1}, {1, 2}, {2, 3}, {3, 0}, {4, 5}, {5, 6}, {6, 7}, {7, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
            for (int[] pair : e) {
                float[] a = c[pair[0]], b = c[pair[1]];
                out[k++] = a[0]; out[k++] = a[1]; out[k++] = a[2];
                out[k++] = b[0]; out[k++] = b[1]; out[k++] = b[2];
            }
        }
        return out;
    }
}
