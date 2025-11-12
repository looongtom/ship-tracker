package com.mongodb.shiptracker.thread;

public class ProcessedData {
    private final long timeboot; // thời gian/nhịp event-time để sắp xếp
    private final String content;

    public ProcessedData(long timeboot, String content) {
        this.timeboot = timeboot;
        this.content = content;
    }

    public long getTimeboot() {
        return timeboot;
    }

    public String getContent() {
        return content;
    }

    @Override
    public String toString() {
        return "ProcessedData{timeboot=" + timeboot + ", content=" + content + "}";
    }
}
