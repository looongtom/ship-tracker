package com.mongodb.shiptracker.sort.log_v5;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Function;

/**
 * Logs objects segregated by their runtime class (or a custom classifier) and
 * writes one CSV file per type. Each type has its own evolving header schema
 * (union of all field names discovered for that type).
 *
 * Typical usage:
 *   PerTypeCsvLogger logger = PerTypeCsvLogger.defaultInstance();
 *   logger.log(userObj);
 *   logger.log(orderObj);
 *   logger.writeAll(Path.of("export"));
 *
 * You will get export/User.csv, export/Order.csv, etc.
 */
public class PerTypeCsvLogger {

    /**
     * Holds rows + header information for one logical type bucket.
     */
    private static final class TypeBucket {
        final LinkedHashSet<String> headers = new LinkedHashSet<>();
        final List<Map<String,String>> rows = new ArrayList<>();
        void addRow(Map<String,String> row) {
            headers.addAll(row.keySet());
            rows.add(row);
        }
    }

    private final Map<String, PerTypeCsvLogger.TypeBucket> buckets = new LinkedHashMap<>();
    private final Function<Object, String> classifier;
    private final Charset charset;
    private final boolean includeSubclassInParentBucket;

    /**
     * @param classifier Function to convert an object to a bucket key (filename stem).
     *                   Example: obj -> obj.getClass().getSimpleName()
     * @param charset Output charset (UTF-8 recommended).
     * @param includeSubclassInParentBucket If true, subclasses are grouped by their
     *                                      immediate superclass simple name instead of
     *                                      their own runtime simple name. (Useful if
     *                                      you want a single CSV for a hierarchy.)
     */
    public PerTypeCsvLogger(Function<Object,String> classifier,
                            Charset charset,
                            boolean includeSubclassInParentBucket) {
        this.classifier = classifier;
        this.charset = charset;
        this.includeSubclassInParentBucket = includeSubclassInParentBucket;
    }

    /**
     * Creates a default instance grouping strictly by runtime simple class name.
     */
    public static PerTypeCsvLogger defaultInstance() {
        return new PerTypeCsvLogger(
                o -> o.getClass().getSimpleName(),
                Charset.forName("UTF-8"),
                false
        );
    }

    /**
     * Creates an instance that groups subclasses under their direct superclass.
     * Example: class PremiumUser extends User -> goes into "User.csv".
     */
    public static PerTypeCsvLogger superclassGrouping() {
        return new PerTypeCsvLogger(
                o -> {
                    Class<?> c = o.getClass();
                    Class<?> superC = c.getSuperclass();
                    if (superC != null && superC != Object.class) {
                        return superC.getSimpleName();
                    }
                    return c.getSimpleName();
                },
                Charset.forName("UTF-8"),
                true
        );
    }

    public PerTypeCsvLogger log(Object obj) {
        if (obj == null) return this;
        String key = classifier.apply(obj);
        PerTypeCsvLogger.TypeBucket bucket = buckets.computeIfAbsent(key, k -> new PerTypeCsvLogger.TypeBucket());
        Map<String,String> flat = CsvIntrospector.toFlatStringMap(obj);
        bucket.addRow(flat);
        return this;
    }

    public PerTypeCsvLogger logAll(Collection<?> objects) {
        if (objects != null) {
            for (Object o : objects) log(o);
        }
        return this;
    }

    /**
     * Writes every bucket as <directory>/<bucketKey>.csv (overwriting if exists).
     */
    public void writeAll(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            Files.createDirectories(directory);
        }
        for (Map.Entry<String, PerTypeCsvLogger.TypeBucket> e : buckets.entrySet()) {
            String filename = e.getKey() + ".csv";
            Path target = directory.resolve(filename);
            writeBucket(e.getValue(), target);
        }
    }

    /**
     * Write ONE specified bucket to a Writer. Useful for streaming a specific class.
     */
    public void writeBucketTo(String bucketKey, Writer writer) throws IOException {
        PerTypeCsvLogger.TypeBucket bucket = buckets.get(bucketKey);
        if (bucket == null) {
            throw new IllegalArgumentException("No bucket for key: " + bucketKey);
        }
        try (writer) {
            writeBucketInternal(bucket, writer);
        }
    }

    public void clear() {
        buckets.clear();
    }

    public Set<String> bucketKeys() {
        return Collections.unmodifiableSet(buckets.keySet());
    }

    private void writeBucket(PerTypeCsvLogger.TypeBucket bucket, Path path) throws IOException {
        try (BufferedWriter w = Files.newBufferedWriter(path, charset)) {
            writeBucketInternal(bucket, w);
        }
    }

    private void writeBucketInternal(PerTypeCsvLogger.TypeBucket bucket, Writer writer) throws IOException {
        List<String> headerList = new ArrayList<>(bucket.headers);
        writer.write(toCsvLine(headerList));
        writer.write("\n");
        for (Map<String,String> row : bucket.rows) {
            List<String> cols = new ArrayList<>(headerList.size());
            for (String h : headerList) {
                String v = row.getOrDefault(h, "");
                cols.add(v == null ? "" : v);
            }
            writer.write(toCsvLine(cols));
            writer.write("\n");
        }
        writer.flush();
    }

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