package com.mediq.payment;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.sql.Timestamp;

/**
 * Deduplication of provider webhook events.
 *
 * INSERT ... ON CONFLICT DO NOTHING is atomic in PostgreSQL: if two deliveries of the same
 * event arrive at the same time, exactly one insert returns 1 and the other returns 0,
 * without aborting the surrounding transaction (unlike catching a unique-violation).
 */
@Repository
public class WebhookEventStore {
    private final JdbcTemplate jdbc;

    public WebhookEventStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** @return true if this is the first time we see the event, false if it is a duplicate. */
    public boolean tryRecord(String provider, String providerEventId, String eventType, Instant now) {
        int inserted = jdbc.update("""
                INSERT INTO payment_webhook_events (provider, provider_event_id, event_type, received_at, status)
                VALUES (?, ?, ?, ?, 'RECEIVED')
                ON CONFLICT (provider, provider_event_id) DO NOTHING
                """, provider, providerEventId, eventType, Timestamp.from(now));
        return inserted == 1;
    }

    public void markOutcome(String provider, String providerEventId, String status, String detail, Instant now) {
        jdbc.update("""
                UPDATE payment_webhook_events SET status = ?, detail = ?, processed_at = ?
                WHERE provider = ? AND provider_event_id = ?
                """, status, detail, Timestamp.from(now), provider, providerEventId);
    }

    public long countByProviderEventId(String provider, String providerEventId) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM payment_webhook_events WHERE provider = ? AND provider_event_id = ?",
                Long.class, provider, providerEventId);
        return n == null ? 0 : n;
    }
}
