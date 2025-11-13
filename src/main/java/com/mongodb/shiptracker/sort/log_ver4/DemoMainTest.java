package com.mongodb.shiptracker.sort.log_ver4;

import com.google.protobuf.Int32Value;
import com.google.protobuf.StringValue;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Demo / test main for the CSV logging utilities.
 *
 * What this demonstrates:
 * - PerTypeCsvLogger.superclassGrouping(): objects of a subclass (Employee)
 *   are grouped into the parent (Person) CSV. The header will list parent
 *   (Person) declared fields first, then subclass (Employee) fields that
 *   were seen in rows.
 * - Protobuf handling: logging protobuf well-known wrapper messages (Int32Value,
 *   StringValue) will use the protobuf reflection path (no bogus headers like
 *   "allFields" or "parserForType" will appear).
 * - Map logging (ad-hoc records) also goes into its own bucket.
 *
 * Before running:
 * - Ensure the project includes the protobuf-java dependency (proto well-known types).
 * - Ensure CsvAnnotations, CsvIntrospector and PerTypeCsvLogger from the earlier
 *   implementation are on the classpath (same package com.example.csv).
 *
 * Run:
 *   java -cp yourclasspath com.example.csv.DemoTestMain
 *
 * After running you'll find CSV files under ./test-export (e.g., Person.csv, Int32Value.csv).
 */
public class DemoMainTest {


    public static void main(String[] args) throws Exception {
        PerTypeCsvLogger logger = PerTypeCsvLogger.defaultInstance();

        // Create subclass instances
        Student s = new Student();
        s.setId(1);
        s.setFirstName("Alice");
        s.setLastName("Anderson");
        s.setCreatedAt(Instant.parse("2025-01-01T08:00:00Z"));
        s.setStudentId("S-1001");
        s.setGrade("A");

        Staff t = new Staff();
        t.setId(2);
        t.setFirstName("Bob");
        t.setLastName("Baker");
        t.setCreatedAt(Instant.parse("2025-02-02T09:30:00Z"));
        t.setStaffId("T-2002");
        t.setDepartment("engineering");

        // Log both; they will be written to Student.csv and Staff.csv respectively
        logger.log(s).log(t);

        Path out = Path.of("src/main/java/com/mongodb/shiptracker/sort/log_ver4/export-subclasses");
        logger.writeAll(out);

        System.out.println("Wrote CSV files to: " + out.toAbsolutePath());
        System.out.println("Generated files (buckets): " + logger.bucketKeys());
    }

    // Superclass
    public static class Person {
        private int id;
        private String firstName;
        private String lastName;

        @CsvDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX")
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
    public static class Student extends Person {
        private String studentId;
        private String grade;

        public String getStudentId() { return studentId; }
        public void setStudentId(String studentId) { this.studentId = studentId; }

        public String getGrade() { return grade; }
        public void setGrade(String grade) { this.grade = grade; }
    }

    // Subclass 2
    public static class Staff extends Person {
        private String staffId;

        @CsvName("dept")
        private String department;

        public String getStaffId() { return staffId; }
        public void setStaffId(String staffId) { this.staffId = staffId; }

        public String getDepartment() { return department; }
        public void setDepartment(String department) { this.department = department; }
    }
}