package com.mediq.common;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Counts what happens to bookings, payments and webhooks. Every tag has a small fixed set of values and never holds an id,
 * so the metrics stay cheap and contain no personal data. They are cleared by a restart; the audit log is the lasting record.
 */
@Component
public class BusinessMetrics {
    public static final String BOOKINGS = "mediq.bookings";
    public static final String PAYMENTS = "mediq.payments";
    public static final String WEBHOOKS = "mediq.webhooks";

    private final MeterRegistry meters;

    public BusinessMetrics(MeterRegistry meters) { this.meters = meters; }

    /**
     * Times a booking or reschedule including its commit, so call it from outside the transaction.
     * Outcomes: what {@code success} returns, "conflict" (slot not free), "refused" (another rule) or "error".
     */
    public <T> T timeBooking(String operation, Supplier<T> work, Function<T, String> success) {
        Timer.Sample sample = Timer.start(meters);
        String outcome = "error";
        try {
            T result = work.get();
            outcome = success.apply(result);
            return result;
        } catch (ApiException e) {
            outcome = "SLOT_UNAVAILABLE".equals(e.getCode()) ? "conflict" : "refused";
            throw e;
        } finally {
            sample.stop(Timer.builder(BOOKINGS).tag("operation", operation).tag("outcome", outcome).register(meters));
        }
    }

    /** Counted only once the surrounding transaction has committed, so a rolled-back change is never counted. */
    public void payment(String provider, String outcome) {
        Counter counter = Counter.builder(PAYMENTS).tag("provider", provider).tag("outcome", outcome).register(meters);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            counter.increment();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() { counter.increment(); }
        });
    }

    public void webhook(String provider, String outcome) {
        Counter.builder(WEBHOOKS).tag("provider", provider).tag("outcome", outcome).register(meters).increment();
    }
}
