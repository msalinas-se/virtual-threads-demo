package com.demo.vt.demo;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/**
 * Structured Concurrency demos — Java 21 preview feature (JEP 453).
 *
 * <p>Structured Concurrency treats a group of concurrent tasks as a single unit of work.
 * It solves three problems that plague raw ExecutorService usage:
 *
 * <ol>
 *   <li><b>Leak prevention:</b> If the parent scope completes/fails, all subtasks are cancelled.
 *       No orphaned threads running after the caller returns.</li>
 *   <li><b>Error propagation:</b> If any subtask fails, the error propagates to the scope
 *       — you don't need to manually check Future.get() for exceptions.</li>
 *   <li><b>Cancellation:</b> {@code ShutdownOnFailure} cancels remaining subtasks on first
 *       failure. {@code ShutdownOnSuccess} cancels on first success (race pattern).</li>
 * </ol>
 *
 * <p>Enable with {@code --enable-preview} on Java 21.
 * Becomes a standard feature in Java 25 (JEP 505).
 *
 * <p><b>Comparison with CompletableFuture:</b>
 * {@code CompletableFuture.allOf()} doesn't cancel remaining futures on failure.
 * {@code StructuredTaskScope.ShutdownOnFailure} does — and the code reads like
 * sequential code with explicit structure.
 */
@Component
@Slf4j
public class StructuredConcurrencyDemo {

    // ─── Pattern 1: ShutdownOnFailure — Fan-out, fail fast ────────────────────

    /**
     * Loads a complete financial dashboard in parallel.
     * If ANY service fails, all others are cancelled immediately.
     *
     * <p>Use case: dashboard load where partial data is useless.
     * If the account service is down, don't waste time waiting for transactions.
     */
    public record DashboardData(
        String userId,
        String accounts,
        String transactions,
        String netWorth,
        long totalMs
    ) {}

    public DashboardData loadDashboard(String userId) throws Exception {
        long start = System.currentTimeMillis();

        try (var scope = new StructuredTaskScope.ShutdownOnFailure()) {
            StructuredTaskScope.Subtask<String> accounts     = scope.fork(() -> fetchAccounts(userId));
            StructuredTaskScope.Subtask<String> transactions = scope.fork(() -> fetchTransactions(userId));
            StructuredTaskScope.Subtask<String> netWorth     = scope.fork(() -> fetchNetWorth(userId));

            // Wait for ALL to complete, or CANCEL ALL if any fails
            scope.join()           // blocks until all done or scope shutdown
                 .throwIfFailed(); // re-throws the first exception if any subtask failed

            return new DashboardData(
                userId,
                accounts.get(),
                transactions.get(),
                netWorth.get(),
                System.currentTimeMillis() - start
            );
        }
        // StructuredTaskScope is AutoCloseable — guarantees all threads are done on exit
    }

    // ─── Pattern 2: ShutdownOnSuccess — Race, first wins ─────────────────────

    /**
     * Queries multiple price feeds and returns the first successful response.
     * All losers are cancelled when the first winner responds.
     *
     * <p>Use case: redundant service calls where any response is acceptable
     * (price feeds, CDN fallbacks, multi-region DB reads).
     */
    public record PriceResult(String feed, double price, long latencyMs) {}

    public PriceResult fetchFirstAvailablePrice(String symbol) throws Exception {
        try (var scope = new StructuredTaskScope.ShutdownOnSuccess<PriceResult>()) {
            scope.fork(() -> queryPriceFeed("Bloomberg",  symbol, 80));
            scope.fork(() -> queryPriceFeed("Refinitiv",  symbol, 50)); // usually fastest
            scope.fork(() -> queryPriceFeed("IEX Cloud",  symbol, 120));

            scope.join(); // returns as soon as ONE subtask succeeds; cancels the rest
            return scope.result(); // the winning result
        }
    }

    // ─── Pattern 3: Deadline / Timeout ────────────────────────────────────────

    /**
     * Loads user profile with a hard deadline. Any subtask still running at
     * the deadline is cancelled — caller gets a TimeoutException.
     *
     * <p>Unlike {@code Future.get(timeout)}, the cancelled tasks are actually
     * interrupted, not just ignored.
     */
    public record UserProfile(String userId, String name, String accounts, String preferences) {}

    public UserProfile loadUserProfileWithDeadline(String userId, long deadlineMs) throws Exception {
        Instant deadline = Instant.now().plusMillis(deadlineMs);

        try (var scope = new StructuredTaskScope.ShutdownOnFailure()) {
            var name        = scope.fork(() -> fetchUserName(userId));
            var accounts    = scope.fork(() -> fetchAccounts(userId));
            var preferences = scope.fork(() -> fetchPreferences(userId));

            scope.joinUntil(deadline)  // hard deadline — throws TimeoutException if exceeded
                 .throwIfFailed();

            return new UserProfile(userId, name.get(), accounts.get(), preferences.get());
        }
    }

    // ─── Pattern 4: Nested Scopes ─────────────────────────────────────────────

    /**
     * Demonstrates nested structured concurrency.
     * Each investment account's details are loaded in a nested scope.
     * The outer scope aggregates all accounts.
     *
     * <p>Key property: if the outer scope is cancelled, ALL nested scopes
     * (and their threads) are cancelled too. No leaks at any level.
     */
    public record InvestmentSummary(String accountId, double totalValue, List<String> positions) {}

    public List<InvestmentSummary> loadAllInvestments(List<String> accountIds) throws Exception {
        List<InvestmentSummary> results = new CopyOnWriteArrayList<>();

        try (var outerScope = new StructuredTaskScope.ShutdownOnFailure()) {
            for (String accountId : accountIds) {
                outerScope.fork(() -> {
                    // Inner scope: load positions and compute value concurrently
                    try (var innerScope = new StructuredTaskScope.ShutdownOnFailure()) {
                        var positions = innerScope.fork(() -> fetchPositions(accountId));
                        var value     = innerScope.fork(() -> computeValue(accountId));

                        innerScope.join().throwIfFailed();

                        results.add(new InvestmentSummary(accountId, value.get(), positions.get()));
                    }
                    return null;
                });
            }
            outerScope.join().throwIfFailed();
        }

        return results;
    }

    // ─── Simulated Services ───────────────────────────────────────────────────

    private String fetchAccounts(String userId) throws InterruptedException {
        Thread.sleep(20);
        return "accounts-" + userId + " [checking, savings, brokerage]";
    }

    private String fetchTransactions(String userId) throws InterruptedException {
        Thread.sleep(30);
        return "transactions-" + userId + " [last 90 days, 247 items]";
    }

    private String fetchNetWorth(String userId) throws InterruptedException {
        Thread.sleep(25);
        return "net-worth-" + userId + " [$1,247,832]";
    }

    private String fetchUserName(String userId) throws InterruptedException {
        Thread.sleep(10);
        return "User-" + userId;
    }

    private String fetchPreferences(String userId) throws InterruptedException {
        Thread.sleep(15);
        return "prefs-" + userId + " [dark-mode, USD, notifications-on]";
    }

    private PriceResult queryPriceFeed(String feed, String symbol, int latencyMs) throws InterruptedException {
        Thread.sleep(latencyMs);
        double price = 150.0 + new Random().nextDouble() * 5;
        return new PriceResult(feed, price, latencyMs);
    }

    private List<String> fetchPositions(String accountId) throws InterruptedException {
        Thread.sleep(20);
        return List.of("AAPL", "MSFT", "NVDA");
    }

    private double computeValue(String accountId) throws InterruptedException {
        Thread.sleep(15);
        return 100_000.0 + new Random().nextDouble() * 50_000;
    }
}
