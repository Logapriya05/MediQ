package com.mediq.monitoring;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Requests of the last hour, one bucket per minute. Micrometer only knows totals since the start, and storing history
 * is normally the job of Prometheus; this keeps just enough for the dashboard in a few kilobytes of memory.
 * Per instance and lost on restart, like every in-memory metric.
 */
@Component
public class RequestStats {
    static final int MINUTES = 60;
    /** Upper bounds of the latency buckets in ms; slower requests land in one more, open-ended bucket. */
    private static final int[] BOUNDS = {5, 10, 25, 50, 100, 250, 500, 1000, 2500, 5000, 10_000, 30_000};

    /** p95Ms is null when there were no requests. */
    public record Minute(Instant start, long succeeded, long clientErrors, long serverErrors, Long p95Ms) {}
    public record Summary(long succeeded, long clientErrors, long serverErrors, Long p50Ms, Long p95Ms, List<Minute> minutes) {}

    private static final class Bucket {
        final Instant start;
        long succeeded, clientErrors, serverErrors, slowest;
        final long[] latency = new long[BOUNDS.length + 1];

        Bucket(Instant start) { this.start = start; }

        void add(Bucket other) {
            succeeded += other.succeeded;
            clientErrors += other.clientErrors;
            serverErrors += other.serverErrors;
            slowest = Math.max(slowest, other.slowest);
            for (int i = 0; i < latency.length; i++) latency[i] += other.latency[i];
        }

        /** Finds the bucket the quantile falls in, then interpolates inside it (what Prometheus' histogram_quantile does). */
        Long quantile(double q) {
            long total = succeeded + clientErrors + serverErrors;
            if (total == 0) return null;
            double rank = q * total;
            long seen = 0;
            for (int i = 0; i < BOUNDS.length; i++) {
                if (latency[i] > 0 && seen + latency[i] >= rank) {
                    double lower = i == 0 ? 0 : BOUNDS[i - 1];
                    double value = lower + (BOUNDS[i] - lower) * (rank - seen) / latency[i];
                    return Math.min(Math.round(value), slowest);
                }
                seen += latency[i];
            }
            return slowest;
        }
    }

    private final Deque<Bucket> buckets = new ArrayDeque<>();
    private final Clock clock;

    public RequestStats(Clock clock) { this.clock = clock; }

    public synchronized void record(int status, Duration took) {
        Instant minute = currentMinute();
        Bucket b = buckets.peekLast();
        if (b == null || b.start.isBefore(minute)) {
            b = new Bucket(minute);
            buckets.addLast(b);
            while (buckets.size() > MINUTES) buckets.removeFirst();
        }
        if (status >= 500) b.serverErrors++;
        else if (status >= 400) b.clientErrors++;
        else b.succeeded++;
        long ms = took.toMillis();
        int i = 0;
        while (i < BOUNDS.length && ms > BOUNDS[i]) i++;
        b.latency[i]++;
        b.slowest = Math.max(b.slowest, ms);
    }

    /** Always 60 minutes, oldest first; quiet minutes are zero. */
    public synchronized Summary lastHour() {
        Instant now = currentMinute();
        Bucket total = new Bucket(now);
        List<Minute> minutes = new ArrayList<>(MINUTES);
        for (int ago = MINUTES - 1; ago >= 0; ago--) {
            Instant start = now.minus(ago, ChronoUnit.MINUTES);
            Bucket b = buckets.stream().filter(x -> x.start.equals(start)).findFirst().orElseGet(() -> new Bucket(start));
            total.add(b);
            minutes.add(new Minute(start, b.succeeded, b.clientErrors, b.serverErrors, b.quantile(0.95)));
        }
        return new Summary(total.succeeded, total.clientErrors, total.serverErrors, total.quantile(0.5), total.quantile(0.95), minutes);
    }

    private Instant currentMinute() { return clock.instant().truncatedTo(ChronoUnit.MINUTES); }
}
