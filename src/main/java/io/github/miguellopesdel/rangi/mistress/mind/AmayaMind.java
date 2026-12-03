package io.github.miguellopesdel.rangi.mistress.mind;

import io.github.miguellopesdel.rangi.Rangi;
import io.github.miguellopesdel.rangi.mistress.ArmsMistress;
import io.github.miguellopesdel.rangi.mistress.Mistress;
import io.github.miguellopesdel.rangi.mistress.MistressMode;
import io.github.miguellopesdel.rangi.mistress.wild.Judgement;
import io.github.miguellopesdel.rangi.mistress.wild.Regard;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Amaya hears her owner's chat and answers through the configured language model. The question is put together on
 * the game thread, travels off it, and her answer is spoken back on it. Without a configured provider nothing here runs.
 */
@Mod.EventBusSubscriber(modid = Rangi.MOD_ID)
public final class AmayaMind {
    /** How near her the speaker must be for her to hear, and how far her answer carries (blocks). */
    static final double HEARING = 24;
    static final double CARRY = 32;
    /** Ticks between looks for questions that are due. */
    static final int PACE = 5;
    /** At most one warning in the log per this many ticks, so a broken setup does not flood it. */
    static final long WARN_EVERY = 20 * 60;

    private static final Map<UUID, Conversation> TALKS = new HashMap<>();
    private static long lastWarned = Long.MIN_VALUE;

    public static void resetConversation(MinecraftServer server, UUID player) {
        TALKS.remove(player);
        AgyDialogue.reset(server, player);
    }

    private AmayaMind() {
    }

    @SubscribeEvent
    public static void chat(ServerChatEvent event) {
        ServerPlayer player = event.getPlayer();
        MinecraftServer server = player.getServer();
        Provider.Settings settings = MindConfig.settings();
        if (server == null || settings == null) return;
        if (io.github.miguellopesdel.rangi.mistress.wild.AmayaWild.hear(player, event.getRawText())) return;
        if (!player.getUUID().equals(Mistress.get(server).owner())) return;
        ArmsMistress her = Mistress.body(server);
        if (her == null || her.level() != player.level() || her.distanceToSqr(player) > HEARING * HEARING) return;
        Mistress mistress = Mistress.get(server);
        Regard regard = mistress.regards.get(player.getUUID());
        Conversation talk = TALKS.computeIfAbsent(player.getUUID(),
                id -> new Conversation(regard == null ? List.of() : regard.lastWords));
        long now = server.getTickCount();
        if (!talk.addressed(event.getRawText(), now)) return;
        String text = event.getRawText();
        if (settings.kind() == Provider.Kind.AGY) {
            Regard memory = mistress.regards.computeIfAbsent(player.getUUID(), id -> new Regard());
            text = memory.remember(player.getGameProfile().getName(), text);
            mistress.setDirty();
        }
        talk.hear(text, now);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || TALKS.isEmpty()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        if (now % PACE != 0 || TALKS.values().stream().noneMatch(Conversation::due)) return;
        Provider.Settings settings = MindConfig.settings();
        if (settings == null) return;
        for (Map.Entry<UUID, Conversation> entry : TALKS.entrySet()) {
            Conversation talk = entry.getValue();
            if (!talk.due()) continue;
            ServerPlayer owner = server.getPlayerList().getPlayer(entry.getKey());
            ArmsMistress her = Mistress.body(server);
            if (owner == null || her == null || !entry.getKey().equals(Mistress.get(server).owner())) continue;
            // what she saw them do since her last line goes with what they said
            for (String seen : Sight.take(owner.getUUID())) {
                Regard memory = Mistress.get(server).regards.computeIfAbsent(owner.getUUID(), id -> new Regard());
                talk.hear("(" + memory.remember("Game event", seen) + ")", now);
            }
            if (!talk.ask(now)) continue;
            AmayaPrompt.Context context = context(server, owner);
            var reply = settings.kind() == Provider.Kind.AGY
                    ? AgyDialogue.reply(settings, server, owner, talk,
                            "Mode: bonded. The player is your bonded companion. Speak to them; set action to none.\n" + AmayaPrompt.situation(context), talk.savedBefore())
                    : Provider.reply(settings, AmayaPrompt.system(settings.family(), context, false), talk.history());
            reply.whenComplete((raw, error) -> server.execute(() -> {
                if (TALKS.get(owner.getUUID()) != talk) return;
                if (error != null) warn(server, settings, error);
                boolean agy = settings.kind() == Provider.Kind.AGY;
                Judgement judgement = error == null && agy ? Judgement.parse(raw) : null;
                String line = error == null ? Conversation.speech(agy ? (judgement == null ? null : judgement.say()) : raw) : null;
                talk.answered(line, server.getTickCount());
                if (line == null) return;
                if (agy) {
                    Mistress mistress = Mistress.get(server);
                    Regard regard = mistress.regards.computeIfAbsent(owner.getUUID(), id -> new Regard());
                    regard.updatePending(raw);
                    AgyDialogue.markShown(server, owner, regard.remember("Amaya", line));
                    mistress.setDirty();
                }
                speak(server, owner.getUUID(), line);
            }));
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        TALKS.clear();
        AgyDialogue.stop(event.getServer());
    }

    private static void speak(MinecraftServer server, UUID ownerId, String line) {
        ArmsMistress her = Mistress.body(server);
        if (her == null) return;
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        if (owner != null && owner.level() == her.level()) her.getLookControl().setLookAt(owner, 30, 30);
        Component said = Component.translatable("rangi.mistress.say", her.getDisplayName(), Component.literal(line));
        for (ServerPlayer p : ((ServerLevel) her.level()).players()) {
            if (p.distanceToSqr(her) <= CARRY * CARRY) p.sendSystemMessage(said);
        }
    }

    private static void warn(MinecraftServer server, Provider.Settings settings, Throwable error) {
        long now = server.getTickCount();
        if (lastWarned != Long.MIN_VALUE && now - lastWarned < WARN_EVERY) return;
        lastWarned = now;
        Throwable cause = error.getCause() != null ? error.getCause() : error;
        Rangi.LOGGER.warn("Amaya could not answer through {}: {}", settings, cause.getMessage() != null
                ? cause.getMessage() : cause.getClass().getSimpleName());
    }

    /** The situation in words, read on the game thread. */
    private static final String[] MOONS = {"full", "waning gibbous", "last quarter", "waning crescent", "new",
            "waxing crescent", "first quarter", "waxing gibbous"};

    /** How the place feels to stand in: its light, how deep or high, and what was built there. */
    static String surroundings(ServerLevel level, ServerPlayer player) {
        net.minecraft.core.BlockPos pos = player.blockPosition();
        StringBuilder s = new StringBuilder();
        int light = level.getMaxLocalRawBrightness(pos);
        if (light <= 3) s.append(", dark");
        else if (light <= 7) s.append(", dim");
        if (!level.canSeeSky(pos) && pos.getY() < level.getSeaLevel() - 10) s.append(", deep underground");
        else if (pos.getY() > 160) s.append(", high up");
        var structures = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE);
        var inside = new java.util.StringJoiner(", ");
        for (var structure : level.structureManager().getAllStructuresAt(pos).keySet()) {
            var key = structures.getKey(structure);
            if (key != null) inside.add(key.getPath().replace('_', ' '));
        }
        if (inside.length() > 0) s.append(", in or by a ").append(inside);
        // other people about: she sees them as plainly as the player does (and senses the unseen)
        var people = new java.util.StringJoiner(", ");
        for (var other : level.players()) {
            if (other == player || other.isSpectator() || other.distanceTo(player) > 32 || !Mistress.person(other)) continue;
            people.add(other.getGameProfile().getName() + " (another player, " + Math.round(other.distanceTo(player)) + " blocks from them"
                    + (other.isInvisible() ? ", invisible to the eye but not to you" : "")
                    + (other.getMainHandItem().isEmpty() ? "" : ", holding " + other.getMainHandItem().getHoverName().getString()) + ")");
        }
        if (people.length() > 0) s.append("; other people here: ").append(people);
        return s.toString();
    }

    public static AmayaPrompt.Context context(MinecraftServer server, ServerPlayer owner) {
        ServerLevel level = owner.serverLevel();
        MistressMode mode = Mistress.get(server).mode();
        String stance = switch (mode) {
            case PASSIVE -> "passive: you follow and never strike";
            case DEFENSIVE -> "defensive: you strike only what threatens them or you";
            case AGGRESSIVE -> "aggressive: you kill every living thing about you but them and theirs";
        };
        long day = level.getDayTime() % 24000;
        String time = day < 1000 ? "dawn" : day < 11500 ? "day" : day < 13500 ? "dusk" : day < 23000 ? "night" : "dawn";
        if (day >= 12000 && day < 23500 && level.dimensionType().hasSkyLight()) time += ", " + MOONS[level.getMoonPhase()] + " moon";
        String weather = level.isThundering() ? "thunderstorm" : level.isRaining()
                ? (level.getBiome(owner.blockPosition()).value().coldEnoughToSnow(owner.blockPosition()) ? "snow" : "rain")
                : "clear";
        String biome = level.getBiome(owner.blockPosition()).unwrapKey().map(k -> k.location().getPath().replace('_', ' '))
                .orElse("unknown land");
        String place = level.dimension().location().getPath().replace('_', ' ') + ", " + biome
                + (level.canSeeSky(owner.blockPosition()) ? "" : ", under cover") + surroundings(level, owner);
        float health = owner.getHealth() / owner.getMaxHealth();
        String state = health >= 0.95f ? "unhurt" : health > 0.6f ? "lightly hurt" : health > 0.3f ? "hurt" : "badly hurt";
        if (owner.getFoodData().getFoodLevel() < 7) state += ", hungry";
        if (owner.getAbsorptionAmount() > 0) state += ", has absorption";
        if (owner.isOnFire()) state += ", on fire";
        if (owner.isUnderWater()) state += ", underwater";
        if (owner.isCreative()) state += ", in Creative mode";
        String bearing = Sight.bearing(owner);
        if (!bearing.isEmpty()) state += "; where they are: " + bearing;
        // ordinary foes near; bosses and giants from farther off
        // (beings in a person's shape, put in the world by some mod, are weighed as foes too)
        var nearby = level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, owner.getBoundingBox().inflate(Foes.GREAT_FAR),
                e -> Foes.present(e) && e != owner && (e instanceof Mob mob && mob.getTarget() == owner || Foes.hostile(e)
                        && (!(e instanceof net.minecraft.world.entity.NeutralMob neutral) || neutral.isAngry())
                        || Foes.great(e) && !(e instanceof net.minecraft.world.entity.player.Player)
                        || e instanceof net.minecraft.world.entity.player.Player p && !Mistress.person(p) && !p.isSpectator())
                        && (owner.distanceTo(e) <= 16 || Foes.great(e)));
        String threats = "none";
        if (!nearby.isEmpty()) {
            var details = new java.util.StringJoiner(", ");
            // the greatest first, then the nearest: a giant matters more than the zombie beside it
            nearby.sort(java.util.Comparator.comparingInt((net.minecraft.world.entity.LivingEntity e) -> Foes.boss(e) ? 0 : Foes.great(e) ? 1 : 2)
                    .thenComparingDouble(owner::distanceToSqr));
            for (var e : nearby.subList(0, Math.min(4, nearby.size()))) details.add(Foes.describe(e, owner));
            threats = nearby.size() + " nearby: " + details;
        }
        ItemStack held = owner.getMainHandItem();
        String holding = held.isEmpty() ? "nothing" : held.getHoverName().getString();
        if (!owner.getOffhandItem().isEmpty()) holding += "; off hand: " + owner.getOffhandItem().getHoverName().getString();
        return new AmayaPrompt.Context(owner.getGameProfile().getName(), stance, time, weather, place, state, threats,
                holding, List.of(), owner.getLanguage());
    }
}
