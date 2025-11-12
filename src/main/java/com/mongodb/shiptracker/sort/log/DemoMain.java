package com.mongodb.shiptracker.sort.log;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * Demonstrates logging different objects with different attributes into one CSV.
 */
public class DemoMain {

    public static void main(String[] args) throws Exception {
        List<Object> pile = new ArrayList<>();

        // Example 1: A User with email and roles
        User u = new User();
        u.setId(101);
        u.setEmail("alice@example.com");
        u.setRegisteredAt(Instant.parse("2025-01-01T12:34:56Z"));
        u.setRoles(List.of("admin", "billing"));
        pile.add(u);

        // Example 2: An Order with different fields
        Order o = new Order();
        o.orderId = UUID.randomUUID().toString();
        o.userId = 101;
        o.totalCents = 2599;
        o.placedDate = LocalDate.of(2025, 11, 12);
        o.internalNote = "Should be ignored";
        pile.add(o);

        // Example 3: A Map (ad-hoc record)
        Map<String, Object> audit = new LinkedHashMap<>();
        audit.put("event", "LOGIN");
        audit.put("userId", 101);
        audit.put("success", true);
        audit.put("ip", "203.0.113.7");
        pile.add(audit);

        // Log all and write CSV
        CsvLogger logger = new CsvLogger();
        logger.logAll(pile);

        Path out = Path.of("out.csv");
        logger.writeTo(out);
        System.out.println("Wrote CSV: " + out.toAbsolutePath());
    }

    // Example POJO 1: User
    public static class User {
        private int id;

        private String email;

        private Instant registeredAt;

        private List<String> roles;

        // Bean getters/setters preferred by the introspector
        public int getId() { return id; }
        public void setId(int id) { this.id = id; }

        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }

        public Instant getRegisteredAt() { return registeredAt; }
        public void setRegisteredAt(Instant registeredAt) { this.registeredAt = registeredAt; }

        public List<String> getRoles() { return roles; }
        public void setRoles(List<String> roles) { this.roles = roles; }
    }

    // Example POJO 2: Order (mixed fields; some public)
    public static class Order {
        public String orderId;
        public int userId;
        public int totalCents;

        public LocalDate placedDate;

        @CsvIgnore
        public String internalNote;
    }
}