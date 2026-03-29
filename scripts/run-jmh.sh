#!/usr/bin/env bash
# ─── Run JMH Benchmarks ───────────────────────────────────────────────────────
# Builds the fat JAR and runs the selected benchmark suite.
#
# Usage:
#   ./scripts/run-jmh.sh              — full suite (~10 min)
#   ./scripts/run-jmh.sh quick        — reduced iterations (~2 min)
#   ./scripts/run-jmh.sh throughput   — VirtualVsPlatformBenchmark only
#   ./scripts/run-jmh.sh latency      — LatencyBenchmark only
#   ./scripts/run-jmh.sh memory       — MemoryBenchmark only
#
# Results:
#   benchmark-results.json    — raw JMH output
#   Visualize at: https://jmh.morethan.io (drag & drop)

set -e

BENCHMARK=${1:-"full"}
JAR="target/virtual-threads-demo-1.0.0.jar"

echo "════════════════════════════════════════════════════════════"
echo "  Virtual Threads JMH Benchmark Suite"
echo "  mode: ${BENCHMARK}"
echo "════════════════════════════════════════════════════════════"

# Build if JAR doesn't exist or is stale
if [ ! -f "$JAR" ] || [ "$(find src -newer "$JAR" -name '*.java' | head -1)" != "" ]; then
    echo "Building fat JAR..."
    mvn package -DskipTests -q
    echo "Build complete."
fi

echo ""
echo "Running benchmarks... (JVM warmup takes a moment)"
echo ""

java --enable-preview \
     -Xmx512m \
     -cp "${JAR}" \
     com.demo.vt.benchmark.BenchmarkRunner "${BENCHMARK}"

echo ""
echo "════════════════════════════════════════════════════════════"
echo "  Benchmark complete."
echo "  Results: benchmark-results.json"
echo "  Visualize: https://jmh.morethan.io"
echo "════════════════════════════════════════════════════════════"
