package com.mongodb.shiptracker.thread;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class MultiThreadedService {

    public static void main(String[] args) {
        BlockingQueue<RawDataPacket> rawPacketQueue = new LinkedBlockingQueue<>();
        // Queue đầu ra chỉ là FIFO, vì Thread 3 đã đảm bảo thứ tự
        BlockingQueue<ProcessedData> processedDataQueue = new LinkedBlockingQueue<>();

        ExecutorService executor = Executors.newFixedThreadPool(4);

        System.out.println("Starting all threads...");

        executor.submit(new UdpListenerTask(8001, rawPacketQueue));
        executor.submit(new UdpListenerTask(8002, rawPacketQueue));

        // Có thể chỉnh allowedLateness theo đặc tính trễ của nguồn dữ liệu
        long allowedLateness = 200L;       // ví dụ: 200ms hoặc đơn vị "tick" tương ứng
        long idleFlushIntervalMs = 50L;    // chu kỳ kiểm tra để xả khi vắng data
        executor.submit(new ProcessingTask(rawPacketQueue, processedDataQueue, allowedLateness, idleFlushIntervalMs));

        executor.submit(new LoggingTask(processedDataQueue));

        try {
            Thread.sleep(10000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        System.out.println("Shutting down executor...");
        executor.shutdownNow();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                System.err.println("Executor did not terminate in the specified time.");
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
        }

        System.out.println("Service stopped.");
    }
}