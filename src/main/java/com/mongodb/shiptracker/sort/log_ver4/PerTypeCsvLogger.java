package com.mongodb.shiptracker.sort.log_ver4;


import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Function;

/**
 * Logs objects segregated by their runtime class and writes one CSV file per class.
 * Each class has its own header schema (union of all properties for that class).
 *
 * Parent-first header ordering:
 * - When merging headers for a row, declared fields of the runtime class hierarchy
 *   (top parent -> child) are inserted first, then any remaining computed/getter-only
 *   properties. This ensures inherited attributes are present and ordered intuitively.
 */
public class PerTypeCsvLogger {

    private static final class TypeBucket {
        final LinkedHashSet<String> headers = new LinkedHashSet<>();
        final List<Map<String,String>> rows = new ArrayList<>();

        void addRow(Map<String,String> row, Class<?> runtimeClass) {
            // 1) Insert fields based on declared fields order (parent-first)
            List<String> declaredFieldNames = CsvIntrospector.getAllFieldNames(runtimeClass);
            for (String fname : declaredFieldNames) {
                if (row.containsKey(fname) && !headers.contains(fname)) {
                    headers.add(fname);
                }
            }
            // 2) Insert any remaining keys (e.g., @CsvName overrides, getter-only)
            for (String k : row.keySet()) {
                if (!headers.contains(k)) {
                    headers.add(k);
                }
            }
            rows.add(row);
        }
    }

    private final Map<String, TypeBucket> buckets = new LinkedHashMap<>();
    private final Function<Object, String> classifier;
    private final Charset charset;

    /**
     * Group by runtime simple class name -> one CSV per subclass automatically.
     */
    public static PerTypeCsvLogger defaultInstance() {
        return new PerTypeCsvLogger(
                o -> o.getClass().getSimpleName(),
                Charset.forName("UTF-8")
        );
    }

    public PerTypeCsvLogger(Function<Object,String> classifier, Charset charset) {
        this.classifier = classifier;
        this.charset = charset;
    }

    public PerTypeCsvLogger log(Object obj) {
        if (obj == null) return this;
        String key = classifier.apply(obj);
        TypeBucket bucket = buckets.computeIfAbsent(key, k -> new TypeBucket());
        Map<String,String> flat = CsvIntrospector.toFlatStringMap(obj);
        bucket.addRow(flat, obj.getClass());
        return this;
    }

    public PerTypeCsvLogger logAll(Collection<?> objects) {
        if (objects != null) {
            for (Object o : objects) log(o);
        }
        return this;
    }

    /**
     * Writes each bucket to <directory>/<bucketKey>.csv (overwriting if exists).
     */
    public void writeAll(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            Files.createDirectories(directory);
        }
        for (Map.Entry<String, TypeBucket> e : buckets.entrySet()) {
            String filename = sanitizeFilename(e.getKey()) + ".csv";
            Path target = directory.resolve(filename);
            writeBucket(e.getValue(), target);
        }
    }

    public Set<String> bucketKeys() {
        return Collections.unmodifiableSet(buckets.keySet());
    }

    public void clear() {
        buckets.clear();
    }

    private void writeBucket(TypeBucket bucket, Path path) throws IOException {
        try (BufferedWriter w = Files.newBufferedWriter(path, charset)) {
            writeBucketInternal(bucket, w);
        }
    }

    private void writeBucketInternal(TypeBucket bucket, Writer writer) throws IOException {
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

    private static String sanitizeFilename(String key) {
        return key.replaceAll("[^A-Za-z0-9._-]", "_");
    }
}