package com.mongodb.shiptracker.sort.log_v3;

import com.mongodb.shiptracker.sort.log_v2.CsvDateFormat;
import com.mongodb.shiptracker.sort.log_v2.CsvIgnore;
import com.mongodb.shiptracker.sort.log_v2.CsvName;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Demonstrates logging different classes into separate CSV files.
 */
public class DemoPerTypeMain {

    public static void main(String[] args) throws Exception {
        PerTypeCsvLogger logger = PerTypeCsvLogger.defaultInstance();

        // User objects
        User u1 = new User();
        u1.setId(1);
        u1.setEmail("alice@example.com");
        u1.setRegisteredAt(Instant.parse("2025-01-01T12:00:00Z"));
        u1.setRoles(List.of("admin"));

        User u2 = new User();
        u2.setId(2);
        u2.setEmail("bob@example.com");
        u2.setRegisteredAt(Instant.parse("2025-02-02T13:30:00Z"));
        u2.setRoles(List.of("billing","report"));

        // Order objects
        Order o1 = new Order();
        o1.orderId = UUID.randomUUID().toString();
        o1.userId = 1;
        o1.totalCents = 1500;
        o1.placedDate = LocalDate.of(2025, 11, 12);

        Order o2 = new Order();
        o2.orderId = UUID.randomUUID().toString();
        o2.userId = 2;
        o2.totalCents = 2999;
        o2.placedDate = LocalDate.of(2025, 11, 13);
        o2.internalNote = "Should be ignored";

        // Audit Map (will produce its own CSV "LinkedHashMap.csv" by default)
        Map<String,Object> audit = new LinkedHashMap<>();
        audit.put("event","LOGIN");
        audit.put("userId",1);
        audit.put("success",true);

        logger.log(u1)
                .log(u2)
                .log(o1)
                .log(o2)
                .log(audit);

        Path exportDir = Path.of("src/main/java/com/mongodb/shiptracker/sort/log_v2/export");
        logger.writeAll(exportDir);

        System.out.println("CSV files written to: " + exportDir.toAbsolutePath());
        System.out.println("Generated buckets: " + logger.bucketKeys());
        // Expected: User.csv, Order.csv, LinkedHashMap.csv
    }

    public static class User {
        private int id;

        @CsvName("user_email")
        private String email;

        @com.mongodb.shiptracker.sort.log_v2.CsvDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX")
        private Instant registeredAt;

        private List<String> roles;

        public int getId() { return id; }
        public void setId(int id) { this.id = id; }

        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }

        public Instant getRegisteredAt() { return registeredAt; }
        public void setRegisteredAt(Instant registeredAt) { this.registeredAt = registeredAt; }

        public List<String> getRoles() { return roles; }
        public void setRoles(List<String> roles) { this.roles = roles; }
    }

    public static class Order {
        public String orderId;
        public int userId;
        public int totalCents;

        @CsvDateFormat("yyyy-MM-dd")
        public LocalDate placedDate;

        @CsvIgnore
        public String internalNote;
    }
}