package io.github.miguellopesdel.rangi.mistress.wild;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * What Amaya makes of one player, kept with her (not her body) so it outlives every meeting: how fond of them she is
 * (−100 hatred to 100), how much she respects them, how irritated she is right now, how often and on how many days
 * they met, the trial she set them, and the last words between them. {@link Courtship} moves these numbers; the
 * language model never does. Times are game ticks; days are game days.
 */
public final class Regard {
    /** At or below this she comes to such a player only to drive them out. */
    public static final int HATRED = -60;

    public double feeling;
    public double respect;
    public double irritation;
    public long irritatedAt = Long.MIN_VALUE;
    public int meetings;
    public long lastMet = Long.MIN_VALUE;
    public long notBefore = Long.MIN_VALUE;
    /** Distinct game days on which they met, and the last of them. */
    public int days;
    public long lastDay = Long.MIN_VALUE;
    /** Fondness gained on {@link #gainDay}, and in the meeting under way (both are capped). */
    public long gainDay = Long.MIN_VALUE;
    public double gainedToday, gainedThisMeeting, respectThisMeeting;
    /** The trial she set (null: none yet), whether it was met, and from when it counts. */
    public String trial;
    public boolean trialMet;
    public long trialSince = Long.MIN_VALUE;
    /** How often she drove them out, until when the last time keeps them out, and when she last killed them. */
    public int expulsions;
    public long banishedUntil = Long.MIN_VALUE;
    public long lastKilled = Long.MIN_VALUE;
    public int deathsInMeetings;
    public int killsByAmaya;
    public int creativeKills;
    public boolean creativeKillUnmentioned;
    public int returns;
    boolean inVale;
    boolean valePositionKnown;
    private long nextMessageId = 1;
    public long expelledAt = Long.MIN_VALUE;
    /** The meeting under way with them, kept so a restart does not wipe it: she weighs their fate, leans to kill, hunts them. */
    public boolean confronting, leansToKill, hunting;
    /** What she asked of them, or agreed with them, for a later meeting (null: nothing), and when. */
    public String promise;
    public long promisedAt = Long.MIN_VALUE;
    /** The last lines between them, oldest first ("Name: words" / "Amaya: words"). */
    public final List<String> lastWords = new ArrayList<>();

    private final java.util.Map<Long, String> archive = new java.util.LinkedHashMap<>();
    private final java.util.Set<Long> pending = new java.util.LinkedHashSet<>();

    public void resetConversation() {
        lastWords.clear();
        archive.clear();
        pending.clear();
        creativeKillUnmentioned = false;
    }

    public String recall(long id) {
        return archive.get(id);
    }

    public String unfinished() {
        return pending.stream().map(archive::get).collect(java.util.stream.Collectors.joining("\n"));
    }

    public void updatePending(String raw) {
        if (raw == null) return;
        try {
            var ids = com.google.gson.JsonParser.parseString(raw).getAsJsonObject().getAsJsonArray("pending_ids");
            if (ids == null) return;
            var verified = new java.util.LinkedHashSet<Long>();
            for (var entry : ids) {
                long id = entry.getAsLong();
                String line = archive.get(id);
                if (line != null && !line.startsWith("#" + id + " Amaya:") && !line.startsWith("#" + id + " Game event:"))
                    verified.add(id);
            }
            pending.clear();
            pending.addAll(verified);
        } catch (RuntimeException ignored) {
            // An incomplete model response leaves the previous record intact.
        }
    }

    public String remember(String speaker, String text) {
        String said = text.strip();
        if (EVENT.equals(speaker)) {
            String folded = fold(said);
            if (folded != null) return folded;
        }
        String line = "#" + nextMessageId++ + " " + speaker + ": " + said;
        if (line.length() > LONGEST_LINE) line = line.substring(0, LONGEST_LINE);
        archive.put(nextMessageId - 1, line);
        lastWords.add(line);
        while (lastWords.size() > AmayaWild.WORDS_KEPT) lastWords.remove(0);
        // the archive reaches further back than the window, so an open question keeps its source line
        while (archive.size() > 4 * AmayaWild.WORDS_KEPT) archive.remove(archive.keySet().iterator().next());
        return line;
    }

    static final String EVENT = "Game event";
    static final int LONGEST_LINE = 1000;
    private static final java.util.regex.Pattern TIMES = java.util.regex.Pattern.compile(" \\(x(\\d+)\\)$");

    /**
     * The same game event again, with no word said since: the earlier line counts it ("(x3)") instead of a new line,
     * so coming and going does not crowd the talk out of her memory. Null when it is not a repeat.
     */
    private String fold(String event) {
        for (int i = lastWords.size() - 1; i >= 0; i--) {
            String line = lastWords.get(i);
            int colon = line.indexOf(": ");
            if (colon < 0 || !line.substring(line.indexOf(' ') + 1, colon).equals(EVENT)) return null;
            String body = line.substring(colon + 2);
            var m = TIMES.matcher(body);
            boolean counted = m.find();
            int times = counted ? Integer.parseInt(m.group(1)) : 1;
            if (!(counted ? body.substring(0, m.start()) : body).equals(event)) continue;
            String updated = line.substring(0, colon + 2) + event + " (x" + (times + 1) + ")";
            lastWords.set(i, updated);
            long id = Long.parseLong(line.substring(1, line.indexOf(' ')));
            archive.put(id, updated);
            return updated;
        }
        return null;
    }

    public boolean hated() {
        return feeling <= HATRED;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("Feeling", feeling);
        tag.putDouble("Respect", respect);
        tag.putDouble("Irritation", irritation);
        tag.putLong("IrritatedAt", irritatedAt);
        tag.putInt("Meetings", meetings);
        tag.putLong("LastMet", lastMet);
        tag.putLong("NotBefore", notBefore);
        tag.putInt("Days", days);
        tag.putLong("LastDay", lastDay);
        tag.putLong("GainDay", gainDay);
        tag.putDouble("GainedToday", gainedToday);
        if (trial != null) tag.putString("Trial", trial);
        tag.putBoolean("TrialMet", trialMet);
        tag.putLong("TrialSince", trialSince);
        tag.putInt("Expulsions", expulsions);
        tag.putLong("BanishedUntil", banishedUntil);
        tag.putLong("LastKilled", lastKilled);
        tag.putLong("ExpelledAt", expelledAt);
        tag.putInt("DeathsInMeetings", deathsInMeetings);
        tag.putInt("KillsByAmaya", killsByAmaya);
        tag.putInt("CreativeKills", creativeKills);
        tag.putBoolean("CreativeKillUnmentioned", creativeKillUnmentioned);
        tag.putInt("Returns", returns);
        if (valePositionKnown) tag.putBoolean("InVale", inVale);
        tag.putLong("NextMessageId", nextMessageId);
        tag.putBoolean("Confronting", confronting);
        tag.putBoolean("LeansToKill", leansToKill);
        tag.putBoolean("Hunting", hunting);
        if (promise != null) tag.putString("Promise", promise);
        tag.putLong("PromisedAt", promisedAt);
        ListTag words = new ListTag();
        for (String w : lastWords) words.add(StringTag.valueOf(w));
        tag.put("LastWords", words);
        ListTag entries = new ListTag();
        for (String line : archive.values()) entries.add(StringTag.valueOf(line));
        tag.put("DialogueArchive", entries);
        tag.putLongArray("PendingDialogue", pending.stream().mapToLong(Long::longValue).toArray());
        return tag;
    }

    public static Regard load(CompoundTag tag) {
        Regard r = new Regard();
        r.feeling = Math.max(-100, Math.min(100, tag.getDouble("Feeling")));
        r.respect = tag.getDouble("Respect");
        r.irritation = tag.getDouble("Irritation");
        r.irritatedAt = time(tag, "IrritatedAt");
        r.meetings = tag.getInt("Meetings");
        r.lastMet = time(tag, "LastMet");
        r.notBefore = time(tag, "NotBefore");
        r.days = tag.getInt("Days");
        r.lastDay = time(tag, "LastDay");
        r.gainDay = time(tag, "GainDay");
        r.gainedToday = tag.getDouble("GainedToday");
        if (tag.contains("Trial")) r.trial = tag.getString("Trial");
        r.trialMet = tag.getBoolean("TrialMet");
        r.trialSince = time(tag, "TrialSince");
        r.expulsions = tag.getInt("Expulsions");
        r.banishedUntil = time(tag, "BanishedUntil");
        r.lastKilled = time(tag, "LastKilled");
        r.expelledAt = time(tag, "ExpelledAt");
        r.deathsInMeetings = tag.getInt("DeathsInMeetings");
        r.killsByAmaya = tag.getInt("KillsByAmaya");
        r.creativeKills = tag.getInt("CreativeKills");
        r.creativeKillUnmentioned = tag.getBoolean("CreativeKillUnmentioned");
        r.returns = tag.getInt("Returns");
        r.valePositionKnown = tag.contains("InVale");
        r.inVale = tag.getBoolean("InVale");
        r.confronting = tag.getBoolean("Confronting");
        r.leansToKill = tag.getBoolean("LeansToKill");
        r.hunting = tag.getBoolean("Hunting");
        if (tag.contains("Promise")) r.promise = tag.getString("Promise");
        r.promisedAt = time(tag, "PromisedAt");
        long nextId = tag.getLong("NextMessageId");
        for (Tag t : tag.getList("LastWords", Tag.TAG_STRING)) {
            String line = t.getAsString();
            r.lastWords.add(nextId > 0 ? line : "#" + r.nextMessageId++ + " " + line);
        }
        if (nextId > 0) r.nextMessageId = nextId;
        List<String> entries = new ArrayList<>();
        for (Tag t : tag.getList("DialogueArchive", Tag.TAG_STRING)) entries.add(t.getAsString());
        if (entries.isEmpty()) entries.addAll(r.lastWords);
        for (String line : entries) {
            int space = line.indexOf(' ');
            if (line.startsWith("#") && space > 1) {
                try { r.archive.put(Long.parseLong(line.substring(1, space)), line); }
                catch (NumberFormatException ignored) { /* Ignore malformed legacy IDs. */ }
            }
        }
        for (long id : tag.getLongArray("PendingDialogue")) if (r.archive.containsKey(id)) r.pending.add(id);
        return r;
    }

    private static long time(CompoundTag tag, String key) {
        return tag.contains(key) ? tag.getLong(key) : Long.MIN_VALUE;
    }
}
