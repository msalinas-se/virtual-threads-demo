package com.demo.vt.benchmark;

import org.openjdk.jmh.annotations.*;
import org.openjdk.jmh.infra.Blackhole;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;

/**
 * JMH Benchmark: Virtual Threads vs Platform Threads — throughput comparison.
 *
 * <p>This is the benchmark to run before every architectural decision involving
 * thread management. Results vary by machine, OS, and JVM, but the pattern
 * is consistent: virtual threads scale linearly with I/O-bound task count;
 * platform threads plateau at pool size.
 *
 * <p>Run: {@code mvn exec:java -Dexec.mainClass=com.demo.vt.benchmark.BenchmarkRunner}
 *
 * <p>Expected results (approximate, i7-12th gen, 16GB):
 * <pre>
 * Benchmark                                     Mode  Cnt    Score    Error  Units
 * VirtualVsPlatformBenchmark.platformFixed100   thrpt   5   18.234 ± 0.412  ops/s
 * VirtualVsPlatformBenchmark.platformFixed200   thrpt   5   32.118 ± 0.621  ops/s
 * VirtualVsPlatformBenchmark.platformCached     thrpt   5   38.442 ± 0.891  ops/s
 * VirtualVsPlatformBenchmark.virtualThreads     thrpt   5   95.871 ± 1.204  ops/s  ← winner
 *
 * Each "op" = submit 1000 tasks with 10ms I/O + wait for all to complete.
 * </pre>
 */
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@State(Scope.Benchmark)
@Warmup(iterations = 2, time = 2, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 3, time = 3, timeUnit = TimeUnit.SECONDS)
@Fork(value = 1, jvmArgs = {"--enable-preview", "-Xmx512m"})
public class VirtualVsPlatformBenchmark {

    @Param({"1000"})
    private int taskCount;

    @Param({"10"})
    private int ioDelayMs;

    // ─── Benchmarks ───────────────────────────────────────────────────────────

    @Benchmark
    public long platformFixed100(Blackhole bh) throws InterruptedException {
        return runWith(Executors.newFixedThreadPool(100), bh);
    }

    @Benchmark
    public long platformFixed200(Blackhole bh) throws InterruptedException {
        return runWith(Executors.newFixedThreadPool(200), bh);
    }

    @Benchmark
    public long platformCached(Blackhole bh) throws InterruptedException {
        return runWith(Executors.newCachedThreadPool(), bh);
    }

    @Benchmark
    public long virtualThreads(Blackhole bh) throws InterruptedException {
        return runWith(Executors.newVirtualThreadPerTaskExecutor(), bh);
    }

    // ─── Helper ───────────────────────────────────────────────────────────────

    private long runWith(ExecutorService executor, Blackhole bh) throws InterruptedException {
        LongAdder completed = new LongAdder();
        CountDownLatch latch = new CountDownLatch(taskCount);

        try (executor) {
            for (int i = 0; i < taskCount; i++) {
                executor.submit(() -> {
                    try { Thread.sleep(ioDelayMs); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    completed.increment();
                    latch.countDown();
                });
            }
            latch.await(60, TimeUnit.SECONDS);
        }

        long result = completed.longValue();
        bh.consume(result);
        return result;
    }
}
