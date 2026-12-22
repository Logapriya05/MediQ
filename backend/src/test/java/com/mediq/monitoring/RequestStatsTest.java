package com.mediq.monitoring;

import org.junit.jupiter.api.Test;

import java.time.*;

import static org.assertj.core.api.Assertions.assertThat;

class RequestStatsTest {
    private Instant now = Instant.parse("2026-01-01T10:00:30Z");
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final RequestStats stats = new RequestStats(clock);

    private void record(int status, int ms) { stats.record(status, Duration.ofMillis(ms)); }

    @Test
    void groupsByMinuteAndKindOfResult() {
        record(200, 10);
        record(302, 10);
        now = now.plusSeconds(120);
        record(404, 10);
        record(500, 10);

        var hour = stats.lastHour();
        assertThat(hour.minutes()).hasSize(60);
        assertThat(hour.minutes().get(57)).extracting("succeeded", "clientErrors", "serverErrors").containsExactly(2L, 0L, 0L);
        assertThat(hour.minutes().get(58).p95Ms()).isNull();
        assertThat(hour.minutes().get(59)).extracting("succeeded", "clientErrors", "serverErrors").containsExactly(0L, 1L, 1L);
        assertThat(hour).extracting("succeeded", "clientErrors", "serverErrors").containsExactly(2L, 1L, 1L);
    }

    @Test
    void forgetsRequestsOlderThanAnHourEvenAfterAQuietSpell() {
        record(200, 10);
        now = now.plus(Duration.ofMinutes(59));
        assertThat(stats.lastHour().succeeded()).isEqualTo(1);
        now = now.plus(Duration.ofMinutes(1));
        assertThat(stats.lastHour().succeeded()).isZero();
        assertThat(stats.lastHour().p95Ms()).isNull();
    }

    @Test
    void percentilesInterpolateInsideABucketAndNeverExceedTheSlowestRequest() {
        for (int i = 0; i < 90; i++) record(200, 20);  // 10-25 ms bucket
        for (int i = 0; i < 10; i++) record(200, 400); // 250-500 ms bucket
        var hour = stats.lastHour();
        assertThat(hour.p50Ms()).isBetween(10L, 25L);
        assertThat(hour.p95Ms()).isEqualTo(375);

        now = now.plus(Duration.ofMinutes(60));
        record(200, 45_000); // beyond the last bound
        assertThat(stats.lastHour().p95Ms()).isEqualTo(45_000);
        now = now.plus(Duration.ofMinutes(60));
        record(200, 3);
        assertThat(stats.lastHour().p95Ms()).isEqualTo(3);
    }
}
