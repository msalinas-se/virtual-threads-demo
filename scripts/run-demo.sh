#!/usr/bin/env bash
# ─── Virtual Threads REST API Demo ───────────────────────────────────────────
# Runs all demo endpoints and shows results.
# App must be running: mvn spring-boot:run
#
# Usage: ./scripts/run-demo.sh

BASE="http://localhost:8080"

fmt() { python3 -m json.tool 2>/dev/null || cat; }

echo "════════════════════════════════════════════════════════════"
echo "  Virtual Threads Demo — REST API Walkthrough"
echo "════════════════════════════════════════════════════════════"

echo ""
echo "── 1. Current request thread (should be virtual) ────────────"
curl -s "${BASE}/threads/current" | fmt

echo ""
echo "── 2. Throughput comparison: 1000 tasks, 10ms I/O ───────────"
echo "   (Virtual threads vs fixed pool 200 vs cached pool)"
curl -s "${BASE}/threads/compare?tasks=1000&ioDelayMs=10&poolSize=200" | fmt

echo ""
echo "── 3. Memory: 500 platform vs 500 virtual threads ───────────"
curl -s "${BASE}/threads/memory?count=500" | fmt

echo ""
echo "── 4. HTTP simulation: 500 concurrent requests ──────────────"
curl -s "${BASE}/threads/http-simulation?requests=500&downstreamMs=20" | fmt

echo ""
echo "── 5. DB fan-out: financial dashboard load ──────────────────"
echo "   (Sequential vs platform pool vs virtual threads)"
curl -s "${BASE}/threads/db-fanout?userId=user-456" | fmt

echo ""
echo "── 6. Pinning: synchronized vs ReentrantLock ────────────────"
echo "   (Shows the pinning problem and how to avoid it)"
curl -s "${BASE}/threads/pinning?threads=30" | fmt

echo ""
echo "── 7. File processing: I/O-bound vs CPU-bound ───────────────"
curl -s "${BASE}/threads/file-processing?fileCount=100" | fmt

echo ""
echo "════════════════════════════════════════════════════════════"
echo "  Structured Concurrency Demos"
echo "════════════════════════════════════════════════════════════"

echo ""
echo "── 8. ShutdownOnFailure: dashboard load ─────────────────────"
curl -s "${BASE}/structured/dashboard?userId=user-123" | fmt

echo ""
echo "── 9. ShutdownOnSuccess: first price feed wins ──────────────"
curl -s "${BASE}/structured/price?symbol=AAPL" | fmt

echo ""
echo "── 10. joinUntil: profile with 100ms deadline ───────────────"
curl -s "${BASE}/structured/profile?userId=user-123&deadlineMs=100" | fmt

echo ""
echo "── 11. joinUntil: profile with 5ms deadline (timeout) ───────"
curl -s "${BASE}/structured/profile?userId=user-123&deadlineMs=5" | fmt

echo ""
echo "── 12. Nested scopes: load 3 investment accounts ────────────"
curl -s "${BASE}/structured/investments?accountIds=acct-001,acct-002,acct-003" | fmt

echo ""
echo "Done. Run JMH benchmarks for rigorous numbers: ./scripts/run-jmh.sh quick"
