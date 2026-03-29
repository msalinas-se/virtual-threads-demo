package com.demo.vt.model;

import lombok.Builder;
import lombok.Getter;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Result of a Virtual Threads vs Platform Threads comparison.
 * Returned by REST endpoints so the numbers are visible immediately without running JMH.
 */
@Getter
@Builder
public class ComparisonResult {

    private final String scenario;
    private final int tasks;
    private final int simulatedIoMs;

    // Platform thread results
    private final long platformFixedPoolMs;
    private final long platformCachedPoolMs;
    private final int platformFixedPoolSize;

    // Virtual thread results
    private final long virtualThreadsMs;

    // Memory snapshots
    private final long platformFixedMemoryKb;
    private final long virtualThreadsMemoryKb;

    // Derived metrics
    public double speedupVsFixed() {
        return (double) platformFixedPoolMs / virtualThreadsMs;
    }

    public String verdict() {
        double speedup = speedupVsFixed();
        if (speedup < 1.1) return "No significant difference (likely CPU-bound or too few tasks)";
        if (speedup < 2.0) return String.format("Virtual threads %.1fx faster (mild I/O benefit)", speedup);
        return String.format("Virtual threads %.1fx faster (significant I/O benefit)", speedup);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("scenario", scenario);
        m.put("config", Map.of("tasks", tasks, "simulatedIoMs", simulatedIoMs));
        m.put("platformThreads", Map.of(
            "fixedPool_" + platformFixedPoolSize, Map.of(
                "totalMs", platformFixedPoolMs,
                "throughput_tps", String.format("%.0f", tasks / (platformFixedPoolMs / 1000.0)),
                "memoryKb", platformFixedMemoryKb
            ),
            "cachedPool", Map.of(
                "totalMs", platformCachedPoolMs,
                "throughput_tps", String.format("%.0f", tasks / (platformCachedPoolMs / 1000.0)),
                "note", "Unlimited threads — memory risk at high concurrency"
            )
        ));
        m.put("virtualThreads", Map.of(
            "totalMs", virtualThreadsMs,
            "throughput_tps", String.format("%.0f", tasks / (virtualThreadsMs / 1000.0)),
            "memoryKb", virtualThreadsMemoryKb
        ));
        m.put("analysis", Map.of(
            "speedupVsFixedPool", String.format("%.2fx", speedupVsFixed()),
            "verdict", verdict(),
            "keyInsight", "Virtual threads block without parking a carrier thread — scheduler mounts another virtual thread instantly"
        ));
        return m;
    }
}
