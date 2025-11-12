package com.mongodb.shiptracker.sort.log_v3;

import com.google.protobuf.ByteString;
import com.google.protobuf.Descriptors;
import com.google.protobuf.Message;
import com.google.protobuf.MessageOrBuilder;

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

/**
 * Converts arbitrary objects to a flat Map<String,String> for CSV writing.
 * Prefers bean getters or, if the object is a Protocol Buffers message,
 * reads declared proto fields via getAllFields() to avoid bogus "allFields",
 * "parserForType", "descriptorForType", etc. from JavaBeans introspection.
 */
public final class CsvIntrospector {

    private CsvIntrospector() {}

    // Defensive denylist for bean properties that Protobuf base types expose as getters.
    // This is a secondary guard; genuine Protobuf objects are handled by proto code path.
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

    public static Map<String, String> toFlatStringMap(Object obj) {
        if (obj == null) return Collections.emptyMap();

        // Protocol Buffers optimized path: use proto reflection, not JavaBeans.
        if (isProtobuf(obj)) {
            return protoToFlatStringMap((MessageOrBuilder) obj);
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

        // Also include fields without getters (e.g., public fields)
        includeUngottenFields(cls, obj, out);

        return out;
    }

    // ---------- Protobuf handling ----------

    private static boolean isProtobuf(Object o) {
        return o instanceof MessageOrBuilder;
    }

    /**
     * Convert a protobuf message/builder to a flat map where keys are field names
     * from the .proto (snake_case via FieldDescriptor#getName()).
     */
    private static Map<String, String> protoToFlatStringMap(MessageOrBuilder mob) {
        Map<String, String> out = new LinkedHashMap<>();

        // Only fields that are actually set appear in getAllFields().
        Map<Descriptors.FieldDescriptor, Object> fields = mob.getAllFields();
        for (Map.Entry<Descriptors.FieldDescriptor, Object> e : fields.entrySet()) {
            Descriptors.FieldDescriptor fd = e.getKey();
            Object raw = e.getValue();

            // Prefer proto field name (snake_case). Alternative: fd.getJsonName() (camelCase)
            String name = fd.getName();

            if (fd.isRepeated()) {
                // Repeated fields come as List<?>
                List<?> list = (List<?>) raw;
                List<String> parts = new ArrayList<>(list.size());
                for (Object item : list) {
                    parts.add(formatProtobufScalarOrMessage(item, fd));
                }
                out.put(name, String.join(";", parts));
            } else {
                out.put(name, formatProtobufScalarOrMessage(raw, fd));
            }
        }

        // Unknown fields are intentionally omitted from headers/data.

        return out;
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
                // value is EnumValueDescriptor
                return ((Descriptors.EnumValueDescriptor) value).getName();
            case MESSAGE:
                // Keep dependency-light: use toString() for nested messages.
                // If you prefer JSON, wire in protobuf-java-util's JsonFormat here.
                if (value instanceof Message m) {
                    return m.toString().replace("\n", " ").trim();
                }
                return String.valueOf(value);
            default:
                return String.valueOf(value);
        }
    }

    private static String base64(ByteString bs) {
        if (bs == null) return "";
        return Base64.getEncoder().encodeToString(bs.toByteArray());
    }

    // ---------- POJO handling (unchanged from earlier, with minor guards) ----------

    private static void includeUngottenFields(Class<?> cls, Object obj, Map<String, String> out) {
        for (Field f : getAllFields(cls)) {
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
        for (Field f : getAllFields(cls)) {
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