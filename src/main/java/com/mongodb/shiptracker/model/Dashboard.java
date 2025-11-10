package com.mongodb.shiptracker.model;

public class Dashboard {
    private long complexTs;
    private long timeboot;
    private String msgType;

    public Dashboard(long complexTs, long timeboot, String msgType) {
        this.complexTs = complexTs;
        this.timeboot = timeboot;
        this.msgType = msgType;
    }

    public long getComplexTs() {
        return complexTs;
    }

    public void setComplexTs(long complexTs) {
        this.complexTs = complexTs;
    }

    public long getTimeboot() {
        return timeboot;
    }

    public void setTimeboot(long timeboot) {
        this.timeboot = timeboot;
    }

    public String getMsgType() {
        return msgType;
    }

    public void setMsgType(String msgType) {
        this.msgType = msgType;
    }
}

