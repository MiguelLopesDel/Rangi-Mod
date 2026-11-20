package io.github.miguellopesdel.rangi.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import io.github.miguellopesdel.rangi.mistress.Showing;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Arrays;

/**
 * {@code /mistress show <animation>}: the nearest Mistress of the Arms (within 32 blocks) plays that animation at
 * once, on this client only, to see it without waiting for its moment. Nothing in the world changes.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class MistressShowCommand {
    private MistressShowCommand() {
    }

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("mistress").then(Commands.literal("show")
                .then(Commands.argument("animation", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(Arrays.stream(Showing.values()).map(Showing::id), builder))
                        .executes(ctx -> show(StringArgumentType.getString(ctx, "animation"))))));
    }

    private static int show(String id) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return 0;
        Showing what = Arrays.stream(Showing.values()).filter(s -> s.id().equals(id)).findFirst().orElse(null);
        if (what == null) {
            mc.player.displayClientMessage(Component.translatable("rangi.mistress.show.unknown", id), false);
            return 0;
        }
        ArmsMistress nearest = null;
        for (ArmsMistress her : mc.level.getEntitiesOfClass(ArmsMistress.class, mc.player.getBoundingBox().inflate(32))) {
            if (nearest == null || her.distanceToSqr(mc.player) < nearest.distanceToSqr(mc.player)) nearest = her;
        }
        if (nearest == null) {
            mc.player.displayClientMessage(Component.translatable("rangi.mistress.show.none"), false);
            return 0;
        }
        nearest.show(what, mc.player.getId());
        mc.player.displayClientMessage(Component.translatable("rangi.mistress.show", what.id()), true);
        return 1;
    }
}
