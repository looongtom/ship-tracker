package com.mongodb.shiptracker.thread;

// Giả định một class để chứa data, ví dụ packet thô
// Trong thực tế, bạn có thể dùng DatagramPacket
public class RawDataPacket {
    // Dữ liệu thô (ví dụ: byte[]) và thông tin cổng
    public final byte[] data;
    public final int port;

    public RawDataPacket(byte[] data, int port) {
        this.data = data;
        this.port = port;
    }

    // Giả lập nội dung data
    @Override
    public String toString() {
        return "Packet from Port " + port + " with " + data.length + " bytes";
    }
}