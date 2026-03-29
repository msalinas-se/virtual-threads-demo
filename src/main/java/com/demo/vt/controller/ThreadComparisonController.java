package com.demo.vt.controller;

import com.demo.vt.demo.*;
import com.demo.vt.model.ComparisonResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST API for quick (non-JMH) thread comparison demos.
 *
 * <p>These endpoints run live comparisons with real timing — useful for demos
 * and understanding the concept without JMH overhead. For rigorous benchmarks,
 * use {@link BenchmarkRunner} (JMH eliminates JIT warmup and timing noise).
 */
@RestController
@RequestMapping("/threads")
@RequiredArgsConstructor
@Slf4j
public class ThreadComparisonController {

    private final ThreadComparisonService comparisonService;
    private final HttpServerSimulation httpSimulation;
    private final DatabaseConcurrencyDemo dbDemo;
    private final FileProcessingDemo fileDemo;

    // ─── Quick comparison ─────────────────────────────────────────────────────

    /**
     * Compare virtual vs platform threads on I/O-bound tasks.
     *
     * GET /threads/compare?tasks=1000&ioDelayMs=10&poolSize=200
     */
    @GetMapping("/compare")
    public Map<String, Object> compare(
            @RequestParam(defaultValue = "1000") int tasks,
            @RequestParam(defaultValue = "10")   int ioDelayMs,
            @RequestParam(defaultValue = "200")  int poolSize) {

        log.info("[DEMO] compare tasks={} ioDelayMs={} poolSize={}", tasks, ioDelayMs, poolSize);
        ComparisonResult result = comparisonService.compare(tasks, ioDelayMs, poolSize);
        return result.toMap();
    }

    // ─── Memory comparison ────────────────────────────────────────────────────

    /**
     * Compare heap/stack usage of N platform threads vs N virtual threads.
     *
     * GET /threads/memory?count=1000
     *
     * Key insight: platform thread stacks are off-heap (native memory).
     * Virtual thread stacks grow on-heap. At 10,000 threads:
     * - Platform: ~2.5GB native (often hits OS limits)
     * - Virtual:  ~20MB heap
     */
    @GetMapping("/memory")
    public Map<String, Object> memoryComparison(@RequestParam(defaultValue = "500") int count)
            throws InterruptedException {
        var result = comparisonService.memoryComparison(count);
        return Map.of(
            "threadCount", result.threadCount(),
            "platformThreads", Map.of("heapKb", result.platformHeapKb()),
            "virtualThreads", Map.of("heapKb", result.virtualHeapKb()),
            "analysis", result.analysis()
        );
    }

    // ─── HTTP server simulation ───────────────────────────────────────────────

    /**
     * Simulate N concurrent HTTP requests calling a downstream service.
     *
     * GET /threads/http-simulation?requests=1000&downstreamMs=30
     */
    @GetMapping("/http-simulation")
    public List<HttpServerSimulation.SimulationResult> httpSimulation(
            @RequestParam(defaultValue = "500")  int requests,
            @RequestParam(defaultValue = "30")   int downstreamMs) {
        return httpSimulation.runSimulation(requests, downstreamMs);
    }

    // ─── Database fan-out ─────────────────────────────────────────────────────

    /**
     * Demonstrate concurrent DB query fan-out for a financial dashboard.
     * Shows sequential vs platform pool vs virtual threads.
     *
     * GET /threads/db-fanout?userId=user-123
     */
    @GetMapping("/db-fanout")
    public List<DatabaseConcurrencyDemo.FanOutResult> dbFanOut(
            @RequestParam(defaultValue = "user-123") String userId) throws InterruptedException {
        return dbDemo.runDashboardLoad(userId);
    }

    // ─── Pinning demonstration ────────────────────────────────────────────────

    /**
     * Show the synchronized vs ReentrantLock performance difference with virtual threads.
     * Demonstrates the "pinning" problem and how to avoid it.
     *
     * GET /threads/pinning?threads=100
     */
    @GetMapping("/pinning")
    public DatabaseConcurrencyDemo.PinningDemo pinningDemo(
            @RequestParam(defaultValue = "50") int threads) throws InterruptedException {
        return dbDemo.demonstratePinning(threads);
    }

    // ─── File processing ──────────────────────────────────────────────────────

    /**
     * Compare virtual threads vs platform threads for file processing.
     * Shows I/O-bound (winner: virtual) vs CPU-bound (no difference).
     *
     * GET /threads/file-processing?fileCount=200
     */
    @GetMapping("/file-processing")
    public List<FileProcessingDemo.ProcessingResult> fileProcessing(
            @RequestParam(defaultValue = "200") int fileCount) throws InterruptedException {
        return fileDemo.runComparison(fileCount);
    }

    // ─── Thread info ──────────────────────────────────────────────────────────

    /**
     * Shows details about the current request handler thread.
     * With spring.threads.virtual.enabled=true, this should show isVirtual=true.
     *
     * GET /threads/current
     */
    @GetMapping("/current")
    public Map<String, Object> currentThread() {
        Thread t = Thread.currentThread();
        return Map.of(
            "name", t.getName(),
            "isVirtual", t.isVirtual(),
            "threadId", t.threadId(),
            "state", t.getState().name(),
            "note", t.isVirtual()
                ? "This request is handled by a virtual thread (Spring Boot 3.2+ with spring.threads.virtual.enabled=true)"
                : "This request is handled by a platform thread. Set spring.threads.virtual.enabled=true to enable virtual threads."
        );
    }
}
