package com.demo.vt.demo;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.*;
import java.util.stream.IntStream;

/**
 * Demonstrates virtual threads on file processing workloads.
 *
 * <p>File I/O is a natural fit for virtual threads because reads/writes block the
 * calling thread. Virtual threads unmount during blocking file operations, allowing
 * other threads to run on the carrier thread.
 *
 * <p><b>Two scenarios shown:</b>
 * <ol>
 *   <li>I/O-bound processing — reading large files (simulated): virtual threads win</li>
 *   <li>CPU-bound processing — compressing / hashing files: virtual threads = platform threads</li>
 * </ol>
 *
 * <p>The CPU-bound case is important to understand. Virtual threads are NOT faster for
 * CPU work because they still occupy a carrier thread for the full computation.
 * The JVM's ForkJoinPool (used by CompletableFuture and parallel streams) is better
 * suited for CPU-bound parallelism.
 */
@Component
@Slf4j
public class FileProcessingDemo {

    public record ProcessingResult(
        String mode,
        String workloadType,
        int fileCount,
        long totalMs,
        double throughputFilesPerSec,
        String recommendation
    ) {}

    /**
     * Runs file processing comparison for both I/O-bound and CPU-bound work.
     */
    public List<ProcessingResult> runComparison(int fileCount) throws InterruptedException {
        List<ProcessingResult> results = new ArrayList<>();

        // I/O-bound: simulate reading files from disk (blocking I/O)
        int ioDelayMs = 20; // typical SSD read latency for a medium file
        results.add(process("Platform threads (pool=50)", fileCount, ioDelayMs, false,
            Executors.newFixedThreadPool(50)));
        results.add(process("Virtual threads", fileCount, ioDelayMs, false,
            Executors.newVirtualThreadPerTaskExecutor()));

        // CPU-bound: simulate hashing/compressing (non-blocking computation)
        results.add(processCpuBound("Platform threads (pool=cores)", fileCount,
            Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors())));
        results.add(processCpuBound("Virtual threads (CPU-bound — no gain)", fileCount,
            Executors.newVirtualThreadPerTaskExecutor()));

        return results;
    }

    private ProcessingResult process(String mode, int fileCount, int ioDelayMs,
                                      boolean cpuBound, ExecutorService executor) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(fileCount);
        long start = System.currentTimeMillis();

        try (executor) {
            for (int i = 0; i < fileCount; i++) {
                final int fileId = i;
                executor.submit(() -> {
                    simulateFileRead(fileId, ioDelayMs);
                    latch.countDown();
                });
            }
            latch.await(60, TimeUnit.SECONDS);
        }

        long totalMs = System.currentTimeMillis() - start;
        double throughput = fileCount / (totalMs / 1000.0);
        return new ProcessingResult(mode, "I/O-bound (file read)", fileCount, totalMs, throughput,
            "Use virtual threads for I/O-bound file processing");
    }

    private ProcessingResult processCpuBound(String mode, int fileCount, ExecutorService executor) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(fileCount);
        long start = System.currentTimeMillis();

        try (executor) {
            for (int i = 0; i < fileCount; i++) {
                executor.submit(() -> {
                    simulateCpuWork(); // hashing, compression — no blocking
                    latch.countDown();
                });
            }
            latch.await(60, TimeUnit.SECONDS);
        }

        long totalMs = System.currentTimeMillis() - start;
        double throughput = fileCount / (totalMs / 1000.0);
        return new ProcessingResult(mode, "CPU-bound (hash/compress)", fileCount, totalMs, throughput,
            "For CPU-bound work, use ForkJoinPool or parallel streams — not virtual threads");
    }

    // Simulates blocking I/O (reading a file from disk)
    private void simulateFileRead(int fileId, int delayMs) {
        try { Thread.sleep(delayMs); } // blocks — virtual thread unmounts
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    // Simulates CPU-intensive work (hashing bytes, no blocking)
    private void simulateCpuWork() {
        // Spin for ~2ms of CPU time
        long end = System.nanoTime() + 2_000_000L;
        long result = 0;
        while (System.nanoTime() < end) {
            result += result * 6364136223846793005L + 1442695040888963407L;
        }
        // Use result to prevent JIT elimination
        if (result == Long.MIN_VALUE) log.trace("unlikely");
    }
}
