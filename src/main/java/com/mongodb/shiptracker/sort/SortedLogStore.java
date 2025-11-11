package com.mongodb.shiptracker.sort;
import java.time.Instant;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe store that keeps log entries sorted by timestamp while allowing out-of-order arrivals
 * from multiple servers. Entries with the same timestamp are kept in arrival order.
 *
 * Typical usage:
 *   SortedLogStore store = new SortedLogStore();
 *   store.add(Instant.now(), "server-a", "message A1");
 *   store.add(Instant.now().minusSeconds(5), "server-b", "message B0 (older)");
 *   List<SortedLogStore.LogEntry> snapshot = store.snapshot(); // always sorted by timestamp
 *
 * Optional: drainUpTo(watermark) lets you consume logs up to a safe watermark (useful for streaming).
 */
public final class SortedLogStore {

    /**
     * A monotonically increasing sequence to break ties for identical timestamps
     * and preserve arrival order.
     */
    private final AtomicLong seq = new AtomicLong(0);

    /**
     * Sorted structure keyed by epoch millis. Each key holds a deque preserving arrival order
     * for entries that share the same timestamp.
     */
    private final ConcurrentSkipListMap<Long, ConcurrentLinkedDeque<LogEntry>> byTimestamp =
            new ConcurrentSkipListMap<>();

    /**
     * Optional retention for automatic trimming. If <= 0, no automatic trimming is performed.
     */
    private final long retentionMillis;

    public SortedLogStore() {
        this(0);
    }

    /**
     * @param retentionMillis keep only entries within the last retentionMillis relative to newest seen.
     *                        Set <= 0 to disable.
     */
    public SortedLogStore(long retentionMillis) {
        this.retentionMillis = retentionMillis;
    }

    /**
     * Add a log entry (out-of-order safe). The entry is stored in timestamp order.
     */
    public void add(Instant timestamp, String source, String message) {
        Objects.requireNonNull(timestamp, "timestamp");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(message, "message");
        add(new LogEntry(timestamp.toEpochMilli(), seq.incrementAndGet(), source, message));
    }

    /**
     * Add a log entry (out-of-order safe). Prefer the other overload unless you need full control.
     */
    public void add(LogEntry entry) {
        Objects.requireNonNull(entry, "entry");
        byTimestamp
                .computeIfAbsent(entry.epochMillis, k -> new ConcurrentLinkedDeque<>())
                .addLast(entry);

        if (retentionMillis > 0) {
            trimToRetention(entry.epochMillis);
        }
    }

    /**
     * Returns a new list containing all entries sorted by timestamp ascending,
     * then by arrival order for ties.
     */
    public List<LogEntry> snapshot() {
        List<LogEntry> out = new ArrayList<>();
        for (Map.Entry<Long, ConcurrentLinkedDeque<LogEntry>> e : byTimestamp.entrySet()) {
            // Snapshot each deque in arrival order
            for (LogEntry le : e.getValue()) {
                out.add(le);
            }
        }
        return out;
    }

    /**
     * Drains (removes and returns) all entries with timestamp <= watermark.
     * Useful for streaming consumers that only emit logs once they are "safe" to output.
     */
    public List<LogEntry> drainUpTo(Instant watermark) {
        Objects.requireNonNull(watermark, "watermark");
        long wm = watermark.toEpochMilli();
        List<LogEntry> out = new ArrayList<>();

        // Get a view of all keys up to the watermark (inclusive)
        NavigableMap<Long, ConcurrentLinkedDeque<LogEntry>> head = byTimestamp.headMap(wm, true);

        // We need to copy keys to avoid concurrent modification while removing.
        List<Long> keys = new ArrayList<>(head.keySet());
        for (Long key : keys) {
            ConcurrentLinkedDeque<LogEntry> q = byTimestamp.get(key);
            if (q == null) continue;

            // Drain the entire deque for this timestamp (kept in arrival order)
            for (Iterator<LogEntry> it = q.iterator(); it.hasNext(); ) {
                out.add(it.next());
                it.remove();
            }
            // Remove empty bucket
            byTimestamp.remove(key, q);
        }
        return out;
    }

    /**
     * Removes all entries older than (newestEpochMillis - retentionMillis).
     */
    private void trimToRetention(long newestEpochMillis) {
        long cutoff = newestEpochMillis - retentionMillis;
        if (cutoff <= Long.MIN_VALUE) return;

        NavigableMap<Long, ConcurrentLinkedDeque<LogEntry>> old = byTimestamp.headMap(cutoff, false);
        List<Long> keys = new ArrayList<>(old.keySet());
        for (Long key : keys) {
            byTimestamp.remove(key);
        }
    }

    /**
     * Immutable log entry record.
     */
    public static final class LogEntry {
        public final long epochMillis;
        public final long arrivalSeq; // tie-breaker for identical timestamps
        public final String source;
        public final String message;

        public LogEntry(long epochMillis, long arrivalSeq, String source, String message) {
            this.epochMillis = epochMillis;
            this.arrivalSeq = arrivalSeq;
            this.source = source;
            this.message = message;
        }

        public Instant timestamp() { return Instant.ofEpochMilli(epochMillis); }

        @Override
        public String toString() {
            return "LogEntry{" +
                    "ts=" + Instant.ofEpochMilli(epochMillis) +
                    ", seq=" + arrivalSeq +
                    ", source='" + source + '\'' +
                    ", message='" + message + '\'' +
                    '}';
        }
    }

    // Demo
    public static void main(String[] args) throws Exception {
        SortedLogStore store = new SortedLogStore(Duration.ofMinutes(10).toMillis());

        Instant t0 = Instant.now();
        // Simulate out-of-order from two servers
        store.add(t0.plusSeconds(5), "server-a", "A+5");
        store.add(t0.minusSeconds(2), "server-b", "B-2");
        store.add(t0.plusSeconds(1), "server-a", "A+1");
        store.add(t0, "server-b", "B+0");
        store.add(t0.plusSeconds(1), "server-b", "B+1 (same timestamp as A+1)");

        System.out.println("Snapshot (sorted):");
        for (LogEntry e : store.snapshot()) {
            System.out.println(e);
        }

        System.out.println("\nDrain up to t0+1s:");
        List<LogEntry> drained = store.drainUpTo(t0.plusSeconds(1));
        for (LogEntry e : drained) {
            System.out.println(e);
        }

        System.out.println("\nRemaining in store:");
        for (LogEntry e : store.snapshot()) {
            System.out.println(e);
        }
    }
}