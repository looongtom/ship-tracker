package com.mongodb.shiptracker.sort.log;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Accumulates heterogenous objects, builds a schema (union of all properties),
 * and writes a CSV with consistent headers.
 */
public class CsvLogger {

    private final List<Map<String, String>> rows = new ArrayList<>();
    private final LinkedHashSet<String> headers = new LinkedHashSet<>();
    private final Charset charset;

    public CsvLogger() {
        this(Charset.forName("UTF-8"));
    }

    public CsvLogger(Charset charset) {
        this.charset = charset;
    }

    /**
     * Log one object (any type).
     */
    public CsvLogger log(Object obj) {
        if (obj == null) return this;
        Map<String, String> map = CsvIntrospector.toFlatStringMap(obj);
        headers.addAll(map.keySet());
        rows.add(map);
        return this;
    }

    /**
     * Log many objects.
     */
    public CsvLogger logAll(Collection<?> objects) {
        if (objects == null) return this;
        for (Object o : objects) log(o);
        return this;
    }

    /**
     * Writes all accumulated rows to the target CSV file (overwrites).
     * This computes the union of all keys as columns.
     */
    public void writeTo(Path outputCsv) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(outputCsv, charset)) {
            writeAll(writer);
        }
    }

    /**
     * Writes to an arbitrary Writer (e.g., HTTP response, S3 stream, etc.).
     */
    public void writeTo(Writer writer) throws IOException {
        try (writer) {
            writeAll(writer);
        }
    }

    /**
     * Clears accumulated rows and schema.
     */
    public void clear() {
        rows.clear();
        headers.clear();
    }

    private void writeAll(Writer writer) throws IOException {
        List<String> headerList = new ArrayList<>(headers);
        // Header
        writer.write(toCsvLine(headerList));
        writer.write("\n");

        // Rows
        for (Map<String, String> row : rows) {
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

    /**
     * Escapes and joins values into a CSV line.
     * RFC4180-like: quote fields that contain comma, quote or newline; double embedded quotes.
     */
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