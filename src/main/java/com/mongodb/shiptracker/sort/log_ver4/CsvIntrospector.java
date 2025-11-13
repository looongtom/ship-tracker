package com.mongodb.shiptracker.sort.log_ver4;

import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.Base64;

/**
 * Converts arbitrary objects to a flat Map<String,String> for CSV writing.
 *
 * Features:
 * - Inheritance-aware ordering: when we later build headers, we can list fields
 *   parent-first using getAllFieldNames(Class<?>).
 * - Protobuf-friendly: If the object is a protobuf MessageOrBuilder (detected via
 *   reflection), we read .getAllFields() and use the proto field names; this avoids
 *   bogus JavaBeans properties like "allFields" or "parserForType".
 * - Bean getters preferred; falls back to declared fields (including private) if needed.
 */
public final class CsvIntrospector {

    private CsvIntrospector() {}

    // Defensive denylist for bean properties that some libraries add via getters.
    private static final Set<String> EXCLUDED_BEAN_PROPERTY_NAMES = Set.of(
            "allFields",
            "parserForType",
            "descriptorForType",
            "defaultInstanceForType",
            "unknownFields",
            "serializedSize",
            "initializationErrorString",
            "memoizedIsInitialized",
            "memoizedSize",
            "memoizedHashCode"
    );

    // Optional Protobuf support via reflection (no compile-time dependency required)
    private static final Class<?> CLS_PROTO_MESSAGE_OR_BUILDER = loadClass("com.google.protobuf.MessageOrBuilder");
    private static final Class<?> CLS_PROTO_BYTE_STRING = loadClass("com.google.protobuf.ByteString");

    private static Class<?> loadClass(String fqcn) {
        try { return Class.forName(fqcn); } catch (Throwable t) { return null; }
    }

    public static Map<String, String> toFlatStringMap(Object obj) {
        if (obj == null) return Collections.emptyMap();

        // Protocol Buffers optimized path: use proto reflection, not JavaBeans.
        if (isProtobuf(obj)) {
            Map<String,String> map = protoToFlatStringMap(obj);
            if (map != null) return map; // if reflection failed, fall through to POJO path
        }

        // Map objects: pass keys/values as-is
        if (obj instanceof Map<?, ?> map) {
            Map<String, String> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                String key = String.valueOf(e.getKey());
                out.put(key, formatValue(e.getValue(), null, null));
            }
            return out;
        }

        // Regular POJO path: JavaBeans + field fallback.
        Class<?> cls = obj.getClass();
        Map<String, String> out = new LinkedHashMap<>();

        try {
            for (PropertyDescriptor pd : Introspector.getBeanInfo(cls, Object.class).getPropertyDescriptors()) {
                Method read = pd.getReadMethod();
                if (read == null) continue;

                String propName = pd.getName();
                if (EXCLUDED_BEAN_PROPERTY_NAMES.contains(propName)) continue;

                Field field = findField(cls, propName);

                // @CsvIgnore on getter or field
                if (isIgnored(read) || isIgnored(field)) continue;

                String csvName = resolveName(propName, read, field);
                CsvDateFormat fmtAnn = resolveDateFormat(read, field);

                Object value;
                try {
                    value = read.invoke(obj);
                } catch (ReflectiveOperationException e) {
                    continue; // unreadable property
                }

                out.put(csvName, formatValue(value, fmtAnn, read));
            }
        } catch (IntrospectionException e) {
            // Fallback to fields only if bean info fails
            readAllFields(cls, obj, out);
            return out;
        }

        // Also include fields without getters (e.g., public or private fields)
        includeUngottenFields(cls, obj, out);

        return out;
    }

    // ---------- Protobuf handling via reflection ----------

    private static boolean isProtobuf(Object o) {
        return CLS_PROTO_MESSAGE_OR_BUILDER != null && CLS_PROTO_MESSAGE_OR_BUILDER.isInstance(o);
    }

    /**
     * Convert a protobuf message/builder to a flat map using reflection to avoid compile-time deps.
     * Only set fields appear in getAllFields(); keys are proto field names (snake_case).
     */
    @SuppressWarnings("unchecked")
    private static Map<String, String> protoToFlatStringMap(Object mob) {
        try {
            Method getAllFields = mob.getClass().getMethod("getAllFields");
            Object mapObj = getAllFields.invoke(mob);
            if (!(mapObj instanceof Map<?, ?> fields)) return null;

            Map<String, String> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) mapObj).entrySet()) {
                Object fd = entry.getKey();
                Object raw = entry.getValue();

                String name = String.valueOf(fd.getClass().getMethod("getName").invoke(fd));
                boolean isRepeated = (boolean) fd.getClass().getMethod("isRepeated").invoke(fd);

                if (isRepeated && raw instanceof List<?> list) {
                    List<String> parts = new ArrayList<>(list.size());
                    for (Object item : list) {
                        parts.add(formatProtobufValue(item));
                    }
                    out.put(name, String.join(";", parts));
                } else {
                    out.put(name, formatProtobufValue(raw));
                }
            }
            return out;
        } catch (Throwable t) {
            // If anything fails, return null to let POJO path handle it (may create extra props)
            return null;
        }
    }

    private static String formatProtobufValue(Object value) {
        if (value == null) return "";
        // ByteString -> base64
        if (CLS_PROTO_BYTE_STRING != null && CLS_PROTO_BYTE_STRING.isInstance(value)) {
            try {
                byte[] bytes = (byte[]) value.getClass().getMethod("toByteArray").invoke(value);
                return Base64.getEncoder().encodeToString(bytes);
            } catch (Throwable ignore) {
                return value.toString();
            }
        }
        // Nested messages/builders -> inline one-line string
        if (isProtobuf(value)) {
            String s = String.valueOf(value);
            return s.replace("\n", " ").trim();
        }
        // Enums, numbers, strings, booleans -> toString is fine
        return String.valueOf(value);
    }

    // ---------- POJO handling (with inheritance support) ----------

    private static void includeUngottenFields(Class<?> cls, Object obj, Map<String, String> out) {
        for (Field f : getAllFieldsParentFirst(cls)) {
            String name = f.getName();
            if (out.containsKey(name)) continue; // already via getter (or renamed)
            if (isIgnored(f)) continue;

            String csvName = resolveName(name, null, f);
            CsvDateFormat fmtAnn = resolveDateFormat(null, f);

            try {
                f.setAccessible(true);
                Object value = f.get(obj);
                out.put(csvName, formatValue(value, fmtAnn, null));
            } catch (IllegalAccessException ignored) {}
        }
    }

    private static void readAllFields(Class<?> cls, Object obj, Map<String, String> out) {
        for (Field f : getAllFieldsParentFirst(cls)) {
            if (isIgnored(f)) continue;
            String csvName = resolveName(f.getName(), null, f);
            CsvDateFormat fmtAnn = resolveDateFormat(null, f);
            try {
                f.setAccessible(true);
                Object value = f.get(obj);
                out.put(csvName, formatValue(value, fmtAnn, null));
            } catch (IllegalAccessException ignored) {}
        }
    }

    private static Field findField(Class<?> cls, String name) {
        for (Field f : getAllFieldsParentFirst(cls)) {
            if (f.getName().equals(name)) return f;
        }
        return null;
    }

    /**
     - PUBLIC helper: returns declared field names for cls and its superclasses,
     - ordered from top-most ancestor down to cls (parent-first).
     */
    public static List<String> getAllFieldNames(Class<?> cls) {
        List<String> names = new ArrayList<>();
        for (Field f : getAllFieldsParentFirst(cls)) {
            names.add(f.getName());
        }
        return names;
    }

    /**
     * Internal helper: return declared Field objects ordered parent-first.
     */
    private static List<Field> getAllFieldsParentFirst(Class<?> cls) {
        List<Field> fields = new ArrayList<>();
        // Build chain to root (excluding Object)
        List<Class<?>> chain = new ArrayList<>();
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            chain.add(cur);
            cur = cur.getSuperclass();
        }
        // Iterate from root-most to child to add declared fields in parent-first order
        for (int i = chain.size() - 1; i >= 0; i--) {
            Class<?> c = chain.get(i);
            Field[] declared = c.getDeclaredFields();
            for (Field f : declared) {
                fields.add(f);
            }
        }
        return fields;
    }

    private static boolean isIgnored(Method m) {
        return m != null && (m.isAnnotationPresent(CsvIgnore.class));
    }

    private static boolean isIgnored(Field f) {
        return f != null && f.isAnnotationPresent(CsvIgnore.class);
    }

    private static String resolveName(String defaultName, Method m, Field f) {
        if (m != null && m.isAnnotationPresent(CsvName.class)) {
            return m.getAnnotation(CsvName.class).value();
        }
        if (f != null && f.isAnnotationPresent(CsvName.class)) {
            return f.getAnnotation(CsvName.class).value();
        }
        return defaultName;
    }

    private static CsvDateFormat resolveDateFormat(Method m, Field f) {
        if (m != null && m.isAnnotationPresent(CsvDateFormat.class)) {
            return m.getAnnotation(CsvDateFormat.class);
        }
        if (f != null && f.isAnnotationPresent(CsvDateFormat.class)) {
            return f.getAnnotation(CsvDateFormat.class);
        }
        return null;
    }

    /**
     * Formats non-protobuf values for CSV.
     */
    private static String formatValue(Object value, CsvDateFormat fmtAnn, Method source) {
        if (value == null) return "";
        if (value instanceof String s) return s;
        if (value instanceof Number n) {
            if (n instanceof BigDecimal bd) return bd.toPlainString();
            return String.valueOf(n);
        }
        if (value instanceof Boolean b) return b.toString();
        if (value instanceof Enum<?> e) return e.name();

        // java.time
        if (value instanceof Instant i) {
            return (fmtAnn != null)
                    ? DateTimeFormatter.ofPattern(fmtAnn.value()).withZone(ZoneOffset.UTC).format(i)
                    : DateTimeFormatter.ISO_INSTANT.format(i);
        }
        if (value instanceof LocalDateTime ldt) {
            return (fmtAnn != null)
                    ? DateTimeFormatter.ofPattern(fmtAnn.value()).format(ldt)
                    : ldt.toString();
        }
        if (value instanceof LocalDate ld) {
            return (fmtAnn != null)
                    ? DateTimeFormatter.ofPattern(fmtAnn.value()).format(ld)
                    : ld.toString();
        }
        if (value instanceof ZonedDateTime zdt) {
            return (fmtAnn != null)
                    ? DateTimeFormatter.ofPattern(fmtAnn.value()).format(zdt)
                    : zdt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        }

        // legacy java.util.Date
        if (value instanceof Date d) {
            if (fmtAnn != null) {
                return new SimpleDateFormat(fmtAnn.value()).format(d);
            }
            return DateTimeFormatter.ISO_INSTANT.format(d.toInstant());
        }

        // Arrays and Collections -> semicolon-separated values
        if (value.getClass().isArray()) {
            int len = Array.getLength(value);
            List<String> parts = new ArrayList<>(len);
            for (int i = 0; i < len; i++) {
                Object el = Array.get(value, i);
                parts.add(String.valueOf(el));
            }
            return String.join(";", parts);
        }
        if (value instanceof Collection<?> col) {
            List<String> parts = new ArrayList<>(col.size());
            for (Object el : col) parts.add(String.valueOf(el));
            return String.join(";", parts);
        }

        // Maps -> key=value;key2=value2
        if (value instanceof Map<?, ?> map) {
            List<String> parts = new ArrayList<>(map.size());
            for (Map.Entry<?, ?> e : map.entrySet()) {
                parts.add(e.getKey() + "=" + String.valueOf(e.getValue()));
            }
            return String.join(";", parts);
        }

        // Fallback
        return String.valueOf(value);
    }
}