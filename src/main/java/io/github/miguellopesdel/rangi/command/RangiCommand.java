package io.github.miguellopesdel.rangi.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.miguellopesdel.rangi.ability.CosmicEyeAbility;
import io.github.miguellopesdel.rangi.ability.EyeMode;
import io.github.miguellopesdel.rangi.ability.RangiPowers;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;

import java.util.Collection;

/**
 * /rangi power &lt;players&gt;   grant Rangi's abilities
 * /rangi revoke &lt;players&gt;  take them away
 * /rangi eye single|range    open the Cosmic Eye (needs the powers)
 * /rangi eye close           close it
 */
public final class RangiCommand {
    private RangiCommand() {
    }

    private static int gift(CommandSourceStack source, String id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return io.github.miguellopesdel.rangi.gift.Gifts.bring(source.getPlayerOrException(), id) ? 1 : 0;
    }

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("rangi")
                .then(Commands.literal("power")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("players", EntityArgument.players())
                                .executes(ctx -> setPower(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"), true))))
                .then(Commands.literal("revoke")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("players", EntityArgument.players())
                                .executes(ctx -> setPower(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"), false))))
                .then(Commands.literal("gift")
                        .requires(source -> source.hasPermission(2))
                        .executes(ctx -> gift(ctx.getSource(), ""))
                        .then(Commands.argument("id", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .suggests((ctx, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                        io.github.miguellopesdel.rangi.gift.Gifts.ALL.stream().map(io.github.miguellopesdel.rangi.gift.Gifts.Gift::id), builder))
                                .executes(ctx -> gift(ctx.getSource(), com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "id")))))
                .then(Commands.literal("eye")
                        .then(Commands.literal("single").executes(ctx -> cast(ctx.getSource(), EyeMode.SINGLE)))
.then(Commands.literal("range").executes(ctx -> cast(ctx.getSource(), EyeMode.RANGE)))
                        .then(Commands.literal("close").executes(ctx ->
                                CosmicEyeAbility.close(ctx.getSource().getPlayerOrException()) ? 1 : 0)))
                .then(Commands.literal("limbo")
                        .then(Commands.literal("replica").executes(ctx -> {
                            io.github.miguellopesdel.rangi.limbo.Limbo.replica(ctx.getSource().getPlayerOrException());
                            return 1;
                        }))
                        .then(Commands.literal("export").requires(source -> source.hasPermission(2))
                                .then(Commands.argument("name", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .then(Commands.argument("from", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                                .then(Commands.argument("to", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                                        .executes(RangiCommand::export)))))
                        .then(Commands.literal("reload").requires(source -> source.hasPermission(2)).executes(ctx -> {
                            io.github.miguellopesdel.rangi.limbo.LimboStructures.load(ctx.getSource().getServer());
                            ctx.getSource().sendSuccess(() -> Component.translatable("rangi.command.limbo_reloaded",
                                    io.github.miguellopesdel.rangi.limbo.LimboStructures.count()), false);
                            return 1;
                        }))));
    }

    private static int setPower(CommandSourceStack source, Collection<ServerPlayer> players, boolean grant) {
        for (ServerPlayer player : players) {
            RangiPowers.set(player, grant);
            player.sendSystemMessage(Component.translatable(grant ? "rangi.message.power_granted" : "rangi.message.power_revoked")
                    .withStyle(grant ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            io.github.miguellopesdel.rangi.heart.Hearts.sendState(player);
        }
        String key = grant ? "rangi.command.power" : "rangi.command.revoke";
        source.sendSuccess(() -> Component.translatable(key, players.size()), true);
        return players.size();
    }

    private static int export(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        var source = ctx.getSource();
        String name = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "name");
        var from = net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(ctx, "from");
        var to = net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(ctx, "to");
        try {
            String saved = io.github.miguellopesdel.rangi.limbo.LimboStructures.export(source.getServer(), source.getLevel(), name, from, to);
            source.sendSuccess(() -> Component.translatable("rangi.command.limbo_exported", saved), true);
            return 1;
        } catch (java.io.IOException e) {
            source.sendFailure(Component.literal(e.getMessage()));
            return 0;
        }
    }

    private static int cast(CommandSourceStack source, EyeMode mode) throws CommandSyntaxException {
        return CosmicEyeAbility.open(source.getPlayerOrException(), mode) ? 1 : 0;
    }
}
