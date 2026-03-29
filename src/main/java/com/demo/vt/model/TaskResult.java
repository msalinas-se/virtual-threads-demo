package com.demo.vt.model;

import lombok.Builder;
import lombok.Getter;

import java.time.Instant;

/** Result from a single simulated task (DB query, HTTP call, etc.) */
@Getter
@Builder
public class TaskResult {
    private final int taskId;
    private final String threadName;
    private final boolean isVirtual;
    private final long latencyMs;
    private final String payload;
    private final Instant completedAt;

    public boolean isVirtualThread() { return isVirtual; }
}
