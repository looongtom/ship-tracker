package com.mongodb.shiptracker.sort.log_v5;

import com.mongodb.shiptracker.sort.log_v2.CsvDateFormat;
import com.mongodb.shiptracker.sort.log_v2.CsvIgnore;
import com.mongodb.shiptracker.sort.log_v2.CsvName;
import com.mongodb.shiptracker.sort.log_v3.PerTypeCsvLogger;
import com.mongodb.shiptracker.sort.log_ver4.DemoMainTest;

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

        Student s = new Student();
        Person p = new Person();
        p.setId(1);
        p.setFirstName("Alice");
        p.setLastName("Anderson");
        p.setCreatedAt(Instant.parse("2025-01-01T08:00:00Z"));
        s.setStudentId("S-1001");
        s.setGrade("A");
        s.setPerson(p);

        Staff t = new Staff();
        t.setId(2);
        t.setFirstName("Bob");
        t.setLastName("Baker");
        t.setCreatedAt(Instant.parse("2025-02-02T09:30:00Z"));
        t.setStaffId("T-2002");
        t.setDepartment("engineering");


        // Audit Map (will produce its own CSV "LinkedHashMap.csv" by default)
        Map<String,Object> audit = new LinkedHashMap<>();
        audit.put("event","LOGIN");
        audit.put("userId",1);
        audit.put("success",true);

        logger.log(s)
                .log(t);

        Path exportDir = Path.of("src/main/java/com/mongodb/shiptracker/sort/log_v5/export");
        logger.writeAll(exportDir);

        System.out.println("CSV files written to: " + exportDir.toAbsolutePath());
        System.out.println("Generated buckets: " + logger.bucketKeys());
        // Expected: User.csv, Order.csv, LinkedHashMap.csv
    }

    public static class User {
        private int id;

        @CsvName("user_email")
        private String email;

        @CsvDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX")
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

    // Superclass
    public static class Person {
        private int id;
        private String firstName;
        private String lastName;

        @com.mongodb.shiptracker.sort.log_ver4.CsvDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX")
        private Instant createdAt;

        public int getId() { return id; }
        public void setId(int id) { this.id = id; }

        public String getFirstName() { return firstName; }
        public void setFirstName(String firstName) { this.firstName = firstName; }

        public String getLastName() { return lastName; }
        public void setLastName(String lastName) { this.lastName = lastName; }

        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    }

    // Subclass 1
    public static class Student {
        private String studentId;
        private String grade;
        private  Person person;

        public Person getPerson() {
            return person;
        }

        public void setPerson(Person person) {
            this.person = person;
        }

        public String getStudentId() { return studentId; }
        public void setStudentId(String studentId) { this.studentId = studentId; }

        public String getGrade() { return grade; }
        public void setGrade(String grade) { this.grade = grade; }
    }

    // Subclass 2
    public static class Staff extends Person {
        private String staffId;

        @com.mongodb.shiptracker.sort.log_ver4.CsvName("dept")
        private String department;

        public String getStaffId() { return staffId; }
        public void setStaffId(String staffId) { this.staffId = staffId; }

        public String getDepartment() { return department; }
        public void setDepartment(String department) { this.department = department; }
    }
}