package com.demo.vt.benchmark;

import org.openjdk.jmh.annotations.*;
import org.openjdk.jmh.infra.Blackhole;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * JMH Benchmark: Memory overhead of platform threads vs virtual threads.
 *
 * <p>Platform thread stack size: configurable via -Xss, default is 256KB–1MB.
 * Virtual thread stack: starts at a few hundred bytes, grows on-heap as needed.
 *
 * <p>Expected results (10,000 threads each blocked on a latch):
 * <pre>
 * Platform threads: ~10,000 × 256KB stack = ~2.5GB (likely OOM at this count)
 * Virtual threads:  ~10,000 × ~2KB heap   = ~20MB
 * </pre>
 *
 * <p>This is why "one thread per request" was infeasible with platform threads
 * at scale, and why virtual threads finally make it practical.
 */
@BenchmarkMode(Mode.SingleShotTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@State(Scope.Benchmark)
@Warmup(iterations = 1)
@Measurement(iterations = 3)
@Fork(value = 1, jvmArgs = {"--enable-preview", "-Xmx2g"})
public class MemoryBenchmark {

    @Param({"1000", "5000", "10000"})
    private int threadCount;

    /**
     * Time to create and park N platform threads.
     * NOTE: fails or is very slow at high threadCount due to OS thread limits.
     */
    @Benchmark
    public void createPlatformThreads(Blackhole bh) throws InterruptedException {
        CountDownLatch start = new CountDownLatch(threadCount);
        CountDownLatch release = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>(threadCount);

        for (int i = 0; i < threadCount; i++) {
            Thread t = new Thread(() -> {
                start.countDown();
                try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
            threads.add(t);
            t.start();
        }

        start.await();
        bh.consume(threads.size());
        release.countDown();
        for (Thread t : threads) t.join(1000);
    }

    /**
     * Time to create and park N virtual threads.
     * Handles 10,000+ easily — same API as platform threads.
     */
    @Benchmark
    public void createVirtualThreads(Blackhole bh) throws InterruptedException {
        CountDownLatch start = new CountDownLatch(threadCount);
        CountDownLatch release = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>(threadCount);

        for (int i = 0; i < threadCount; i++) {
            Thread t = Thread.ofVirtual().start(() -> {
                start.countDown();
                try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
            threads.add(t);
        }

        start.await();
        bh.consume(threads.size());
        release.countDown();
        for (Thread t : threads) t.join(1000);
    }
}
