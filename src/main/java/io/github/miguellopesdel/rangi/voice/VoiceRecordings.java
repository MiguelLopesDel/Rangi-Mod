package io.github.miguellopesdel.rangi.voice;

import java.util.*;
import java.util.function.Predicate;

/** Single-use recording tickets with expiry, replacement and a per-player start rate limit. */
public final class VoiceRecordings<T> {
    private record Ticket<T>(long id, long at, T context) { }
    private final Map<UUID, Ticket<T>> tickets = new HashMap<>();
    private final Map<UUID, Long> last = new HashMap<>();
    public boolean begin(UUID player, long id, long now, T context) {
        Long previous = last.get(player);
        if (previous != null && now - previous < 300_000_000L) return false;
        last.put(player, now); tickets.put(player, new Ticket<>(id, now, context)); return true;
    }
    public T take(UUID player, long id, long now, Predicate<T> valid) {
        Ticket<T> ticket = tickets.get(player);
        if (ticket == null || ticket.id != id) return null;
        tickets.remove(player);
        return now - ticket.at <= 12_000_000_000L && valid.test(ticket.context) ? ticket.context : null;
    }
    /** Explains a failed ticket check without consuming it or changing gameplay state. */
    public String rejectionReason(UUID player, long id, long now, Predicate<T> valid) {
        Ticket<T> ticket = tickets.get(player);
        if (ticket == null) return "missing_recording";
        if (ticket.id != id) return "recording_mismatch";
        if (now - ticket.at > 12_000_000_000L) return "expired_recording";
        return valid.test(ticket.context) ? "" : "context_changed";
    }
    public void cancel(UUID player, long id) {
        Ticket<T> ticket = tickets.get(player);
        if (ticket != null && ticket.id == id) tickets.remove(player);
    }
    public void expire(long now) { tickets.values().removeIf(t -> now - t.at > 12_000_000_000L); }
    public void remove(UUID player) { tickets.remove(player); last.remove(player); }
    public void clear() { tickets.clear(); last.clear(); }
}
