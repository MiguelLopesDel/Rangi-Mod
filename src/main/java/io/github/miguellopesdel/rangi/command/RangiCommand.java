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
 * /rangi power|revoke &lt;players&gt; &lt;ability&gt;   grant or take one ability (or a group of them, as the wheel shows it)
 * /rangi powers &lt;player&gt;   what a player holds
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
                                .executes(ctx -> setPower(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"), true))
                                .then(Commands.argument("ability", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .suggests((ctx, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(abilityNames(), builder))
                                        .executes(ctx -> setOne(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                                                com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "ability"), true)))))
                .then(Commands.literal("revoke")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("players", EntityArgument.players())
                                .executes(ctx -> setPower(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"), false))
                                .then(Commands.argument("ability", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .suggests((ctx, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(abilityNames(), builder))
                                        .executes(ctx -> setOne(ctx.getSource(), EntityArgument.getPlayers(ctx, "players"),
                                                com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "ability"), false)))))
                .then(Commands.literal("holders")
                        .requires(source -> source.hasPermission(2))
                        .executes(ctx -> holders(ctx.getSource()))
                        .then(Commands.literal("release")
                                .then(Commands.literal("rangi").executes(ctx -> release(ctx.getSource(), true)))
                                .then(Commands.literal("arms").executes(ctx -> release(ctx.getSource(), false)))))
                .then(Commands.literal("powers")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> listPowers(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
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
        int done = 0;
        for (ServerPlayer player : players) {
            if (!RangiPowers.set(player, grant)) {
                var h = io.github.miguellopesdel.rangi.ability.Holders.get(source.getServer());
                source.sendFailure(Component.translatable("rangi.command.rangi_taken",
                        io.github.miguellopesdel.rangi.ability.Holders.name(source.getServer(), h.rangi())));
                continue;
            }
            done++;
            player.sendSystemMessage(Component.translatable(grant ? "rangi.message.power_granted" : "rangi.message.power_revoked")
                    .withStyle(grant ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            io.github.miguellopesdel.rangi.heart.Hearts.sendState(player);
        }
        String key = grant ? "rangi.command.power" : "rangi.command.revoke";
        int n = done;
        if (n > 0) source.sendSuccess(() -> Component.translatable(key, n), true);
        return n;
    }

    /** What can be named: the wheel's groups and every ability on its own. */
    private static java.util.List<String> abilityNames() {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        for (io.github.miguellopesdel.rangi.ability.AbilityGroup g : io.github.miguellopesdel.rangi.ability.AbilityGroup.values()) names.add(g.id());
        for (io.github.miguellopesdel.rangi.ability.RangiAbility a : io.github.miguellopesdel.rangi.ability.RangiAbility.values()) names.add(a.id());
        return new java.util.ArrayList<>(names);
    }

    /** The abilities a name stands for: a group's members, or that one ability (null if it names none). */
    static io.github.miguellopesdel.rangi.ability.RangiAbility[] named(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        for (io.github.miguellopesdel.rangi.ability.AbilityGroup g : io.github.miguellopesdel.rangi.ability.AbilityGroup.values())
            if (g.id().equals(n)) return g.members().toArray(new io.github.miguellopesdel.rangi.ability.RangiAbility[0]);
        for (io.github.miguellopesdel.rangi.ability.RangiAbility a : io.github.miguellopesdel.rangi.ability.RangiAbility.values())
            if (a.id().equals(n)) return new io.github.miguellopesdel.rangi.ability.RangiAbility[]{a};
        return null;
    }

    private static Component names(io.github.miguellopesdel.rangi.ability.RangiAbility[] abilities) {
        net.minecraft.network.chat.MutableComponent out = Component.empty();
        for (int i = 0; i < abilities.length; i++) {
            if (i > 0) out.append(", ");
            out.append(abilities[i].displayName());
        }
        return out;
    }

    private static int setOne(CommandSourceStack source, Collection<ServerPlayer> players, String name, boolean grant) {
        var abilities = named(name);
        if (abilities == null) {
            source.sendFailure(Component.translatable("rangi.command.unknown_ability", name));
            return 0;
        }
        int changed = 0;
        for (ServerPlayer player : players) {
            if (grant) {
                Component refused = null;
                for (var a : abilities) if ((refused = RangiPowers.refusal(player, a)) != null) break;
                if (refused != null) {
                    source.sendFailure(refused);
                    continue;
                }
            }
            boolean did = grant ? RangiPowers.grant(player, abilities) : RangiPowers.revoke(player, abilities);
            if (!did) continue;
            changed++;
            player.sendSystemMessage(Component.translatable(grant ? "rangi.message.ability_granted" : "rangi.message.ability_revoked", names(abilities))
                    .withStyle(grant ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            io.github.miguellopesdel.rangi.heart.Hearts.sendState(player);
        }
        int n = changed;
        source.sendSuccess(() -> Component.translatable(grant ? "rangi.command.grant_one" : "rangi.command.revoke_one", names(abilities), n), true);
        return changed;
    }

    private static int listPowers(CommandSourceStack source, ServerPlayer player) {
        if (RangiPowers.full(player)) {
            source.sendSuccess(() -> Component.translatable("rangi.command.powers_full", player.getDisplayName()), false);
            return 1;
        }
        java.util.List<io.github.miguellopesdel.rangi.ability.RangiAbility> held = new java.util.ArrayList<>();
        for (io.github.miguellopesdel.rangi.ability.RangiAbility a : io.github.miguellopesdel.rangi.ability.RangiAbility.values())
            if (RangiPowers.can(player, a)) held.add(a);
        if (held.isEmpty()) source.sendSuccess(() -> Component.translatable("rangi.command.powers_none", player.getDisplayName()), false);
        else source.sendSuccess(() -> Component.translatable("rangi.command.powers_some", player.getDisplayName(),
                names(held.toArray(new io.github.miguellopesdel.rangi.ability.RangiAbility[0]))), false);
        return held.size();
    }

    /** Who the Rangi is, and who bears the arms. */
    private static int holders(CommandSourceStack source) {
        var h = io.github.miguellopesdel.rangi.ability.Holders.get(source.getServer());
        source.sendSuccess(() -> Component.translatable("rangi.command.holders",
                io.github.miguellopesdel.rangi.ability.Holders.name(source.getServer(), h.rangi()),
                io.github.miguellopesdel.rangi.ability.Holders.name(source.getServer(), h.arms())), false);
        return 1;
    }

    /**
     * The place set free (for one who is away and cannot be taken from by name): the next to receive it is the one;
     * the one who held it, coming back, finds it gone.
     */
    private static int release(CommandSourceStack source, boolean rangi) {
        var h = io.github.miguellopesdel.rangi.ability.Holders.get(source.getServer());
        java.util.UUID was = rangi ? h.rangi() : h.arms();
        if (was == null) {
            source.sendFailure(Component.translatable("rangi.command.nobody_holds"));
            return 0;
        }
        ServerPlayer online = source.getServer().getPlayerList().getPlayer(was);
        if (online != null) {
            if (rangi) RangiPowers.set(online, false);
            else RangiPowers.revoke(online, io.github.miguellopesdel.rangi.ability.RangiAbility.ARMS);
            io.github.miguellopesdel.rangi.heart.Hearts.sendState(online);
        } else h.releaseAway(was, rangi);
        if (rangi) h.setRangi(null);
        else h.setArms(null);
        source.sendSuccess(() -> Component.translatable(rangi ? "rangi.command.released_rangi" : "rangi.command.released_arms"), true);
        return 1;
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
