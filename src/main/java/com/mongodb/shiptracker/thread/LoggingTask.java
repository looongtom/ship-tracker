package com.mongodb.shiptracker.thread;

import java.util.concurrent.BlockingQueue;

/**
 * Đại diện cho Thread 4.
 * Lấy data đã xử lý từ processedDataQueue và lưu vào log.
 */
class LoggingTask implements Runnable {
    private final BlockingQueue<ProcessedData> processedDataQueue;
    // Trong thực tế, bạn sẽ inject một Logger (ví dụ: SLF4J)
    // private final Logger logger = LoggerFactory.getLogger(LoggingTask.class);

    public LoggingTask(BlockingQueue<ProcessedData> queue) {
        this.processedDataQueue = queue;
    }

    @Override
    public void run() {
        System.out.println("Thread " + Thread.currentThread().getName() + " starting logging...");
        try {
            while (!Thread.currentThread().isInterrupted()) {
                // take() sẽ block (chờ) nếu processedDataQueue trống
                ProcessedData dataToLog = processedDataQueue.take();

                // --- Logic ghi log ---
                // Thay vì System.out, hãy dùng một thư viện logging (Log4j, Logback)
                // để ghi vào file một cách hiệu quả.
                System.out.println("LOGGING: " + dataToLog.toString());
                // logger.info(dataToLog.toString());
                // --- Kết thúc Logic ---
            }
        } catch (InterruptedException e) {
            System.out.println("Logging task was interrupted.");
            Thread.currentThread().interrupt();
        }
        System.out.println("Logging task stopped.");
    }
}