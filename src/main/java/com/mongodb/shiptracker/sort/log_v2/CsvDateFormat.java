package com.mongodb.shiptracker.sort.log_v2;

import java.lang.annotation.*;

@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface CsvDateFormat {
    /**
     * java.time DateTimeFormatter pattern (preferred for java.time types)
     * or java.text.SimpleDateFormat pattern for java.util.Date.
     */
    String value();
}
