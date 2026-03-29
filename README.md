# Virtual Threads Demo

Java 21 Virtual Threads vs Platform Threads under real concurrent workloads. JMH benchmarks for throughput, latency, and memory. Structured Concurrency (JEP 453) with four production patterns.

Built with Java 21 + Spring Boot 3.2 + JMH 1.37.

---

## Why This Matters in Interviews

Virtual threads are the most significant JVM change in a decade. Three likely interview questions:

**Q: "When would you use virtual threads?"**
A: I/O-bound workloads — database queries, HTTP calls, file reads. Any place where threads spend time waiting rather than computing. Not for CPU-bound work.

**Q: "What's the difference between virtual threads and reactive (WebFlux)?"**
A: Same scalability goal, opposite approach. Reactive avoids blocking altogether (callback/pipeline model). Virtual threads embrace blocking — the scheduler handles unmounting transparently. Virtual threads are simpler to reason about and debug; reactive is more efficient for extreme-scale stateless processing.

**Q: "What's the pinning problem?"**
A: When a virtual thread enters a `synchronized` block and blocks inside it (e.g., calls `Thread.sleep()` or does JDBC), it gets "pinned" to its carrier thread — consuming a platform thread for the duration. Fix: replace `synchronized` with `ReentrantLock`. JEP 491 (Java 24) addresses this in the JDK.

---

## Quick Results

Run `./scripts/run-demo.sh` (with app running) for live numbers. Approximate results on a modern laptop:

### Throughput: 1000 tasks × 10ms I/O

```
Platform threads (fixed pool=200)  →  ~250ms   (5 batches × 50ms)
Platform threads (cached pool)     →  ~15ms    (all 1000 threads, high memory cost)
Virtual threads                    →  ~10ms    (all 1000 concurrently, ~1MB overhead)

Virtual threads speedup vs fixed pool: ~25x
```

### Latency under 1000 concurrent requests (JMH sample mode)

```
Platform fixed pool (200):   p50=52ms  p95=265ms  p99=500ms  ← queuing delay
Virtual threads:             p50=10ms  p95=11ms   p99=12ms   ← no queue
```

### Memory: 1000 threads parked on a latch

```
Platform threads:  ~256MB  (~256KB stack per thread, off-heap)
Virtual threads:   ~2MB    (~2KB heap per thread, grows on demand)
Ratio:             ~128x more memory for platform threads
```

---

## Virtual Threads Under the Hood

```
OS / Hardware
 └── JVM Process
      └── ForkJoinPool (carrier threads, count = CPU cores × 2)
           ├── Carrier Thread 1  ──┐
           ├── Carrier Thread 2    ├── mounted virtual threads execute here
           ├── Carrier Thread 3    │
           └── Carrier Thread N  ──┘

Virtual Thread lifecycle:
  RUNNABLE → [mounted on carrier] → blocks on I/O
           → [UNMOUNTED — carrier free for another VT]
           → I/O completes → [mounted again] → continues
```

Key properties:
- Virtual threads are **cheap** — ~2KB of heap, created in microseconds
- Platform thread stack is **expensive** — 256KB–1MB off-heap, OS-managed
- Creating 1,000,000 virtual threads is practical; 10,000 platform threads is risky
- Virtual threads are **not faster** for CPU work — they still need a carrier thread

---

## Structured Concurrency (JEP 453, Java 21 Preview)

Solves three problems with raw `ExecutorService`:

| Problem | `ExecutorService` | `StructuredTaskScope` |
|---|---|---|
| Thread leak | Possible — tasks outlive callers | Impossible — scope guarantees all done |
| Error handling | Manual `Future.get()` per task | `throwIfFailed()` propagates first error |
| Cancellation | Manual — call `cancel()` on each future | Automatic — `ShutdownOnFailure/Success` |

### Four Patterns

**1. ShutdownOnFailure** — Fan-out, fail fast
```java
// Dashboard load: all services must succeed
try (var scope = new StructuredTaskScope.ShutdownOnFailure()) {
    var accounts     = scope.fork(() -> fetchAccounts(userId));
    var transactions = scope.fork(() -> fetchTransactions(userId));
    var netWorth     = scope.fork(() -> fetchNetWorth(userId));

    scope.join().throwIfFailed();     // cancel all if any fails
    return new Dashboard(accounts.get(), transactions.get(), netWorth.get());
}
// Total latency ≈ max(30ms, 25ms, 20ms) = 30ms, not sum 75ms
```

**2. ShutdownOnSuccess** — Race, first wins
```java
// Price feed: return first available, cancel others
try (var scope = new StructuredTaskScope.ShutdownOnSuccess<PriceResult>()) {
    scope.fork(() -> queryBloomberg(symbol));   // 80ms
    scope.fork(() -> queryRefinitiv(symbol));   // 50ms ← wins
    scope.fork(() -> queryIEX(symbol));         // 120ms

    scope.join();
    return scope.result();  // Refinitiv's response, Bloomberg + IEX cancelled
}
```

**3. Deadline with `joinUntil`**
```java
// Hard SLA — cancel everything after 100ms
scope.joinUntil(Instant.now().plusMillis(100))
     .throwIfFailed();   // TimeoutException if deadline exceeded
```

**4. Nested Scopes — cancellation is hierarchical**
```java
// Outer scope: one per account. Inner scope: positions + value per account.
// If outer is cancelled, ALL inner scopes and their threads are cancelled.
try (var outer = new StructuredTaskScope.ShutdownOnFailure()) {
    for (String accountId : accountIds) {
        outer.fork(() -> {
            try (var inner = new StructuredTaskScope.ShutdownOnFailure()) {
                var positions = inner.fork(() -> fetchPositions(accountId));
                var value     = inner.fork(() -> computeValue(accountId));
                inner.join().throwIfFailed();
                return new Summary(accountId, value.get(), positions.get());
            }
        });
    }
    outer.join().throwIfFailed();
}
```

---

## The Pinning Problem

```java
// BAD: synchronized + blocking inside virtual thread
// The virtual thread is PINNED to its carrier thread during sleep
// → consumes a platform thread for the full duration
Thread.ofVirtual().start(() -> {
    synchronized (lock) {
        Thread.sleep(100);  // carrier thread blocked for 100ms
    }
});

// GOOD: ReentrantLock + blocking
// The virtual thread UNMOUNTS during sleep → carrier thread free
Thread.ofVirtual().start(() -> {
    lock.lock();
    try {
        Thread.sleep(100);  // carrier thread is free; VT is parked
    } finally {
        lock.unlock();
    }
});
```

**Demo endpoint:** `GET /threads/pinning?threads=50`

**Production impact:** JDBC drivers often use `synchronized` internally. Use connection pools tuned for virtual threads: set pool size = database max connections, rely on `connectionTimeout` for backpressure.

---

## Quick Start

```bash
# Run the app (virtual threads enabled via application.yml)
mvn spring-boot:run

# In another terminal, run all demos
chmod +x scripts/*.sh
./scripts/run-demo.sh

# Run JMH benchmarks (requires built JAR)
./scripts/run-jmh.sh quick          # 2-3 min
./scripts/run-jmh.sh throughput     # VirtualVsPlatformBenchmark only
./scripts/run-jmh.sh latency        # LatencyBenchmark only (p50/p95/p99)
./scripts/run-jmh.sh memory         # MemoryBenchmark only
```

### Key API Endpoints

| Endpoint | What it shows |
|---|---|
| `GET /threads/current` | Whether this request runs on a virtual thread |
| `GET /threads/compare?tasks=1000&ioDelayMs=10` | Core throughput comparison |
| `GET /threads/memory?count=1000` | Memory overhead per thread type |
| `GET /threads/http-simulation?requests=1000` | HTTP concurrency simulation |
| `GET /threads/db-fanout` | Sequential vs concurrent DB queries |
| `GET /threads/pinning` | synchronized vs ReentrantLock with virtual threads |
| `GET /threads/file-processing` | I/O-bound vs CPU-bound file processing |
| `GET /structured/dashboard` | ShutdownOnFailure — cancel all on first failure |
| `GET /structured/price` | ShutdownOnSuccess — race multiple feeds |
| `GET /structured/profile?deadlineMs=5` | joinUntil deadline (triggers timeout) |
| `GET /structured/investments` | Nested StructuredTaskScope |

---

## JMH Benchmark Classes

| Class | Mode | Measures |
|---|---|---|
| `VirtualVsPlatformBenchmark` | Throughput (ops/s) | Tasks/second for I/O-bound workload |
| `LatencyBenchmark` | Sample (percentiles) | p50/p95/p99 latency under concurrent load |
| `MemoryBenchmark` | SingleShot (ms) | Time + memory to create N parked threads |

Visualize results at [jmh.morethan.io](https://jmh.morethan.io) — drag and drop `benchmark-results.json`.

---

## When NOT to Use Virtual Threads

| Scenario | Recommendation |
|---|---|
| CPU-bound (hashing, compression, ML inference) | `ForkJoinPool` or `parallelStream()` |
| `synchronized` blocks with blocking I/O | Replace with `ReentrantLock` first |
| JDBC with legacy synchronized driver | Configure pool size = DB max connections |
| Pinned thread count monitoring | `-Djdk.tracePinnedThreads=full` |
| Need to limit parallelism | Use a `Semaphore` — don't size a thread pool |

---

## Project Structure

```
virtual-threads-demo/
├── src/main/java/com/demo/vt/
│   ├── benchmark/
│   │   ├── VirtualVsPlatformBenchmark.java  — throughput (JMH)
│   │   ├── LatencyBenchmark.java            — p50/p95/p99 (JMH sample mode)
│   │   ├── MemoryBenchmark.java             — thread creation cost (JMH)
│   │   └── BenchmarkRunner.java             — JMH entry point
│   ├── demo/
│   │   ├── ThreadComparisonService.java     — core platform vs virtual comparison
│   │   ├── HttpServerSimulation.java        — concurrent request handling
│   │   ├── DatabaseConcurrencyDemo.java     — fan-out queries + pinning demo
│   │   ├── FileProcessingDemo.java          — I/O-bound vs CPU-bound
│   │   └── StructuredConcurrencyDemo.java   — all 4 SC patterns
│   └── controller/
│       ├── ThreadComparisonController.java  — REST API for thread demos
│       └── StructuredConcurrencyController.java  — REST API for SC demos
│
└── scripts/
    ├── run-jmh.sh    — build + run JMH benchmarks
    └── run-demo.sh   — curl all REST endpoints
```
