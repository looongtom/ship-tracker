package com.mongodb.shiptracker.thread;

import java.util.concurrent.BlockingQueue;
// import java.net.DatagramSocket; // Cần import thư viện socket thật
// import java.net.DatagramPacket;

/**
 * Đại diện cho Thread 1 và Thread 2.
 * Lắng nghe trên một cổng UDP và đưa gói tin thô vào rawPacketQueue.
 */
class UdpListenerTask implements Runnable {
    private final int port;
    private final BlockingQueue<RawDataPacket> rawPacketQueue;

    public UdpListenerTask(int port, BlockingQueue<RawDataPacket> queue) {
        this.port = port;
        this.rawPacketQueue = queue;
    }

    @Override
    public void run() {
        // Trong code thực tế:
        // DatagramSocket socket = new DatagramSocket(port);
        // byte[] buffer = new byte[1024];

        System.out.println("Thread " + Thread.currentThread().getName() + " listening on UDP port " + port);

        try {
            // Vòng lặp lắng nghe liên tục
            while (!Thread.currentThread().isInterrupted()) {

                // --- Code thực tế để nhận UDP packet ---
                // DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                // socket.receive(packet);
                // RawDataPacket rawData = new RawDataPacket(packet.getData(), port);

                // --- Giả lập nhận được data ---
                Thread.sleep(500); // Giả lập việc nhận data
                byte[] fakeData = ("Data from " + port).getBytes();
                RawDataPacket rawData = new RawDataPacket(fakeData, port);
                // --- Hết phần giả lập ---

                // put() sẽ block (chờ) nếu queue bị đầy
                rawPacketQueue.put(rawData);
                System.out.println("Port " + port + ": Received and queued data.");
            }
        } catch (InterruptedException e) {
            // Khi thread bị ngắt (shutdown), InterruptedException sẽ ném ra
            System.out.println("Listener on port " + port + " was interrupted.");
            Thread.currentThread().interrupt(); // Khôi phục trạng thái interrupt
        }
        // catch (SocketException | IOException e) {
        //     // Xử lý lỗi socket trong code thực tế
        //     e.printStackTrace();
        // }
        finally {
            // Đóng socket
            // if (socket != null && !socket.isClosed()) {
            //     socket.close();
            // }
            System.out.println("Listener on port " + port + " stopped.");
        }
    }
}