package com.mongodb.shiptracker.rotationlog.log_v6;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;

/**
 * Streaming logger that writes one CSV file per "type" (bucket key) and rotates files
 * per bucket by size and/or time. Integrates with existing CsvIntrospector to accept
 * arbitrary POJOs or Protobuf messages.
 *
 * Rotation policy & semantics:
 * - Size-based: rotate when written bytes in the current file exceed maxBytesPerFile.
 * - Time-based: rotate when current time >= nextRotationTime (set to now + rotationIntervalMs
 *   each time a file is created). Set rotationIntervalMs <= 0 to disable time-based rotation.
 * - Schema evolution: when a new row introduces columns not present in the current header,
 *   this implementation rotates the current file immediately and writes a new file that
 *   contains the expanded header. This ensures each CSV file has a stable header.
 * - Backups: keeps at most maxBackupFiles per bucket; older files are deleted when exceeded.
 *
 * Notes:
 * - This logger streams rows to disk as they are logged; it does not buffer all rows in memory.
 * - It is NOT synchronized. If you will use it concurrently from multiple threads, wrap calls
 *   to log(...) with external synchronization or create a thread-safe wrapper.
 */
public class RotatingPerTypeCsvLogger {

    private final Path directory;
    private final Function<Object, String> classifier;
    private final Charset charset;
    private final long maxBytesPerFile;
    private final long rotationIntervalMs;
    private final int maxBackupFiles;
    private final DateTimeFormatter tsFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
            .withZone(ZoneId.systemDefault());

    // bucketKey -> Bucket
    private final Map<String, Bucket> buckets = new LinkedHashMap<>();

    /**
     * Create a rotating logger.
     *
     * @param directory directory where CSV files will be created (will be created if missing)
     * @param classifier maps object -> bucket key (filename stem). Use obj -> obj.getClass().getSimpleName()
     * @param charset charset (e.g., UTF-8)
     * @param maxBytesPerFile rotate when file size estimate > this bytes (<=0 disables size rotation)
     * @param rotationIntervalMs rotate on time interval in milliseconds (<=0 disables time rotation)
     * @param maxBackupFiles how many rotated files to keep per bucket (older deleted), must be >=1
     */
    public RotatingPerTypeCsvLogger(Path directory,
                                    Function<Object, String> classifier,
                                    Charset charset,
                                    long maxBytesPerFile,
                                    long rotationIntervalMs,
                                    int maxBackupFiles) {
        this.directory = directory;
        this.classifier = classifier;
        this.charset = charset;
        this.maxBytesPerFile = maxBytesPerFile;
        this.rotationIntervalMs = rotationIntervalMs;
        this.maxBackupFiles = Math.max(1, maxBackupFiles);
    }

    public Set<String> bucketKeys() {
        return Collections.unmodifiableSet(buckets.keySet());
    }

    public static RotatingPerTypeCsvLogger defaultInstance(Path directory) {
        return new RotatingPerTypeCsvLogger(
                directory,
                o -> o.getClass().getSimpleName(),
                Charset.forName("UTF-8"),
                500 * 1024L, // 1 MB
                24 * 60 * 60 * 1000L, // daily rotation
                2
        );
    }

    /**
     * Log one object. This streams to the corresponding per-type CSV, rotating if needed.
     */
    public RotatingPerTypeCsvLogger log(Object obj) {
        if (obj == null) return this;
        String key = classifier.apply(obj);
        Bucket bucket = buckets.computeIfAbsent(key, k -> new Bucket(k));
        Map<String, String> flat = CsvIntrospector.toFlatStringMap(obj);
        bucket.writeRow(flat);
        return this;
    }

    /**
     * Log many objects (convenience).
     */
    public RotatingPerTypeCsvLogger logAll(Collection<?> objects) {
        if (objects == null) return this;
        for (Object o : objects) log(o);
        return this;
    }

    /**
     * Close all open writers. Call at shutdown to flush and release resources.
     */
    public void close() {
        for (Bucket b : buckets.values()) {
            try {
                b.closeQuiet();
            } catch (Exception ignored) {}
        }
    }

    // ---------------- Bucket implementation ----------------

    private final class Bucket {
        final String key;
        final LinkedHashSet<String> headers = new LinkedHashSet<>();
        BufferedWriter writer;
        Path currentFile;
        long bytesWritten; // approximate bytes written (sum of encoded lines)
        long nextRotationTime;
        int seq = 0;
        final Deque<Path> history = new ArrayDeque<>(); // oldest first

        Bucket(String key) {
            this.key = sanitizeKey(key);
        }

        /**
         * Write a single flattened row. If the row contains new columns not already present
         * in headers, we rotate immediately so the new file will contain the expanded header.
         */
        void writeRow(Map<String, String> row) {
            try {
                ensureDirectory();
                boolean schemaChanged = addNewHeaders(row.keySet());
                if (schemaChanged) {
                    rotate(); // create a fresh file with updated header
                } else {
                    // maybe rotate due to time expiry before writing
                    if (shouldRotateForTime()) rotate();
                    if (writer == null) openNewFileAndWriteHeader();
                }

                // Ensure writer is ready
                if (writer == null) openNewFileAndWriteHeader();

                // Build row columns according to current headers (deterministic order)
                List<String> cols = new ArrayList<>(headers.size());
                for (String h : headers) {
                    String v = row.getOrDefault(h, "");
                    cols.add(v == null ? "" : v);
                }
                String line = toCsvLine(cols) + "\n";
                writer.write(line);
                writer.flush();
                bytesWritten += line.getBytes(charset).length;

                if (shouldRotateForSize()) {
                    rotate();
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private boolean addNewHeaders(Set<String> keys) {
            boolean changed = false;
            for (String k : keys) {
                if (!headers.contains(k)) {
                    headers.add(k);
                    changed = true;
                }
            }
            return changed;
        }

        private boolean shouldRotateForSize() {
            return maxBytesPerFile > 0 && bytesWritten > maxBytesPerFile;
        }

        private boolean shouldRotateForTime() {
            return rotationIntervalMs > 0 && System.currentTimeMillis() >= nextRotationTime;
        }

        private void rotate() throws IOException {
            closeQuiet();
            openNewFileAndWriteHeader();
            purgeOldBackupsIfNeeded();
        }

        private void purgeOldBackupsIfNeeded() {
            while (history.size() > maxBackupFiles) {
                Path old = history.pollFirst();
                try {
                    Files.deleteIfExists(old);
                } catch (IOException ignored) {}
            }
        }

        private void openNewFileAndWriteHeader() throws IOException {
            // Ensure unique filename with timestamp and seq
            String filename = String.format("%s_%01d.csv", key, seq++);
            currentFile = directory.resolve(filename);
            // Open writer
            writer = Files.newBufferedWriter(currentFile, charset, StandardOpenOption.CREATE_NEW);
            // Write header line (current headers order)
            List<String> headerList = new ArrayList<>(headers);
            String headerLine = toCsvLine(headerList) + "\n";
            writer.write(headerLine);
            writer.flush();
            bytesWritten = headerLine.getBytes(charset).length;
            history.addLast(currentFile);
            // Set next rotation time
            if (rotationIntervalMs > 0) {
                nextRotationTime = System.currentTimeMillis() + rotationIntervalMs;
            } else {
                nextRotationTime = Long.MAX_VALUE;
            }
        }

        private void closeQuiet() {
            if (writer != null) {
                try {
                    writer.close();
                } catch (IOException ignored) {}
                writer = null;
            }
            bytesWritten = 0;
            currentFile = null;
        }
    }

    // ---------------- utilities ----------------

    private void ensureDirectory() throws IOException {
        if (!Files.exists(directory)) {
            Files.createDirectories(directory);
        }
    }

    private String sanitizeKey(String key) {
        // Remove path separators and whitespace, keep alphanumerics, dot, dash, underscore
        String s = key == null ? "unknown" : key;
        s = s.replaceAll("[^A-Za-z0-9._-]", "_");
        if (s.isEmpty()) s = "unknown";
        return s;
    }

    // CSV escaping (RFC4180-like)
    private static String toCsvLine(List<String> values) {
        StringBuilder sb = new StringBuilder(values.size() * 8);
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(escape(values.get(i)));
        }
        return sb.toString();
    }

    private static String escape(String s) {
        if (s == null) return "";
        boolean mustQuote = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ',' || c == '"' || c == '\n' || c == '\r') {
                mustQuote = true;
                break;
            }
        }
        if (!mustQuote) return s;
        StringBuilder sb = new StringBuilder(s.length() + 8);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') sb.append("\"\"");
            else sb.append(c);
        }
        sb.append('"');
        return sb.toString();
    }
}