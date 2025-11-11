package com.mongodb.shiptracker.sort.message;

public class Message {
    private long timestamp;
    private String messageType;
    private long timeboot;

    public Message(long timestamp, String messageType, long timeboot) {
        this.timestamp = timestamp;
        this.messageType = messageType;
        this.timeboot = timeboot;
    }

    // --- Getters and Setters ---
    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
    public String getMessageType() { return messageType; }
    public void setMessageType(String messageType) { this.messageType = messageType; }
    public long getTimeboot() { return timeboot; }
    public void setTimeboot(long timeboot) { this.timeboot = timeboot; }

    @Override
    public String toString() {
        return "Message{" +
                "timestamp=" + timestamp +
                ", messageType='" + messageType + '\'' +
                ", timeboot=" + timeboot +
                '}';
    }
}