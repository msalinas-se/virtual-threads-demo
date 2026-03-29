package com.demo.vt.benchmark;

import org.openjdk.jmh.results.format.ResultFormatType;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;

/**
 * JMH entry point — run all benchmarks with sensible defaults.
 *
 * <p>Usage:
 * <pre>
 * # Full benchmark suite (takes ~5-10 min):
 * mvn package -DskipTests
 * java --enable-preview -cp target/virtual-threads-demo-1.0.0.jar \
 *      com.demo.vt.benchmark.BenchmarkRunner
 *
 * # Quick run (reduced iterations, for CI / demo):
 * java --enable-preview -cp target/virtual-threads-demo-1.0.0.jar \
 *      com.demo.vt.benchmark.BenchmarkRunner quick
 *
 * # Specific benchmark:
 * java --enable-preview -cp target/virtual-threads-demo-1.0.0.jar \
 *      com.demo.vt.benchmark.BenchmarkRunner throughput
 * </pre>
 *
 * <p>Results are saved to {@code benchmark-results.json} for visualization.
 */
public class BenchmarkRunner {

    public static void main(String[] args) throws RunnerException {
        boolean quick = args.length > 0 && args[0].equals("quick");
        String filter = args.length > 0 ? benchmarkFilter(args[0]) : ".*Benchmark.*";

        Options opts = new OptionsBuilder()
            .include(filter)
            .warmupIterations(quick ? 1 : 3)
            .warmupTime(TimeValue.seconds(quick ? 1 : 2))
            .measurementIterations(quick ? 2 : 5)
            .measurementTime(TimeValue.seconds(quick ? 2 : 3))
            .forks(1)
            .jvmArgs("--enable-preview", "-Xmx512m")
            .resultFormat(ResultFormatType.JSON)
            .result("benchmark-results.json")
            .shouldDoGC(true)
            .build();

        new Runner(opts).run();
        System.out.println("\nResults saved to: benchmark-results.json");
        System.out.println("View online: https://jmh.morethan.io (drag & drop the JSON file)");
    }

    private static String benchmarkFilter(String arg) {
        return switch (arg) {
            case "throughput" -> "VirtualVsPlatformBenchmark";
            case "latency"    -> "LatencyBenchmark";
            case "memory"     -> "MemoryBenchmark";
            default           -> ".*Benchmark.*";
        };
    }
}
