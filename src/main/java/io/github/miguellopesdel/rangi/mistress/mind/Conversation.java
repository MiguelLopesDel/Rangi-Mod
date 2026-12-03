package io.github.miguellopesdel.rangi.mistress.mind;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * One player's talk with Amaya: whether she is listening, what was said, and when she may answer. Holds no game
 * objects, so it runs the same in tests. Times are game ticks.
 */
public final class Conversation {
    /** After she speaks (or is spoken to by name), further lines need no name for this long. */
    static final long ENGAGED = 20 * 45;
    /** Lines kept for the model, and the longest one. */
    static final int KEPT = 3000;
    static final int LONGEST_LINE = 1000;
    /** The shortest gap between two questions to the model. */
    static final long GAP = 30;

    private static final Pattern NAME = Pattern.compile("\\bamaya\\b");

    private final List<String> savedBefore;
    private final Deque<Provider.Line> lines = new ArrayDeque<>();
    private long linesAdded;
    private long agyCursor;
    private long engagedUntil = Long.MIN_VALUE;
    private long lastAsked = Long.MIN_VALUE;
    private boolean waiting;
    private boolean due;

    public Conversation() {
        this(List.of());
    }

    Conversation(List<String> savedBefore) {
        this.savedBefore = List.copyOf(savedBefore);
    }

    List<String> savedBefore() {
        return savedBefore;
    }

    /** True when this line is meant for her: it names her, or she is already in a conversation with the speaker. */
    public boolean addressed(String message, long now) {
        return now <= engagedUntil || NAME.matcher(fold(message)).find();
    }

    /** Takes the player's line; she owes an answer from now on. */
    public void hear(String message, long now) {
        add(Provider.Role.USER, message);
        engagedUntil = now + ENGAGED;
        due = true;
    }

    /**
     * Whether a question should leave now: she owes an answer, none is in flight, and the last one left long enough
     * ago. Marks it as in flight when it may. Lines heard while one is in flight are answered by the next question.
     */
    public boolean ask(long now) {
        if (!due || waiting || lastAsked != Long.MIN_VALUE && now - lastAsked < GAP) return false;
        waiting = true;
        due = false;
        lastAsked = now;
        return true;
    }

    /** Her answer arrived (null: none came, and the lines she missed are not asked again). */
    public void answered(String reply, long now) {
        waiting = false;
        if (reply != null) spoken(reply, now);
    }

    public void spoken(String reply, long now) {
        add(Provider.Role.ASSISTANT, reply);
        engagedUntil = now + ENGAGED;
    }

    public boolean waiting() {
        return waiting;
    }

    public boolean due() {
        return due;
    }

    public List<Provider.Line> history() {
        return new ArrayList<>(lines);
    }

    List<Provider.Line> newAgyInput() {
        List<Provider.Line> snapshot = history();
        int start = (int) Math.max(0, snapshot.size() - (linesAdded - agyCursor));
        agyCursor = linesAdded;
        return snapshot.subList(start, snapshot.size()).stream().filter(line -> line.role() == Provider.Role.USER).toList();
    }

    private void add(Provider.Role role, String text) {
        String t = text.strip();
        if (t.length() > LONGEST_LINE) t = t.substring(0, LONGEST_LINE);
        lines.addLast(new Provider.Line(role, t));
        linesAdded++;
        while (lines.size() > KEPT) lines.removeFirst();
        // a kept history must start with the player, as most providers require
        while (!lines.isEmpty() && lines.peekFirst().role() != Provider.Role.USER) lines.removeFirst();
    }

    /** Lower case without accents, so "Amáya" or "AMAYA" still call her. */
    public static String fold(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    /** The longest line she says in chat (characters). */
    static final int SPOKEN = 800;

    /** What may be said in chat out of a model's raw answer, or null if nothing usable is left. */
    public static String speech(String raw) {
        if (raw == null) return null;
        String s = raw.strip();
        s = s.replaceFirst("(?i)^\\s*(<\\s*amaya\\s*>|amaya\\s*:)\\s*", "");
        s = s.replaceAll("\\*[^*]{0,200}\\*", " ");          // stage directions
        s = s.replaceAll("[\\r\\n]+", " ").replaceAll("\\s{2,}", " ").strip();
        if (s.length() >= 2 && (s.startsWith("\"") && s.endsWith("\"") || s.startsWith("“") && s.endsWith("”"))) {
            s = s.substring(1, s.length() - 1).strip();
        }
        if (s.length() > SPOKEN) {
            int cut = Math.max(s.lastIndexOf(". ", SPOKEN), Math.max(s.lastIndexOf("? ", SPOKEN), s.lastIndexOf("! ", SPOKEN)));
            s = cut > 80 ? s.substring(0, cut + 1) : s.substring(0, SPOKEN - 3) + "...";
        }
        return s.isEmpty() ? null : s;
    }
}
