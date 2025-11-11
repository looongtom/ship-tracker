package com.mongodb.shiptracker.sort.message_ver2;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map; // Cần import Map

public class Main {
    public static void main(String[] args) {
        MessageProcessor processor = new MessageProcessor();

        // --- Tạo dữ liệu mẫu với TIMEBOOT TRÙNG LẶP ---
        List<Message> batch = new ArrayList<>();

        // Bản tin gốc
        batch.add(new Message(1000, "TYPE_A", 1, Map.of("value", 10.5)));
        batch.add(new Message(1010, "TYPE_B", 2, Map.of("status", "OK")));

        // Bản tin trùng (timeboot = 1)
        batch.add(new Message(1020, "TYPE_A", 1, Map.of("value", 99.9))); // Sẽ bị lọc bỏ

        // Bản tin gốc
        batch.add(new Message(900,  "TYPE_C", 3, Map.of("action", "START")));

        // Bản tin trùng (timeboot = 2) với timestamp = 0
        batch.add(new Message(0,    "TYPE_B", 2, Map.of("status", "ERROR"))); // Sẽ bị lọc bỏ

        // Bản tin gốc
        batch.add(new Message(0,    "TYPE_C", 4, Map.of("action", "RESTART"))); // Sẽ được sửa (900 + 40 = 940)

        // Bản tin trùng (timeboot = 1) lần nữa
        batch.add(new Message(1100, "TYPE_A", 1, Map.of("value", 55.5))); // Sẽ bị lọc bỏ


        System.out.println("--- BATCH GỐC (chưa xử lý) ---");
        batch.forEach(System.out::println);
        System.out.println();

        // --- BƯỚC 1: XỬ LÝ (LỌC TRÙNG, SỬA TS, SẮP XẾP) ---
        List<Message> processedResult = processor.processBatch(batch);

        System.out.println("--- KẾT QUẢ PROCESS (Đã lọc trùng và sắp xếp) ---");
        processedResult.forEach(System.out::println);
        System.out.println();

        // --- BƯỚC 2: GHI KẾT QUẢ RA FILE CSV ---
        String outputDir = "output_csv_deduplicated";
        new File(outputDir).mkdirs();

        processor.writeToCsvFiles(processedResult, outputDir);
    }
}