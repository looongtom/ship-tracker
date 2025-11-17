package com.mongodb.shiptracker.rotationlog;
import java.io.IOException;
import java.util.logging.FileHandler;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

public class RotatingLogExample {
    public static void main(String[] args) {
        Logger logger = Logger.getLogger("MyRotatingLogger");
        FileHandler fh;

        try {
            // Configure FileHandler for rotating logs
            // Pattern: mylog.%g.log (where %g is the generation number)
            // Limit: 1 MB
            // Count: 5 files
            // Append: true (to append if the file exists)
            fh = new FileHandler("src/main/java/com/mongodb/shiptracker/rotationlog/mylog.%g.log", 1024 * 1024, 5, true);
            logger.addHandler(fh);
            SimpleFormatter formatter = new SimpleFormatter();
            fh.setFormatter(formatter);

            // Log some messages
            for (int i = 0; i < 100000; i++) {
                logger.info("This is log message number " + i);
            }

        } catch (SecurityException | IOException e) {
            e.printStackTrace();
        }
    }
}