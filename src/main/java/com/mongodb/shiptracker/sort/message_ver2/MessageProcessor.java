package com.mongodb.shiptracker.sort.message_ver2;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.util.*; // Import tất cả java.util
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class MessageProcessor {

    private static final long TIMESTAMP_INTERVAL_MS = 40;
    private final Map<Long, Long> lastTimestampByTimeboot = new ConcurrentHashMap<>();

    /**
     * 1. HÀM XỬ LÝ TIMESTAMP BẰNG 0
     * (Không thay đổi. Hàm này vẫn hoạt động hoàn hảo với lớp Message mới
     * vì nó chỉ quan tâm đến timestamp và timeboot.)
     */
    public Message correctTimestamp(Message message) {
        if (message.getTimestamp() == 0) {
            Long lastValidTimestamp = lastTimestampByTimeboot.get(message.getTimeboot());
            if (lastValidTimestamp != null) {
                long newTimestamp = lastValidTimestamp + TIMESTAMP_INTERVAL_MS;
                message.setTimestamp(newTimestamp);
                lastTimestampByTimeboot.put(message.getTimeboot(), newTimestamp);
            } else {
                System.err.println("Cảnh báo: Không thể sửa timestamp cho " +
                        "timeboot " + message.getTimeboot() + " vì không có bản ghi trước đó.");
            }
        } else {
            lastTimestampByTimeboot.put(message.getTimeboot(), message.getTimestamp());
        }
        return message;
    }

    /**
     * 2. HÀM XỬ LÝ BATCH (CẢI TIẾN LOGIC TIMESTAMP=0)
     *
     * Hàm này thực hiện:
     * 1. Lọc bỏ các bản tin có 'timeboot' trùng lặp trong batch.
     * 2. Sửa tất cả các timestamp = 0 với logic fallback mới.
     * 3. Sắp xếp các bản tin còn lại theo timestamp đã sửa.
     */
    public List<Message> processBatch(List<Message> batch) {

        List<Message> processedList = new ArrayList<>();
        HashSet<Long> seenTimebootsInBatch = new HashSet<>();

        // Biến này theo dõi timestamp hợp lệ cuối cùng đã thấy
        // BÊN TRONG VÒNG LẶP NÀY.
        long lastValidTimestampInLoop = -1; // -1 nghĩa là chưa thấy

        for (Message msg : batch) {

            // Bước 1: Lọc trùng (Không thay đổi)
            if (seenTimebootsInBatch.contains(msg.getTimeboot())) {
                continue;
            }else{
                seenTimebootsInBatch.add(msg.getTimeboot());
            }

            // Bước 2: Sửa Timestamp (LOGIC MỚI ĐƯỢC ĐƯA VÀO ĐÂY)
            if (msg.getTimestamp() == 0) {
                // Ưu tiên 1: Tìm trong lịch sử (map toàn cục)
                Long lastForThisTimeboot = lastTimestampByTimeboot.get(msg.getTimeboot());

                if (lastForThisTimeboot != null) {
                    // Tìm thấy! Dùng logic cũ.
                    long newTimestamp = lastForThisTimeboot + TIMESTAMP_INTERVAL_MS;
                    msg.setTimestamp(newTimestamp);

                } else if (lastValidTimestampInLoop != -1) {
                    // Ưu tiên 2 (Mới): Không tìm thấy lịch sử.
                    // Dùng timestamp hợp lệ cuối cùng TRONG BATCH NÀY.
                    long newTimestamp = lastValidTimestampInLoop + TIMESTAMP_INTERVAL_MS;
                    msg.setTimestamp(newTimestamp);

                } else {
                    // Không có lịch sử VÀ cũng không có gì trong batch để dựa vào
                    System.err.println("Cảnh báo: Không thể sửa timestamp cho " +
                            "timeboot " + msg.getTimeboot() + " (không có gì để dựa vào).");
                    // Bỏ qua bản tin này (vì không thể sửa)
                    continue;
                }

                // Cập nhật lại map toàn cục với giá trị vừa tính
                lastTimestampByTimeboot.put(msg.getTimeboot(), msg.getTimestamp());

            } else {
                // Timestamp hợp lệ (khác 0)
                // Cập nhật map toàn cục
                lastTimestampByTimeboot.put(msg.getTimeboot(), msg.getTimestamp());
            }

            // Cập nhật biến theo dõi cho vòng lặp
            // (Luôn cập nhật sau khi đã xử lý xong)
            lastValidTimestampInLoop = msg.getTimestamp();

            // Thêm vào danh sách
            processedList.add(msg);
        }

        // Bước 3: Sắp xếp (Không thay đổi)
        processedList.sort(Comparator.comparingLong(Message::getTimestamp));

        return processedList;
    }

    /**
     * 3. HÀM GHI RA FILE CSV (CẬP NHẬT LOGIC HEADER ĐỘNG)
     *
     * @param processedMessages Danh sách kết quả từ hàm processBatch()
     * @param outputDirectory Thư mục để lưu các file CSV
     */
    public void writeToCsvFiles(List<Message> processedMessages, String outputDirectory) {

        // Bước 1: Phân loại các bản tin theo messageType
        Map<String, List<Message>> messagesByType =
                processedMessages.stream()
                        .collect(Collectors.groupingBy(Message::getMessageType));

        System.out.println("--- BẮT ĐẦU GHI FILE CSV ---");

        // Đảm bảo thư mục có dấu / ở cuối
        if (!outputDirectory.endsWith("/") && !outputDirectory.endsWith("\\")) {
            outputDirectory += "/";
        }

        // Bước 2: Lặp qua từng messageType và ghi file
        for (Map.Entry<String, List<Message>> entry : messagesByType.entrySet()) {
            String messageType = entry.getKey();
            List<Message> messages = entry.getValue();
            String filePath = outputDirectory + messageType + ".csv";

            if (messages.isEmpty()) {
                continue; // Bỏ qua nếu không có dữ liệu
            }

            // Bước 2a: Xây dựng header động
            // Dùng LinkedHashSet để giữ nguyên thứ tự các cột
            Set<String> headerSet = new LinkedHashSet<>();
            headerSet.add("timestamp");
            headerSet.add("timeboot");
            // Lấy tất cả các key duy nhất từ map 'data' của tất cả bản tin
            for (Message msg : messages) {
                headerSet.addAll(msg.getData().keySet());
            }
            List<String> header = new ArrayList<>(headerSet);

            System.out.println("Đang ghi file: " + filePath + " (Header: " + header + ")");

            // Bước 2b: Ghi file
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(filePath))) {
                // Ghi dòng header
                writer.write(String.join(",", header) + "\n");

                // Ghi các dòng dữ liệu
                for (Message msg : messages) {
                    List<String> row = new ArrayList<>();
                    for (String field : header) {
                        if (field.equals("timestamp")) {
                            row.add(String.valueOf(msg.getTimestamp()));
                        } else if (field.equals("timeboot")) {
                            row.add(String.valueOf(msg.getTimeboot()));
                        } else {
                            // Lấy dữ liệu từ map 'data'
                            // getOrDefault trả về "" nếu key không tồn tại
                            Object value = msg.getData().getOrDefault(field, "");
                            // Thêm hàm escapeCsv để xử lý dấu phẩy, dấu nháy
                            row.add(escapeCsv(value));
                        }
                    }
                    writer.write(String.join(",", row) + "\n");
                }

            } catch (IOException e) {
                System.err.println("Lỗi khi ghi file " + filePath + ": " + e.getMessage());
                e.printStackTrace();
            }
        }
        System.out.println("--- GHI FILE HOÀN TẤT ---");
    }

    /**
     * Hàm trợ giúp nhỏ để escape dữ liệu CSV.
     * Đảm bảo rằng dữ liệu chứa dấu phẩy (,) hoặc dấu nháy (")
     * sẽ được bao bọc đúng cách.
     */
    private String escapeCsv(Object value) {
        if (value == null) {
            return "";
        }
        String s = String.valueOf(value);
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            // Bao bọc bằng dấu " và thay thế " bằng ""
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

}