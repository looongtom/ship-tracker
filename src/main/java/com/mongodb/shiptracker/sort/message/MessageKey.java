package com.mongodb.shiptracker.sort.message;

import java.util.Objects;

public class MessageKey {
    private final long timeboot;
    private final long timestamp;

    public MessageKey(long timeboot, long timestamp) {
        this.timeboot = timeboot;
        this.timestamp = timestamp;
    }

    public long getTimeboot() { return timeboot; }
    public long getTimestamp() { return timestamp; }

    // Bắt buộc phải có để dùng làm key trong HashMap
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        MessageKey that = (MessageKey) o;
        return timeboot == that.timeboot && timestamp == that.timestamp;
    }

    // Bắt buộc phải có để dùng làm key trong HashMap
    @Override
    public int hashCode() {
        return Objects.hash(timeboot, timestamp);
    }
}