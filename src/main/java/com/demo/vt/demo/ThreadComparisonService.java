package com.demo.vt.demo;

import com.demo.vt.model.ComparisonResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;

/**
 * Core service that runs side-by-side comparisons between:
 * <ul>
 *   <li>Platform threads — fixed pool (realistic production config)</li>
 *   <li>Platform threads — cached pool (unbounded, memory risk)</li>
 *   <li>Virtual threads  — one per task (Java 21 default)</li>
 * </ul>
 *
 * <p>The simulated workload is I/O-bound (Thread.sleep), which is where virtual threads
 * shine. Under CPU-bound work, virtual threads offer no benefit because they still consume
 * a carrier thread for the full duration of the computation.
 *
 * <p><b>Why virtual threads win on I/O:</b>
 * Platform threads park (block the OS thread) during I/O. Virtual threads unmount from
 * their carrier thread and allow another virtual thread to mount — so N carrier threads
 * can serve M >> N virtual threads with concurrent I/O.
 */
@Service
@Slf4j
public class ThreadComparisonService {

    /**
     * Run all three thread strategies on the same I/O-bound workload and compare.
     *
     * @param tasks         total number of concurrent tasks
     * @param ioDelayMs     simulated I/O delay per task (sleep)
     * @param fixedPoolSize platform thread pool size
     */
    public ComparisonResult compare(int tasks, int ioDelayMs, int fixedPoolSize) {
        log.info("Running comparison: tasks={} ioDelayMs={} fixedPool={}", tasks, ioDelayMs, fixedPoolSize);

        // Warm up — prevent JIT skewing first result
        runWithExecutor(10, 1, Executors.newFixedThreadPool(10));

        long memBefore = usedMemoryKb();
        long platformFixed  = runWithExecutor(tasks, ioDelayMs, Executors.newFixedThreadPool(fixedPoolSize));
        long platformMemory = usedMemoryKb() - memBefore;

        long platformCached = runWithExecutor(tasks, ioDelayMs, Executors.newCachedThreadPool());

        System.gc(); // normalize before virtual thread measurement
        memBefore = usedMemoryKb();
        long virtualMs    = runWithExecutor(tasks, ioDelayMs, Executors.newVirtualThreadPerTaskExecutor());
        long virtualMemory = Math.max(0, usedMemoryKb() - memBefore);

        return ComparisonResult.builder()
            .scenario("I/O-bound simulation (Thread.sleep)")
            .tasks(tasks)
            .simulatedIoMs(ioDelayMs)
            .platformFixedPoolMs(platformFixed)
            .platformFixedPoolSize(fixedPoolSize)
            .platformCachedPoolMs(platformCached)
            .virtualThreadsMs(virtualMs)
            .platformFixedMemoryKb(platformMemory)
            .virtualThreadsMemoryKb(virtualMemory)
            .build();
    }

    /**
     * Demonstrates the memory cost of threads.
     * Creates N threads of each type and reports heap + stack usage.
     */
    public record MemoryComparison(int threadCount, long platformHeapKb, long virtualHeapKb, String analysis) {}

    public MemoryComparison memoryComparison(int threadCount) throws InterruptedException {
        // Measure platform thread overhead
        System.gc();
        long before = usedMemoryKb();
        CountDownLatch platformLatch = new CountDownLatch(threadCount);
        CountDownLatch platformRelease = new CountDownLatch(1);
        List<Thread> platformThreads = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            Thread t = new Thread(() -> {
                platformLatch.countDown();
                try { platformRelease.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
            t.start();
            platformThreads.add(t);
        }
        platformLatch.await();
        long platformKb = usedMemoryKb() - before;
        platformRelease.countDown();
        platformThreads.forEach(t -> { try { t.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }});

        // Measure virtual thread overhead
        System.gc();
        before = usedMemoryKb();
        CountDownLatch virtualLatch = new CountDownLatch(threadCount);
        CountDownLatch virtualRelease = new CountDownLatch(1);

        for (int i = 0; i < threadCount; i++) {
            Thread.ofVirtual().start(() -> {
                virtualLatch.countDown();
                try { virtualRelease.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
        }
        virtualLatch.await();
        long virtualKb = usedMemoryKb() - before;
        virtualRelease.countDown();
        System.gc();

        long ratio = platformKb > 0 ? platformKb / Math.max(1, virtualKb) : 0;
        String analysis = String.format(
            "Platform threads: ~%dKB/thread (~%dMB total). Virtual threads: ~%dKB total. " +
            "Virtual threads use ~%dx less memory for %d concurrent threads.",
            platformKb / threadCount, platformKb / 1024,
            virtualKb, ratio, threadCount);

        return new MemoryComparison(threadCount, platformKb, virtualKb, analysis);
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private long runWithExecutor(int tasks, int ioDelayMs, ExecutorService executor) {
        LongAdder completed = new LongAdder();
        long start = System.currentTimeMillis();

        try (executor) {
            List<Future<?>> futures = new ArrayList<>(tasks);
            for (int i = 0; i < tasks; i++) {
                futures.add(executor.submit(() -> {
                    simulateIo(ioDelayMs);
                    completed.increment();
                }));
            }
            for (Future<?> f : futures) {
                try { f.get(60, TimeUnit.SECONDS); }
                catch (Exception e) { log.warn("Task failed: {}", e.getMessage()); }
            }
        }

        long elapsed = System.currentTimeMillis() - start;
        log.debug("Executor completed {} tasks in {}ms", completed.intValue(), elapsed);
        return elapsed;
    }

    private void simulateIo(int delayMs) {
        try { Thread.sleep(delayMs); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private long usedMemoryKb() {
        Runtime rt = Runtime.getRuntime();
        return (rt.totalMemory() - rt.freeMemory()) / 1024;
    }
}
