package com.mongodb.shiptracker.sort.message;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class MessageProcessor {

    // Khoảng thời gian (ms) để cộng thêm khi timestamp = 0
    private static final long TIMESTAMP_INTERVAL_MS = 40;

    /**
     * Map này dùng để lưu trạng thái: timeboot -> lastValidTimestamp
     * Nó lưu trữ timestamp hợp lệ (khác 0) cuối cùng nhận được
     * cho mỗi 'timeboot'.
     *
     * Chúng ta dùng ConcurrentHashMap để đảm bảo an toàn nếu
     * bạn xử lý bản tin từ nhiều luồng (thread) cùng lúc.
     */
    private final Map<Long, Long> lastTimestampByTimeboot = new ConcurrentHashMap<>();

    /**
     * 1. HÀM XỬ LÝ TIMESTAMP BẰNG 0
     *
     * Hàm này sửa timestamp của một bản tin NẾU nó bằng 0.
     * Nó cũng cập nhật trạng thái nội bộ (lastTimestampByTimeboot).
     *
     * @param message Bản tin nhận vào
     * @return Bản tin đã được sửa (hoặc bản tin gốc nếu không cần sửa)
     */
    public Message correctTimestamp(Message message) {
        if (message.getTimestamp() == 0) {
            // Timestamp = 0, tìm bản ghi trước đó cho timeboot này
            Long lastValidTimestamp = lastTimestampByTimeboot.get(message.getTimeboot());

            if (lastValidTimestamp != null) {
                // Đã tìm thấy! Tính timestamp mới
                long newTimestamp = lastValidTimestamp + TIMESTAMP_INTERVAL_MS;
                message.setTimestamp(newTimestamp);

                // QUAN TRỌNG: Cập nhật lại map với timestamp MỚI VỪA TÍNH
                // để bản tin (timestamp=0) tiếp theo có thể dựa vào đó
                lastTimestampByTimeboot.put(message.getTimeboot(), newTimestamp);
            } else {
                // Đây là bản tin đầu tiên của timeboot này VÀ nó có timestamp = 0.
                // Chúng ta không có gì để dựa vào.
                // Tạm thời, chúng ta sẽ bỏ qua (không sửa) và ghi log.
                System.err.println("Cảnh báo: Không thể sửa timestamp cho " +
                        "timeboot " + message.getTimeboot() + " vì không có bản ghi trước đó.");
            }
        } else {
            // Timestamp hợp lệ (khác 0).
            // Cập nhật map với giá trị này làm "giá trị tốt cuối cùng".
            lastTimestampByTimeboot.put(message.getTimeboot(), message.getTimestamp());
        }

        return message;
    }

    /**
     * 2. HÀM MERGE BẢN TIN (THEO BATCH) - ĐÃ CẢI TIẾN
     *
     * Hàm này nhận một loạt (List) các bản tin, thực hiện 2 việc:
     * 1. Sửa tất cả các timestamp = 0
     * 2. Nhóm (merge) các bản tin có cùng (timeboot, timestamp)
     *
     * @param batch Danh sách các bản tin
     * @return Một List các bản tin đã được merge VÀ SẮP XẾP TĂNG DẦN theo timestamp
     */
    public List<MergedMessage> mergeBatch(List<Message> batch) {

        // Vẫn dùng HashMap để gộp vì tốc độ truy xuất O(1)
        Map<MessageKey, MergedMessage> mergeMap = new HashMap<>();

        for (Message msg : batch) {
            // Bước 1: Sửa timestamp (logic như cũ)
            Message correctedMsg = correctTimestamp(msg);

            if (correctedMsg.getTimestamp() == 0) {
                continue;
            }

            // Bước 2: Thực hiện merge (logic như cũ)
            MessageKey key = new MessageKey(correctedMsg.getTimeboot(), correctedMsg.getTimestamp());

            // Lấy MergedMessage đã có, hoặc tạo mới nếu chưa tồn tại
            MergedMessage mergedMessage = mergeMap.get(key);
            if (mergedMessage == null) {
                mergedMessage = new MergedMessage(key.getTimeboot(), key.getTimestamp());
                mergeMap.put(key, mergedMessage);
            }

            mergedMessage.addMessageType(correctedMsg.getMessageType());
        }

        // --- PHẦN CẢI TIẾN ---
        // Thay vì trả về mergeMap.values() ngay lập tức,
        // chúng ta chuyển nó sang List và sắp xếp.

        // 1. Chuyển các giá trị từ Map sang một ArrayList
        List<MergedMessage> sortedList = new ArrayList<>(mergeMap.values());

        // 2. Sắp xếp List dựa trên trường timestamp
        // Comparator.comparingLong(MergedMessage::getTimestamp)
        // là cách viết ngắn gọn và hiệu quả để nói "sắp xếp theo kết quả
        // của việc gọi hàm getTimestamp() trên mỗi đối tượng".
        sortedList.sort(Comparator.comparingLong(MergedMessage::getTimestamp));

        // 3. Trả về danh sách đã được sắp xếp
        return sortedList;
    }

    // --- HÀM 3: GHI RA FILE CSV (HÀM MỚI) ---

    /**
     * Ghi danh sách các bản tin đã gộp ra nhiều file CSV.
     * Mỗi messageType sẽ là một file riêng.
     *
     * @param mergedMessages Danh sách kết quả từ hàm mergeBatch()
     * @param outputDirectory Thư mục để lưu các file CSV (ví dụ: "data/")
     */
    public void writeToCsvFiles(List<MergedMessage> mergedMessages, String outputDirectory) {

        // Bước 1: Phân loại lại dữ liệu
        // Chúng ta tạo một Map, trong đó:
        // Key = messageType (String), ví dụ: "TYPE_A"
        // Value = Danh sách các dòng dữ liệu (List<String>), ví dụ: ["1000,1", "1100,1"]
        Map<String, List<String>> linesByMessageType = new HashMap<>();

        for (MergedMessage merged : mergedMessages) {
            // Chuẩn bị sẵn dòng dữ liệu cho CSV
            // Định dạng: "timestamp,timeboot"
            String csvLine = merged.getTimestamp() + "," + merged.getTimeboot();

            // Lặp qua tất cả các messageType có trong bản tin gộp này
            for (String messageType : merged.getMessageTypes()) {
                // Thêm dòng dữ liệu này vào đúng danh sách của messageType

                // computeIfAbsent là cách viết gọn của:
                // if (!map.containsKey(messageType)) {
                //    map.put(messageType, new ArrayList<>());
                // }
                // map.get(messageType).add(csvLine);
                linesByMessageType.computeIfAbsent(messageType, k -> new ArrayList<>()).add(csvLine);
            }
        }

        // Bước 2: Ghi dữ liệu từ Map ra các file
        System.out.println("--- BẮT ĐẦU GHI FILE CSV ---");

        // Đảm bảo thư mục có dấu / ở cuối
        if (!outputDirectory.endsWith("/")) {
            outputDirectory += "/";
        }

        for (Map.Entry<String, List<String>> entry : linesByMessageType.entrySet()) {
            String messageType = entry.getKey();
            List<String> lines = entry.getValue();
            String filePath = outputDirectory + messageType + ".csv";

            System.out.println("Đang ghi file: " + filePath + " (" + lines.size() + " dòng)");

            // Sử dụng try-with-resources để đảm bảo file được đóng tự động
            // Sử dụng BufferedWriter để ghi file hiệu quả
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(filePath))) {

                // Ghi dòng tiêu đề (header)
                writer.write("timestamp,timeboot\n");

                // Ghi tất cả các dòng dữ liệu
                for (String line : lines) {
                    writer.write(line + "\n");
                }

            } catch (IOException e) {
                System.err.println("Lỗi khi ghi file " + filePath + ": " + e.getMessage());
                e.printStackTrace();
            }
        }
        System.out.println("--- GHI FILE HOÀN TẤT ---");
    }

    public static class Main {
        public static void main(String[] args) {
            MessageProcessor processor = new MessageProcessor();

            // Tạo dữ liệu mẫu (giống như trước)
            List<Message> batch = new ArrayList<>();
            batch.add(new Message(1000, "TYPE_A", 1));
            batch.add(new Message(1000, "TYPE_B", 1));
            batch.add(new Message(0,    "TYPE_C", 1)); // -> 1040
            batch.add(new Message(0,    "TYPE_D", 1)); // -> 1080
            batch.add(new Message(1100, "TYPE_A", 1)); // TYPE_A xuất hiện lần 2
            batch.add(new Message(0,    "TYPE_E", 1)); // -> 1140
            batch.add(new Message(5000, "TYPE_Y", 2));
            batch.add(new Message(0,    "TYPE_Z", 2)); // -> 5040
            batch.add(new Message(5040, "TYPE_W", 2));

            // --- BƯỚC 1: XỬ LÝ VÀ SẮP XẾP BATCH ---
            List<MergedMessage> mergedResult = processor.mergeBatch(batch);

            // In kết quả đã sắp xếp (như cũ)
            System.out.println("--- KẾT QUẢ MERGE (Đã sắp xếp) ---");
            mergedResult.forEach(System.out::println);
            System.out.println(); // Thêm dòng trống

            // --- BƯỚC 2: GHI KẾT QUẢ RA FILE CSV ---

            // Tạo một thư mục "output_csv" để chứa file
            String outputDir = "output_csv";
            new File(outputDir).mkdirs(); // Tạo thư mục nếu chưa tồn tại

            // Gọi hàm mới
            processor.writeToCsvFiles(mergedResult, outputDir);
        }
    }
}