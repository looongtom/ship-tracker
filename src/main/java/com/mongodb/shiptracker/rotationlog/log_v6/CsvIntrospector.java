package com.mongodb.shiptracker.rotationlog.log_v6;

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

import com.google.protobuf.ByteString;
import com.google.protobuf.Descriptors;
import com.google.protobuf.Message;
import com.google.protobuf.MessageOrBuilder;
import com.mongodb.shiptracker.sort.log_v5.CsvDateFormat;
import com.mongodb.shiptracker.sort.log_v5.CsvIgnore;
import com.mongodb.shiptracker.sort.log_v5.CsvName;

/**
 * Converts arbitrary objects to a flat Map<String,String> for CSV writing.
 * - Recursively flattens nested POJOs and protobuf Messages into dotted column names:
 *     e.g. person.address.city -> "address.city"
 * - Uses protobuf reflection for Message/MessageOrBuilder (so protobuf runtime getters
 *   like getAllFields(), parserForType(), descriptorForType() do not become CSV columns).
 * - Protects against cycles with identity-based visited set and a configurable maxDepth.
 *
 * Usage:
 *   Map<String,String> flat = CsvIntrospector.toFlatStringMap(obj); // default maxDepth = 2
 *   Map<String,String> flat = CsvIntrospector.toFlatStringMap(obj, 3); // custom depth
 */
public final class CsvIntrospector {

    private CsvIntrospector() {}

    // Defensive denylist for bean properties that Protobuf base types sometimes expose as getters.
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

    private static final int DEFAULT_MAX_DEPTH = 2; // 0 = only root values, 1 = root + one level, etc.

    /**
     * Default entry point (maxDepth = 2).
     */
    public static Map<String, String> toFlatStringMap(Object obj) {
        return toFlatStringMap(obj, DEFAULT_MAX_DEPTH);
    }

    /**
     * Entry point with configurable recursion depth.
     * maxDepth: maximum recursion depth for flattening nested objects (root = 0).
     *           Example: maxDepth = 1 => root fields only (no nested flattening).
     *                    maxDepth = 2 => root + one nested level flattened.
     */
    public static Map<String, String> toFlatStringMap(Object obj, int maxDepth) {
        if (obj == null) return Collections.emptyMap();
        Map<String, String> out = new LinkedHashMap<>();
        IdentityHashMap<Object, Boolean> visited = new IdentityHashMap<>();
        toFlatStringMapInternal(obj, "", out, 0, Math.max(0, maxDepth), visited);
        return out;
    }

    // ---------- core recursive flattening ----------

    private static void toFlatStringMapInternal(Object obj,
                                                String prefix,
                                                Map<String, String> out,
                                                int depth,
                                                int maxDepth,
                                                IdentityHashMap<Object, Boolean> visited) {
        if (obj == null) return;

        // Protect against cycles for complex objects
        if (isComplexObject(obj)) {
            if (visited.containsKey(obj)) {
                // Already visited; avoid infinite recursion.
                return;
            }
            visited.put(obj, Boolean.TRUE);
        }

        // Protobuf optimized path: use proto reflection, flatten nested messages up to maxDepth
        if (isProtobuf(obj)) {
            protoToFlatStringMapRecursive((MessageOrBuilder) obj, prefix, out, depth, maxDepth, visited);
            return;
        }

        // Map -> expand keys as sub-columns (prefix.key)
        if (obj instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                String key = String.valueOf(e.getKey());
                String newPrefix = joinPrefix(prefix, key);
                Object val = e.getValue();
                if (shouldRecurse(val, depth, maxDepth)) {
                    toFlatStringMapInternal(val, newPrefix, out, depth + 1, maxDepth, visited);
                } else {
                    out.put(newPrefix, formatValue(val, null, null));
                }
            }
            return;
        }

        // Collection/array: join values
        if (obj.getClass().isArray() || obj instanceof Collection<?>) {
            out.put(prefix.isEmpty() ? "value" : prefix, formatValue(obj, null, null));
            return;
        }

        // Primitive / simple types -> single value
        if (isSimpleValueType(obj)) {
            out.put(prefix.isEmpty() ? "value" : prefix, formatValue(obj, null, null));
            return;
        }

        // POJO path: use bean introspection + fields fallback; flatten nested properties as requested
        Class<?> cls = obj.getClass();
        try {
            for (PropertyDescriptor pd : Introspector.getBeanInfo(cls, Object.class).getPropertyDescriptors()) {
                Method read = pd.getReadMethod();
                if (read == null) continue;
                String propName = pd.getName();
                if (EXCLUDED_BEAN_PROPERTY_NAMES.contains(propName)) continue;
                Field field = findField(cls, propName);
                if (isIgnored(read) || isIgnored(field)) continue;

                String csvName = resolveName(propName, read, field);
                String newPrefix = joinPrefix(prefix, csvName);
                Object value;
                try {
                    value = read.invoke(obj);
                } catch (ReflectiveOperationException e) {
                    continue;
                }

                if (shouldRecurse(value, depth, maxDepth)) {
                    toFlatStringMapInternal(value, newPrefix, out, depth + 1, maxDepth, visited);
                } else {
                    out.put(newPrefix, formatValue(value, resolveDateFormat(read, field), read));
                }
            }
        } catch (IntrospectionException e) {
            // fallback to fields only
            readAllFields(cls, obj, prefix, out, depth, maxDepth, visited);
            return;
        }

        // Include fields without getters
        includeUngottenFields(cls, obj, prefix, out, depth, maxDepth, visited);
    }

    // ---------- protobuf flattening ----------

    private static boolean isProtobuf(Object o) {
        return o instanceof MessageOrBuilder;
    }

    private static void protoToFlatStringMapRecursive(MessageOrBuilder mob,
                                                      String prefix,
                                                      Map<String, String> out,
                                                      int depth,
                                                      int maxDepth,
                                                      IdentityHashMap<Object, Boolean> visited) {
        Map<Descriptors.FieldDescriptor, Object> fields = mob.getAllFields();
        for (Map.Entry<Descriptors.FieldDescriptor, Object> e : fields.entrySet()) {
            Descriptors.FieldDescriptor fd = e.getKey();
            Object raw = e.getValue();
            String name = fd.getName(); // proto name (snake_case)

            String newPrefix = joinPrefix(prefix, name);

            if (fd.isRepeated()) {
                // For repeated fields, join scalar values; for repeated messages, join flattened subrecords
                if (fd.getJavaType() == Descriptors.FieldDescriptor.JavaType.MESSAGE) {
                    @SuppressWarnings("unchecked")
                    List<Message> list = (List<Message>) raw;
                    List<String> joined = new ArrayList<>(list.size());
                    for (Message m : list) {
                        if (shouldRecurse(m, depth, maxDepth)) {
                            // flatten this message into a compact key=value;... string for each element
                            Map<String, String> tmp = new LinkedHashMap<>();
                            protoToFlatStringMapRecursive(m, "", tmp, depth + 1, maxDepth, visited);
                            joined.add(flatMapToInlineString(tmp));
                        } else {
                            joined.add(m.toString().replace("\n", " ").trim());
                        }
                    }
                    out.put(newPrefix, String.join(";", joined));
                } else {
                    // repeated scalar -> join
                    @SuppressWarnings("unchecked")
                    List<?> list = (List<?>) raw;
                    List<String> parts = new ArrayList<>(list.size());
                    for (Object item : list) parts.add(String.valueOf(item));
                    out.put(newPrefix, String.join(";", parts));
                }
            } else {
                // singular field
                if (fd.getJavaType() == Descriptors.FieldDescriptor.JavaType.MESSAGE) {
                    Object val = raw;
                    if (val instanceof Message m) {
                        if (shouldRecurse(m, depth, maxDepth)) {
                            // flatten nested proto message into dotted columns: parent.childField
                            protoToFlatStringMapRecursive(m, newPrefix, out, depth + 1, maxDepth, visited);
                        } else {
                            out.put(newPrefix, m.toString().replace("\n", " ").trim());
                        }
                    } else {
                        out.put(newPrefix, String.valueOf(val));
                    }
                } else {
                    // scalar types, enum, bytes
                    out.put(newPrefix, formatProtobufScalarOrMessage(raw, fd));
                }
            }
        }
    }

    private static String flatMapToInlineString(Map<String, String> map) {
        // key1=val1|key2=val2 (avoid commas so it doesn't break CSV easily)
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, String> e : map.entrySet()) {
            if (!first) sb.append("|");
            sb.append(e.getKey()).append("=").append(e.getValue());
            first = false;
        }
        return sb.toString();
    }

    private static String formatProtobufScalarOrMessage(Object value, Descriptors.FieldDescriptor fd) {
        if (value == null) return "";
        switch (fd.getJavaType()) {
            case STRING:
                return (String) value;
            case INT:
            case LONG:
            case FLOAT:
            case DOUBLE:
            case BOOLEAN:
                return String.valueOf(value);
            case BYTE_STRING:
                return base64((ByteString) value);
            case ENUM:
                return ((Descriptors.EnumValueDescriptor) value).getName();
            case MESSAGE:
                if (value instanceof Message m) return m.toString().replace("\n", " ").trim();
                return String.valueOf(value);
            default:
                return String.valueOf(value);
        }
    }

    private static String base64(ByteString bs) {
        if (bs == null) return "";
        return Base64.getEncoder().encodeToString(bs.toByteArray());
    }

    // ---------- POJO helpers (field + bean reading) ----------

    private static void includeUngottenFields(Class<?> cls,
                                              Object obj,
                                              String prefix,
                                              Map<String, String> out,
                                              int depth,
                                              int maxDepth,
                                              IdentityHashMap<Object, Boolean> visited) {
        for (Field f : getAllFields(cls)) {
            String name = f.getName();
            String csvName = resolveName(name, null, f);
            String newPrefix = joinPrefix(prefix, csvName);
            if (out.containsKey(newPrefix)) continue; // already via getter/renamed
            if (isIgnored(f)) continue;
            try {
                f.setAccessible(true);
                Object value = f.get(obj);
                if (shouldRecurse(value, depth, maxDepth)) {
                    toFlatStringMapInternal(value, newPrefix, out, depth + 1, maxDepth, visited);
                } else {
                    out.put(newPrefix, formatValue(value, resolveDateFormat(null, f), null));
                }
            } catch (IllegalAccessException ignored) {}
        }
    }

    private static void readAllFields(Class<?> cls,
                                      Object obj,
                                      String prefix,
                                      Map<String, String> out,
                                      int depth,
                                      int maxDepth,
                                      IdentityHashMap<Object, Boolean> visited) {
        for (Field f : getAllFields(cls)) {
            if (isIgnored(f)) continue;
            String csvName = resolveName(f.getName(), null, f);
            String newPrefix = joinPrefix(prefix, csvName);
            try {
                f.setAccessible(true);
                Object value = f.get(obj);
                if (shouldRecurse(value, depth, maxDepth)) {
                    toFlatStringMapInternal(value, newPrefix, out, depth + 1, maxDepth, visited);
                } else {
                    out.put(newPrefix, formatValue(value, resolveDateFormat(null, f), null));
                }
            } catch (IllegalAccessException ignored) {}
        }
    }

    private static Field findField(Class<?> cls, String name) {
        for (Field f : getAllFields(cls)) {
            if (f.getName().equals(name)) return f;
        }
        return null;
    }

    private static List<Field> getAllFields(Class<?> cls) {
        List<Field> fields = new ArrayList<>();
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            fields.addAll(Arrays.asList(cur.getDeclaredFields()));
            cur = cur.getSuperclass();
        }
        return fields;
    }

    // ---------- utilities ----------

    private static boolean shouldRecurse(Object value, int depth, int maxDepth) {
        if (value == null) return false;
        if (depth >= maxDepth) return false;
        return isComplexObject(value);
    }

    private static boolean isComplexObject(Object o) {
        if (o == null) return false;
        Class<?> c = o.getClass();
        // treat arrays and collections as non-recursive complex types (we join them)
        if (c.isArray() || Collection.class.isAssignableFrom(c) || Map.class.isAssignableFrom(c)) {
            return false;
        }
        // simple types not eligible for recursion
        if (isSimpleValueType(o)) return false;
        // protobuf messages are recursible
        if (isProtobuf(o)) return true;
        // otherwise any other custom POJO is complex
        return true;
    }

    private static boolean isSimpleValueType(Object o) {
        if (o == null) return true;
        Class<?> cls = o.getClass();
        return cls.isPrimitive()
                || CharSequence.class.isAssignableFrom(cls)
                || Number.class.isAssignableFrom(cls)
                || Boolean.class.isAssignableFrom(cls)
                || Date.class.isAssignableFrom(cls)
                || java.time.temporal.Temporal.class.isAssignableFrom(cls)
                || cls.isEnum()
                || BigDecimal.class.isAssignableFrom(cls)
                || ByteString.class.isAssignableFrom(cls);
    }

    private static String joinPrefix(String prefix, String name) {
        if (prefix == null || prefix.isEmpty()) return name;
        return prefix + "." + name;
    }

    // ---------- annotations / formatting (unchanged behavior) ----------

    private static boolean isIgnored(Method m) {
        return m != null && (m.isAnnotationPresent(com.mongodb.shiptracker.sort.log_v5.CsvIgnore.class));
    }

    private static boolean isIgnored(Field f) {
        return f != null && f.isAnnotationPresent(CsvIgnore.class);
    }

    private static String resolveName(String defaultName, Method m, Field f) {
        if (m != null && m.isAnnotationPresent(com.mongodb.shiptracker.sort.log_v5.CsvName.class)) {
            return m.getAnnotation(com.mongodb.shiptracker.sort.log_v5.CsvName.class).value();
        }
        if (f != null && f.isAnnotationPresent(com.mongodb.shiptracker.sort.log_v5.CsvName.class)) {
            return f.getAnnotation(CsvName.class).value();
        }
        return defaultName;
    }

    private static com.mongodb.shiptracker.sort.log_v5.CsvDateFormat resolveDateFormat(Method m, Field f) {
        if (m != null && m.isAnnotationPresent(com.mongodb.shiptracker.sort.log_v5.CsvDateFormat.class)) {
            return m.getAnnotation(com.mongodb.shiptracker.sort.log_v5.CsvDateFormat.class);
        }
        if (f != null && f.isAnnotationPresent(com.mongodb.shiptracker.sort.log_v5.CsvDateFormat.class)) {
            return f.getAnnotation(com.mongodb.shiptracker.sort.log_v5.CsvDateFormat.class);
        }
        return null;
    }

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

        // ByteString
        if (value instanceof ByteString bs) {
            return base64(bs);
        }

        // Fallback -> toString()
        return String.valueOf(value);
    }
}