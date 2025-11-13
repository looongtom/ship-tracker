package com.mongodb.shiptracker.sort.log_ver4;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface CsvDateFormat {
    /**
     * java.time DateTimeFormatter pattern (preferred for java.time types)
     * or java.text.SimpleDateFormat pattern for java.util.Date.
     */
    String value();
}