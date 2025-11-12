package com.mongodb.shiptracker.thread;

import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Thread 3: nhận data thô, chuẩn hoá thành ProcessedData (chứa timeboot),
 * sắp xếp theo timeboot bằng PriorityQueue và chỉ đẩy ra khi qua watermark.
 */
public class ProcessingTask implements Runnable {
    private final BlockingQueue<RawDataPacket> rawPacketQueue;
    private final BlockingQueue<ProcessedData> processedDataQueue;

    // Bộ đệm giữ tạm để reorder theo timeboot (nhỏ -> lớn)
    private final PriorityQueue<ProcessedData> reorderBuffer =
            new PriorityQueue<>(Comparator.comparingLong(ProcessedData::getTimeboot));

    // Watermark: chỉ xả phần tử có timeboot <= (maxSeenTimeboot - allowedLateness)
    private final long allowedLateness; // ví dụ: 200ms hoặc vài "tick" của timeboot nếu là đơn vị tick
    private long maxSeenTimeboot = Long.MIN_VALUE;

    // Khoảng thời gian "nhìn" để chủ động xả khi vắng data (tránh treo bộ đệm)
    private final long idleFlushIntervalMs;

    public ProcessingTask(BlockingQueue<RawDataPacket> rawQueue,
                          BlockingQueue<ProcessedData> processedQueue) {
        this(rawQueue, processedQueue, /*allowedLateness*/ 200L, /*idleFlushIntervalMs*/ 50L);
    }

    public ProcessingTask(BlockingQueue<RawDataPacket> rawQueue,
                          BlockingQueue<ProcessedData> processedQueue,
                          long allowedLateness,
                          long idleFlushIntervalMs) {
        this.rawPacketQueue = rawQueue;
        this.processedDataQueue = processedQueue;
        this.allowedLateness = allowedLateness;
        this.idleFlushIntervalMs = idleFlushIntervalMs;
    }

    @Override
    public void run() {
        System.out.println("Thread " + Thread.currentThread().getName() + " starting processing...");
        try {
            while (!Thread.currentThread().isInterrupted()) {
                // Lấy data, có timeout để còn cơ hội xả khi vắng data
                RawDataPacket raw = rawPacketQueue.poll(idleFlushIntervalMs, TimeUnit.MILLISECONDS);
                if (raw != null) {
                    // 1) Chuẩn hoá -> ProcessedData (trong đó có trường timeboot)
                    long timeboot = extractTimeboot(raw);              // TODO: triển khai parse thực tế
                    String content = buildContent(raw, timeboot);      // TODO: triển khai tuỳ nghiệp vụ
                    ProcessedData pd = new ProcessedData(timeboot, content);

                    // 2) Cập nhật watermark và đưa vào bộ đệm sắp xếp
                    if (timeboot > maxSeenTimeboot) {
                        maxSeenTimeboot = timeboot;
                    }
                    reorderBuffer.offer(pd);
                }

                // 3) Xả những phần tử đã "an toàn" theo watermark
                flushEligible();

                // 4) Tùy chọn: cơ chế backpressure nếu bộ đệm quá lớn (giới hạn size)
                // if (reorderBuffer.size() > SOME_MAX_SIZE) { forceFlushSome(); }
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            System.out.println("Processing task was interrupted.");
        } finally {
            // Khi tắt, xả hết theo thứ tự để không mất dữ liệu
            flushAll();
            System.out.println("Processing task stopped.");
        }
    }

    // Chỉ xả khi đảm bảo không còn phần tử nhỏ hơn có thể đến trễ trong ngưỡng allowedLateness
    private void flushEligible() throws InterruptedException {
        while (!reorderBuffer.isEmpty()) {
            ProcessedData head = reorderBuffer.peek();
            if (head.getTimeboot() <= (maxSeenTimeboot - allowedLateness)) {
                processedDataQueue.put(reorderBuffer.poll()); // đảm bảo ra theo thứ tự tăng dần
            } else {
                break; // dừng lại để chờ thêm phần tử trễ
            }
        }
    }

    // Xả toàn bộ khi shutdown, vẫn theo thứ tự tăng dần timeboot
    private void flushAll() {
        try {
            while (!reorderBuffer.isEmpty()) {
                processedDataQueue.put(reorderBuffer.poll());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // --- Placeholder: tuỳ logic thực tế để trích xuất timeboot/content ---
    private long extractTimeboot(RawDataPacket raw) {
        // Ví dụ: parse từ payload binary/NMEA/JSON... trả về số long có thể so sánh
        // return parsedTimeboot;
        return System.currentTimeMillis(); // placeholder
    }

    private String buildContent(RawDataPacket raw, long timeboot) {
        // Ví dụ: tạo chuỗi content cần log hoặc object đã chuẩn hoá
        return "[PROCESSED timeboot=" + timeboot + "]";
    }
}
