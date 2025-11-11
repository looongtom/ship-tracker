package com.mongodb.shiptracker.sort.message_ver2;

import java.util.Map;
import java.util.Objects;

public class Message {
    private long timestamp;
    private final String messageType;
    private final long timeboot;

    /**
     * Đây là phần cải tiến:
     * Map này chứa tất cả các trường dữ liệu khác,
     * ví dụ: {"sensorId": 123, "value": 45.6} cho TYPE_A
     * hoặc  {"status": "OK", "code": 200} cho TYPE_B
     */
    private final Map<String, Object> data;

    public Message(long timestamp, String messageType, long timeboot, Map<String, Object> data) {
        this.timestamp = timestamp;
        this.messageType = Objects.requireNonNull(messageType);
        this.timeboot = timeboot;
        this.data = Objects.requireNonNull(data);
    }

    // --- Getters and Setters (cho các trường chung) ---
    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
    public String getMessageType() { return messageType; }
    public long getTimeboot() { return timeboot; }

    // --- Getter cho dữ liệu linh hoạt ---
    public Map<String, Object> getData() {
        return data;
    }

    /**
     * Hàm trợ giúp để lấy một giá trị cụ thể từ map
     * @param key Tên trường (ví dụ: "sensorId")
     * @return Giá trị, hoặc null nếu không tồn tại
     */
    public Object getDataField(String key) {
        return data.get(key);
    }

    @Override
    public String toString() {
        return "Message{" +
                "timestamp=" + timestamp +
                ", messageType='" + messageType + '\'' +
                ", timeboot=" + timeboot +
                ", data=" + data +
                '}';
    }
}