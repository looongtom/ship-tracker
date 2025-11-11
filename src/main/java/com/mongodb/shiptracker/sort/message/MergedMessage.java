package com.mongodb.shiptracker.sort.message;

import java.util.ArrayList;
import java.util.List;

public class MergedMessage {
    private final long timeboot;
    private final long timestamp;
    private final List<String> messageTypes = new ArrayList<>();

    public MergedMessage(long timeboot, long timestamp) {
        this.timeboot = timeboot;
        this.timestamp = timestamp;
    }

    public void addMessageType(String messageType) {
        this.messageTypes.add(messageType);
    }

    // --- Getters ---
    public long getTimeboot() { return timeboot; }
    public long getTimestamp() { return timestamp; }
    public List<String> getMessageTypes() { return List.copyOf(messageTypes); }

    @Override
    public String toString() {
        return "MergedMessage{" +
                "timeboot=" + timeboot +
                ", timestamp=" + timestamp +
                ", types=" + messageTypes +
                '}';
    }
}