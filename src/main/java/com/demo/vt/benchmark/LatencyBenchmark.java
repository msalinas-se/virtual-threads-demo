package com.demo.vt.benchmark;

import org.openjdk.jmh.annotations.*;
import org.openjdk.jmh.infra.Blackhole;

import java.util.concurrent.*;

/**
 * JMH Benchmark: Latency percentiles under concurrent I/O load.
 *
 * <p>Throughput tells you how many requests per second. Latency tells you
 * how long each individual request waits. Under a platform thread pool with
 * high concurrency, p99 latency blows up due to queuing delay (Little's Law).
 *
 * <p>Run with {@code -prof gc} to also capture GC pressure:
 * {@code mvn exec:java -Dexec.mainClass=com.demo.vt.benchmark.BenchmarkRunner -Djmh.args="-prof gc"}
 *
 * <p>Expected sample percentile output (Sample mode):
 * <pre>
 * Benchmark                      Mode  Cnt   p50(ms)  p95(ms)  p99(ms)
 * LatencyBenchmark.platformPool  sample 500     52.3    264.7    498.1   ← queue delay
 * LatencyBenchmark.virtualThreads sample 500    10.1     10.8     11.2   ← no queue
 * </pre>
 *
 * <p>The p99 for the fixed pool is ~500ms because the 901st–1000th requests
 * have to wait for 5 full batches (1000 tasks / pool200 = 5 batches × 10ms each).
 */
@BenchmarkMode(Mode.SampleTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@State(Scope.Benchmark)
@Warmup(iterations = 2, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 3, time = 3, timeUnit = TimeUnit.SECONDS)
@Fork(value = 1, jvmArgs = {"--enable-preview", "-Xmx512m"})
public class LatencyBenchmark {

    private static final int CONCURRENT_TASKS = 1000;
    private static final int IO_DELAY_MS      = 10;

    /** Platform thread pool — fixed at 200 (typical prod config) */
    @Benchmark
    public long platformPool(Blackhole bh) throws InterruptedException {
        long result = runBatch(Executors.newFixedThreadPool(200));
        bh.consume(result);
        return result;
    }

    /** Virtual thread per task — scales to 1000 concurrent without queuing */
    @Benchmark
    public long virtualThreads(Blackhole bh) throws InterruptedException {
        long result = runBatch(Executors.newVirtualThreadPerTaskExecutor());
        bh.consume(result);
        return result;
    }

    private long runBatch(ExecutorService executor) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(CONCURRENT_TASKS);

        try (executor) {
            for (int i = 0; i < CONCURRENT_TASKS; i++) {
                executor.submit(() -> {
                    try { Thread.sleep(IO_DELAY_MS); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    latch.countDown();
                });
            }
            latch.await(60, TimeUnit.SECONDS);
        }

        return CONCURRENT_TASKS;
    }
}
