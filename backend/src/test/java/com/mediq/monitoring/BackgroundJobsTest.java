package com.mediq.monitoring;

import com.mediq.monitoring.BackgroundJobs.State;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.config.TaskExecutionOutcome;
import org.springframework.scheduling.config.TaskExecutionOutcome.Status;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class BackgroundJobsTest {
    private static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");

    private static BackgroundJobs.Job job(Status status, Instant lastStart, Throwable error) {
        return BackgroundJobs.evaluate("job", Duration.ofSeconds(10), new TaskExecutionOutcome(lastStart, status, error), NOW);
    }

    @Test
    void aJobThatHasNotRunYetIsWaiting() {
        assertThat(job(Status.NONE, null, null).state()).isEqualTo(State.WAITING);
    }

    @Test
    void aRecentRunIsOkAndAnOldOneIsStuck() {
        assertThat(job(Status.SUCCESS, NOW.minusSeconds(15), null).state()).isEqualTo(State.OK);
        assertThat(job(Status.STARTED, NOW.minusSeconds(300), null).state()).isEqualTo(State.OK);
        assertThat(job(Status.STARTED, NOW.minusSeconds(611), null).state()).isEqualTo(State.STUCK);
        assertThat(job(Status.SUCCESS, NOW.minusSeconds(611), null).state()).isEqualTo(State.STUCK);
    }

    @Test
    void aFailedRunShowsTheExceptionTypeButNotItsMessage() {
        var job = job(Status.ERROR, NOW, new IllegalStateException("asha@example.com"));
        assertThat(job.state()).isEqualTo(State.FAILED);
        assertThat(job.error()).isEqualTo("IllegalStateException");
    }
}
