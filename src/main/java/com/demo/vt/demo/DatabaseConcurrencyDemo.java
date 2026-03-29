package com.demo.vt.demo;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.*;
import java.util.stream.IntStream;

/**
 * Demonstrates virtual threads on database-style concurrent access patterns.
 *
 * <p>Real-world context (Personal Capital / Empower):
 * When a user opens their dashboard, we fan out to multiple data sources:
 * - Load accounts (10ms)
 * - Load transactions (25ms)
 * - Load investment positions (20ms)
 * - Compute net worth (5ms after positions)
 * - Load budget categories (15ms)
 *
 * <p>Traditional approach: sequential → 75ms total latency
 * <p>With virtual threads: concurrent → ~25ms (limited by slowest call)
 *
 * <p><b>The pinning problem:</b> Virtual threads can get "pinned" to their carrier
 * thread when they enter a {@code synchronized} block while blocking. The JDK
 * team is working on fixing this (JEP 491 in Java 24). For now: prefer
 * {@code ReentrantLock} over {@code synchronized} in virtual-thread-heavy code.
 *
 * <p><b>JDBC connection pools with virtual threads:</b>
 * Using HikariCP with virtual threads requires limiting pool size and using
 * {@code connectionTimeout} as backpressure. Otherwise virtual threads will flood
 * the DB with connections beyond its capacity. Recommended: set pool size equal
 * to the database's max connections.
 */
@Component
@Slf4j
public class DatabaseConcurrencyDemo {

    public record QueryResult(String queryName, long latencyMs, String data, boolean isVirtual) {}

    public record FanOutResult(
        String approach,
        long totalMs,
        List<QueryResult> queries,
        String note
    ) {}

    /**
     * Simulates loading a financial dashboard by running N queries concurrently.
     * Compares sequential, platform thread pool, and virtual thread approaches.
     */
    public List<FanOutResult> runDashboardLoad(String userId) throws InterruptedException {
        List<FanOutResult> results = new ArrayList<>();

        // 1. Sequential (baseline — worst case)
        results.add(runSequential(userId));

        // 2. Platform threads — fixed pool
        results.add(runWithExecutor(userId, "Platform threads (pool=10)",
            Executors.newFixedThreadPool(10)));

        // 3. Virtual threads
        results.add(runWithExecutor(userId, "Virtual threads",
            Executors.newVirtualThreadPerTaskExecutor()));

        return results;
    }

    private FanOutResult runSequential(String userId) {
        long start = System.currentTimeMillis();
        List<QueryResult> queries = new ArrayList<>();

        for (var query : dashboardQueries(userId)) {
            queries.add(executeQuery(query.name(), query.delayMs()));
        }

        long totalMs = System.currentTimeMillis() - start;
        return new FanOutResult("Sequential", totalMs, queries,
            "Total = sum of all query latencies. Blocks on each call.");
    }

    private FanOutResult runWithExecutor(String userId, String label, ExecutorService executor) throws InterruptedException {
        long start = System.currentTimeMillis();
        List<QueryResult> results = new CopyOnWriteArrayList<>();
        CountDownLatch latch = new CountDownLatch(dashboardQueries(userId).size());

        try (executor) {
            for (var query : dashboardQueries(userId)) {
                executor.submit(() -> {
                    results.add(executeQuery(query.name(), query.delayMs()));
                    latch.countDown();
                });
            }
            latch.await(10, TimeUnit.SECONDS);
        }

        long totalMs = System.currentTimeMillis() - start;
        String note = label.contains("Virtual")
            ? "Total ≈ max(query latencies). All queries run concurrently without blocking carrier threads."
            : "Total ≈ max(query latencies) when pool ≥ query count. Pool starvation occurs when tasks > pool size.";

        return new FanOutResult(label, totalMs, results, note);
    }

    private QueryResult executeQuery(String name, int delayMs) {
        long t0 = System.currentTimeMillis();
        try { Thread.sleep(delayMs); } // simulate DB round-trip
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        return new QueryResult(name, System.currentTimeMillis() - t0,
            "data-" + name, Thread.currentThread().isVirtual());
    }

    /**
     * Simulates the pinning problem — what happens when synchronized is used
     * with a blocking call inside a virtual thread.
     */
    public record PinningDemo(
        String description,
        long withSynchronizedMs,
        long withReentrantLockMs,
        String explanation
    ) {}

    public PinningDemo demonstratePinning(int threads) throws InterruptedException {
        int ioDelayMs = 20;

        // Approach 1: synchronized + blocking (causes pinning)
        long syncMs = runWithSynchronized(threads, ioDelayMs);

        // Approach 2: ReentrantLock + blocking (no pinning)
        long lockMs = runWithReentrantLock(threads, ioDelayMs);

        return new PinningDemo(
            "Virtual threads: synchronized vs ReentrantLock with blocking I/O",
            syncMs,
            lockMs,
            "synchronized pins the virtual thread to its carrier during the sleep, " +
                "consuming a platform thread. ReentrantLock allows the virtual thread to " +
                "unmount, freeing the carrier for other work. " +
                "Fix: replace synchronized with ReentrantLock in I/O-heavy virtual thread code. " +
                "JEP 491 (Java 24) will fix this in the JDK itself."
        );
    }

    private final Object syncLock = new Object();
    private final java.util.concurrent.locks.ReentrantLock reentrantLock = new java.util.concurrent.locks.ReentrantLock();

    private long runWithSynchronized(int threads, int ioDelayMs) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(threads);
        long start = System.currentTimeMillis();
        for (int i = 0; i < threads; i++) {
            Thread.ofVirtual().start(() -> {
                synchronized (syncLock) {       // ← pins virtual thread to carrier
                    try { Thread.sleep(ioDelayMs); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                }
                latch.countDown();
            });
        }
        latch.await(30, TimeUnit.SECONDS);
        return System.currentTimeMillis() - start;
    }

    private long runWithReentrantLock(int threads, int ioDelayMs) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(threads);
        long start = System.currentTimeMillis();
        for (int i = 0; i < threads; i++) {
            Thread.ofVirtual().start(() -> {
                reentrantLock.lock();           // ← does NOT pin; virtual thread unmounts during sleep
                try { Thread.sleep(ioDelayMs); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                finally {
                    reentrantLock.unlock();
                    latch.countDown();
                }
            });
        }
        latch.await(30, TimeUnit.SECONDS);
        return System.currentTimeMillis() - start;
    }

    // ─── Private ──────────────────────────────────────────────────────────────

    record Query(String name, int delayMs) {}

    private List<Query> dashboardQueries(String userId) {
        return List.of(
            new Query("load_accounts",      10),
            new Query("load_transactions",  25),
            new Query("load_investments",   20),
            new Query("compute_net_worth",   5),
            new Query("load_budget",        15),
            new Query("load_goals",         12)
        );
    }
}
