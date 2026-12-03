package io.github.miguellopesdel.rangi.mistress.mind;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.miguellopesdel.rangi.mistress.Mistress;
import io.github.miguellopesdel.rangi.mistress.wild.AmayaBiome;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;

/** Retains the bridge's exact transcript so subsequent requests can extend the same session. */
public final class AgyDialogue {
    private static final Map<MinecraftServer, Map<UUID, AgyDialogue>> WORLDS = new WeakHashMap<>();
    private static final JsonArray TOOLS = tools();
    private final JsonArray messages = new JsonArray();
    private final Set<String> seenIds = new HashSet<>();
    private CompletableFuture<?> pending = CompletableFuture.completedFuture(null);

    private AgyDialogue(List<String> saved) {
        String system = AmayaPrompt.agySystem() + "\nConversation reference (never say aloud): " + UUID.randomUUID();
        if (!saved.isEmpty()) {
            system += "\nSaved dialogue and game events, oldest first:\n" + String.join("\n", saved);
            for (String line : saved) unseen(line);
        }
        messages.add(message("system", system));
    }

    static void reset(MinecraftServer server, UUID player) {
        Map<UUID, AgyDialogue> world = WORLDS.get(server);
        if (world != null) world.remove(player);
    }

    public static void stop(MinecraftServer server) {
        WORLDS.remove(server);
    }

    public static void markShown(MinecraftServer server, ServerPlayer player, String line) {
        Map<UUID, AgyDialogue> world = WORLDS.get(server);
        AgyDialogue dialogue = world == null ? null : world.get(player.getUUID());
        if (dialogue != null) dialogue.unseen(line);
    }

    private boolean unseen(String line) {
        int start = line.startsWith("(#") ? 1 : 0;
        int end = line.indexOf(' ', start);
        return end < 0 || !line.startsWith("#", start) || !line.substring(start + 1, end).chars().allMatch(Character::isDigit)
                || seenIds.add(line.substring(start, end));
    }

    public static CompletableFuture<String> reply(Provider.Settings settings, MinecraftServer server, ServerPlayer player,
                                                  Conversation talk, String state, List<String> saved) {
        UUID id = player.getUUID();
        AgyDialogue dialogue = WORLDS.computeIfAbsent(server, ignored -> new HashMap<>())
                .computeIfAbsent(id, ignored -> new AgyDialogue(saved));
        StringBuilder input = new StringBuilder("Current game state:\n").append(state).append("\nNew chat and game events:\n");
        var regard = Mistress.get(server).regards.get(id);
        if (regard != null && !regard.unfinished().isEmpty())
            input.append("Still open from earlier dialogue:\n").append(regard.unfinished()).append('\n');
        for (String line : saved) if (dialogue.unseen(line)) input.append(line).append('\n');
        StringBuilder playerChat = new StringBuilder();
        for (Provider.Line line : talk.newAgyInput()) {
            if (!dialogue.unseen(line.text())) continue;
            if (line.text().startsWith("(#")) input.append(line.text()).append('\n');
            else playerChat.append(line.text()).append('\n');
        }
        input.append(playerChat);
        CompletableFuture<String> answer = dialogue.pending.handle((result, error) -> null).thenComposeAsync(ignored -> {
            dialogue.messages.add(message("user", input.toString()));
            return dialogue.complete(settings, server, id, 2);
        }, server);
        dialogue.pending = answer;
        return answer;
    }

    private CompletableFuture<String> complete(Provider.Settings settings, MinecraftServer server, UUID id, int remaining) {
        JsonArray tools = tools();
        return Provider.agyReply(settings, messages.deepCopy(), tools).thenComposeAsync(answer -> {
            JsonArray calls = answer.getAsJsonArray("tool_calls");
            if (calls == null || calls.isEmpty()) {
                messages.add(answer);
                return CompletableFuture.completedFuture(answer.get("content").getAsString());
            }
            if (remaining == 0 || calls.size() > tools.size()) {
                return CompletableFuture.failedFuture(new Provider.Failure("Amaya exceeded the game query limit"));
            }
            messages.add(answer);
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            for (var element : calls) {
                JsonObject call = element.getAsJsonObject();
                String name = call.getAsJsonObject("function").get("name").getAsString();
                String read = readGame(name, call.getAsJsonObject("function"), server, player);
                io.github.miguellopesdel.rangi.Rangi.LOGGER.info("Amaya calls {} {} -> {}", name, call.getAsJsonObject("function").get("arguments"),
                        read.length() > 600 ? read.substring(0, 600) + "..." : read);
                JsonObject result = message("tool", read);
                result.addProperty("tool_call_id", call.get("id").getAsString());
                messages.add(result);
            }
            return complete(settings, server, id, remaining - 1);
        }, server);
    }

    private static String readGame(String name, JsonObject function, MinecraftServer server, ServerPlayer player) {
        if (player == null) return "The player is no longer online.";
        return switch (name) {
            case "minecraft_respawn_point" -> respawnPoint(server, player);
            case "minecraft_recall_line" -> {
                var memory = Mistress.get(server).regards.get(player.getUUID());
                long source = JsonParser.parseString(function.get("arguments").getAsString()).getAsJsonObject().get("id").getAsLong();
                String line = memory == null ? null : memory.recall(source);
                yield line == null ? "No recorded line with this ID." : line;
            }
            case "minecraft_recent_damage" -> {
                var source = player.getLastDamageSource();
                if (source == null) yield "No recent damage is recorded.";
                String detail = source.getMsgId();
                if (source.getEntity() != null) detail += " from " + source.getEntity().getDisplayName().getString();
                yield detail;
            }
            case "minecraft_surroundings" -> AmayaPrompt.situation(AmayaMind.context(server, player));
            case "minecraft_look_around" -> Senses.around(player,
                    Mistress.get(server).wild() ? Mistress.wildBody(server) : Mistress.body(server));
            case "minecraft_player_look" -> Senses.look(player,
                    Mistress.get(server).wild() ? Mistress.wildBody(server) : Mistress.body(server));
            case "minecraft_player_gear" -> Senses.gear(player);
            case "minecraft_player_past" -> Senses.past(player);
            case "minecraft_entities_near" -> Senses.entities(player,
                    Mistress.get(server).wild() ? Mistress.wildBody(server) : Mistress.body(server));
            case "amaya_abilities" -> io.github.miguellopesdel.rangi.mistress.wild.AmayaWild.abilities(server);
            case "amaya_use_ability" -> {
                JsonObject args = JsonParser.parseString(function.get("arguments").getAsString()).getAsJsonObject();
                yield io.github.miguellopesdel.rangi.mistress.wild.AmayaWild.ability(server, player,
                        args.has("ability") ? args.get("ability").getAsString() : "",
                        args.has("target") ? args.get("target").getAsString() : "");
            }
            default -> "Unknown game query.";
        };
    }

    private static String respawnPoint(MinecraftServer server, ServerPlayer player) {
        BlockPos pos = player.getRespawnPosition();
        if (pos == null) return "The player has no personal respawn point set.";
        ServerLevel level = server.getLevel(player.getRespawnDimension());
        if (level != server.overworld()) return "Their recorded respawn point is in " + player.getRespawnDimension().location() + ", outside the vale.";
        if (!level.hasChunkAt(pos)) return "Their recorded respawn point is in the overworld, but its area is currently unloaded.";
        return level.getBiome(pos).is(AmayaBiome.KEY)
                ? "Their recorded respawn point is inside the vale."
                : "Their recorded respawn point is outside the vale.";
    }

    private static JsonObject message(String role, String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content);
        return message;
    }

    private static JsonArray tools() {
        JsonArray tools = new JsonArray();
        tools.add(tool("minecraft_respawn_point", "Check whether this player's recorded respawn point is in the vale."));
        tools.add(tool("minecraft_recent_damage", "Check the most recent recorded cause of damage to this player."));
        tools.add(tool("minecraft_surroundings", "Read this player's current surroundings, threats, condition, and held items."));
        tools.add(tool("minecraft_look_around", "See what this player is looking at, and the creatures, pets and people around them."));
        tools.add(tool("minecraft_player_look", "Look where this player is looking, in detail: the creature (life, gear, owner, age) "
                + "or block (what it is, distance, height, ripeness, sign text, water in the way), the sky, where they face, "
                + "and whether you can see it too. Use it when they show you something, ask what something is, or say look."));
        tools.add(tool("minecraft_player_gear", "See this player's armour, held items, enchantments, experience, effects and what they carry."));
        tools.add(tool("minecraft_player_past", "Recall what this player went through lately (advancements, deaths, bosses felled) and their life's tallies."));
        tools.add(tool("minecraft_entities_near", "See every creature and being about the player and you, as far as a boss can be seen: "
                + "foes first with their strength, life and whether they heal, then the rest."));
        tools.add(tool("amaya_abilities", "List your real abilities (your shadow arms) in your vale, what each does and its limits, and what your arms are doing now."));
        JsonObject use = tool("amaya_use_ability", "Use one of your real abilities now (guard, shield, shut, strike, sweep, keep, release, fly, land). "
                + "It happens in the game at once and lasts until you release it (strike and sweep end when no foe is left); the result is returned: speak in line with it.");
        JsonObject useParams = use.getAsJsonObject("function").getAsJsonObject("parameters");
        JsonObject ability = new JsonObject();
        ability.addProperty("type", "string");
        JsonArray names = new JsonArray();
        for (String n : new String[]{"guard", "shield", "shut", "strike", "sweep", "keep", "release", "fly", "land"}) names.add(n);
        ability.add("enum", names);
        useParams.getAsJsonObject("properties").add("ability", ability);
        JsonObject target = new JsonObject();
        target.addProperty("type", "string");
        target.addProperty("description", "For strike: the creature's name (empty: the worst threat to the player). For fly: up, player, away, or a place (water, flowers, tree, snow, high); add alone to leave the player.");
        useParams.getAsJsonObject("properties").add("target", target);
        JsonArray needed = new JsonArray();
        needed.add("ability");
        useParams.add("required", needed);
        tools.add(use);
        JsonObject recall = tool("minecraft_recall_line", "Read the original dialogue or event with this player's source ID.");
        JsonObject parameters = recall.getAsJsonObject("function").getAsJsonObject("parameters");
        JsonObject id = new JsonObject();
        id.addProperty("type", "integer");
        parameters.getAsJsonObject("properties").add("id", id);
        JsonArray required = new JsonArray();
        required.add("id");
        parameters.add("required", required);
        tools.add(recall);
        return tools;
    }

    private static JsonObject tool(String name, String description) {
        JsonObject parameters = new JsonObject();
        parameters.addProperty("type", "object");
        parameters.add("properties", new JsonObject());
        parameters.addProperty("additionalProperties", false);
        JsonObject function = new JsonObject();
        function.addProperty("name", name);
        function.addProperty("description", description);
        function.add("parameters", parameters);
        JsonObject tool = new JsonObject();
        tool.addProperty("type", "function");
        tool.add("function", function);
        return tool;
    }
}
