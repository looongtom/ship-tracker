package com.mongodb.shiptracker.sort.log;

import java.lang.annotation.*;

@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface CsvDateFormat {
    /**
     * java.time DateTimeFormatter pattern (preferred for java.time types)
     * or java.text.SimpleDateFormat pattern for java.util.Date.
     * Examples:
     * - "yyyy-MM-dd'T'HH:mm:ssXXX"
     * - "yyyy-MM-dd"
     */
    String value();
}