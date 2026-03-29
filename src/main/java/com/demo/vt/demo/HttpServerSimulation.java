package com.demo.vt.demo;

import com.demo.vt.model.TaskResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.*;
import java.util.stream.IntStream;

/**
 * Simulates a high-concurrency HTTP server scenario.
 *
 * <p>Models the classic problem at scale:
 * <ul>
 *   <li>Each incoming request calls a downstream service (simulated with sleep)</li>
 *   <li>Under high load, platform threads exhaust the pool → requests queue up</li>
 *   <li>Virtual threads handle 10,000+ concurrent requests without a pool</li>
 * </ul>
 *
 * <p><b>Spring Boot 3.2 integration:</b> With {@code spring.threads.virtual.enabled=true},
 * each HTTP request to this Spring app already runs on a virtual thread. This class
 * demonstrates the underlying mechanism explicitly.
 *
 * <p><b>The Personal Capital / Empower pattern:</b> Dashboard loads N data sources
 * concurrently (net worth, investments, budget, transactions). Each call blocks on I/O.
 * Virtual threads make these fan-outs trivially cheap.
 */
@Component
@Slf4j
public class HttpServerSimulation {

    public record SimulationResult(
        String mode,
        int concurrentRequests,
        int downstreamLatencyMs,
        long totalMs,
        double throughputRps,
        List<String> sampleThreadNames
    ) {}

    /**
     * Simulates N concurrent HTTP requests each calling a downstream service.
     * Returns results for virtual thread vs fixed platform pool comparison.
     */
    public List<SimulationResult> runSimulation(int concurrentRequests, int downstreamLatencyMs) {
        return List.of(
            simulate("Platform — fixed pool (200)", concurrentRequests, downstreamLatencyMs,
                Executors.newFixedThreadPool(200)),
            simulate("Virtual threads — one per request", concurrentRequests, downstreamLatencyMs,
                Executors.newVirtualThreadPerTaskExecutor())
        );
    }

    private SimulationResult simulate(String mode, int n, int delayMs, ExecutorService executor) {
        List<TaskResult> results = new CopyOnWriteArrayList<>();
        long start = System.currentTimeMillis();

        try (executor) {
            List<Future<TaskResult>> futures = IntStream.range(0, n)
                .mapToObj(i -> executor.submit(() -> handleRequest(i, delayMs)))
                .toList();

            for (Future<TaskResult> f : futures) {
                try { results.add(f.get(60, TimeUnit.SECONDS)); }
                catch (Exception e) { log.warn("Request {} failed: {}", e.getMessage()); }
            }
        }

        long totalMs = System.currentTimeMillis() - start;
        double throughput = n / (totalMs / 1000.0);

        List<String> sampleNames = results.stream()
            .limit(3)
            .map(TaskResult::getThreadName)
            .toList();

        log.info("[{}] {} requests in {}ms ({:.0f} rps)", mode, n, totalMs, throughput);
        return new SimulationResult(mode, n, delayMs, totalMs, throughput, sampleNames);
    }

    private TaskResult handleRequest(int requestId, int downstreamLatencyMs) {
        Thread current = Thread.currentThread();
        long t0 = System.currentTimeMillis();

        // Simulate calling downstream service (DB, external API, etc.)
        try { Thread.sleep(downstreamLatencyMs); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }

        return TaskResult.builder()
            .taskId(requestId)
            .threadName(current.getName())
            .isVirtual(current.isVirtual())
            .latencyMs(System.currentTimeMillis() - t0)
            .payload("response-" + requestId)
            .completedAt(Instant.now())
            .build();
    }
}
