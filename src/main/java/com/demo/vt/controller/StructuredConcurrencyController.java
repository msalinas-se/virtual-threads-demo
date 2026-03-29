package com.demo.vt.controller;

import com.demo.vt.demo.StructuredConcurrencyDemo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST endpoints demonstrating all four Structured Concurrency patterns.
 *
 * <p>Each endpoint maps to a real-world fintech use case from Personal Capital / Empower.
 */
@RestController
@RequestMapping("/structured")
@RequiredArgsConstructor
@Slf4j
public class StructuredConcurrencyController {

    private final StructuredConcurrencyDemo demo;

    /**
     * Pattern 1: ShutdownOnFailure — load dashboard, cancel all on any failure.
     *
     * GET /structured/dashboard?userId=user-123
     *
     * Try with a valid userId — all services succeed in ~30ms.
     * Modify StructuredConcurrencyDemo.fetchAccounts to throw to see cancellation.
     */
    @GetMapping("/dashboard")
    public Map<String, Object> loadDashboard(
            @RequestParam(defaultValue = "user-123") String userId) throws Exception {
        var data = demo.loadDashboard(userId);
        return Map.of(
            "pattern", "ShutdownOnFailure — cancel all if any fails",
            "userId", data.userId(),
            "accounts", data.accounts(),
            "transactions", data.transactions(),
            "netWorth", data.netWorth(),
            "totalMs", data.totalMs(),
            "note", "All 3 services ran concurrently. Total ≈ slowest service (transactions: 30ms), not sum (75ms)."
        );
    }

    /**
     * Pattern 2: ShutdownOnSuccess — race multiple price feeds, return first.
     *
     * GET /structured/price?symbol=AAPL
     *
     * Refinitiv (50ms) typically wins over Bloomberg (80ms) and IEX (120ms).
     * The other two are cancelled immediately after the first responds.
     */
    @GetMapping("/price")
    public Map<String, Object> fetchPrice(
            @RequestParam(defaultValue = "AAPL") String symbol) throws Exception {
        var result = demo.fetchFirstAvailablePrice(symbol);
        return Map.of(
            "pattern", "ShutdownOnSuccess — first wins, others cancelled",
            "symbol", symbol,
            "price", result.price(),
            "winningFeed", result.feed(),
            "feedLatencyMs", result.latencyMs(),
            "note", "Two other feeds were cancelled as soon as this one responded."
        );
    }

    /**
     * Pattern 3: Deadline / Timeout — hard cutoff, all tasks cancelled at deadline.
     *
     * GET /structured/profile?userId=user-123&deadlineMs=50
     *
     * Try deadlineMs=5 to trigger a TimeoutException (services need ~15ms+).
     */
    @GetMapping("/profile")
    public Map<String, Object> loadProfile(
            @RequestParam(defaultValue = "user-123") String userId,
            @RequestParam(defaultValue = "100")      long deadlineMs) throws Exception {
        var profile = demo.loadUserProfileWithDeadline(userId, deadlineMs);
        return Map.of(
            "pattern", "joinUntil(deadline) — cancel all at hard cutoff",
            "userId", profile.userId(),
            "name", profile.name(),
            "accounts", profile.accounts(),
            "preferences", profile.preferences(),
            "deadlineMs", deadlineMs
        );
    }

    /**
     * Pattern 4: Nested Scopes — load multiple accounts, each with inner scope.
     *
     * GET /structured/investments?accountIds=acct-001,acct-002,acct-003
     */
    @GetMapping("/investments")
    public Map<String, Object> loadInvestments(
            @RequestParam(defaultValue = "acct-001,acct-002,acct-003") String accountIds) throws Exception {
        List<String> ids = List.of(accountIds.split(","));
        var summaries = demo.loadAllInvestments(ids);
        return Map.of(
            "pattern", "Nested StructuredTaskScope — outer scope + inner scope per account",
            "accountCount", summaries.size(),
            "accounts", summaries,
            "note", "Cancellation is hierarchical: cancelling the outer scope cancels all inner scopes."
        );
    }

    // ─── Error handling ───────────────────────────────────────────────────────

    @ExceptionHandler(java.util.concurrent.TimeoutException.class)
    @ResponseStatus(HttpStatus.GATEWAY_TIMEOUT)
    public ProblemDetail handleTimeout(java.util.concurrent.TimeoutException e) {
        ProblemDetail pd = ProblemDetail.forStatus(HttpStatus.GATEWAY_TIMEOUT);
        pd.setTitle("Structured Concurrency Deadline Exceeded");
        pd.setDetail("One or more subtasks did not complete within the deadline. All tasks were cancelled.");
        return pd;
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ProblemDetail handleException(Exception e) {
        log.error("Structured concurrency error", e);
        ProblemDetail pd = ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        pd.setTitle("Subtask Failed");
        pd.setDetail(e.getMessage());
        return pd;
    }
}
