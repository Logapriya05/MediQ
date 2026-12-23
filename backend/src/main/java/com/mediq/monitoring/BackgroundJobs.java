package com.mediq.monitoring;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.config.TaskExecutionOutcome;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * Health of the @Scheduled workers (slot expiry, refunds, emails). A web server can answer happily while a worker has
 * been stuck for hours, so this checks when each one last started and how that run ended. Spring records both itself.
 */
@Component("backgroundJobs")
public class BackgroundJobs implements HealthIndicator {
    /** Extra time on top of the interval before a job counts as stuck: a run may send 20 emails to a slow server. */
    private static final Duration GRACE = Duration.ofMinutes(10);

    public enum State { WAITING, OK, FAILED, STUCK }

    /** error is the exception type only; messages can contain personal data. */
    public record Job(String name, State state, Instant lastStartedAt, String error) {}

    private final Collection<ScheduledTaskHolder> holders;
    private final Clock clock;

    public BackgroundJobs(Collection<ScheduledTaskHolder> holders, Clock clock) {
        this.holders = holders;
        this.clock = clock;
    }

    public List<Job> jobs() {
        return holders.stream().flatMap(h -> h.getScheduledTasks().stream())
                .map(this::describe).sorted(Comparator.comparing(Job::name)).toList();
    }

    private Job describe(ScheduledTask scheduled) {
        String method = scheduled.toString(); // com.mediq.payment.RefundService.processDue
        String[] parts = method.split("\\.");
        String name = parts.length < 2 ? method : parts[parts.length - 2] + "." + parts[parts.length - 1];
        Duration interval = scheduled.getTask() instanceof IntervalTask t ? t.getIntervalDuration() : null;
        return evaluate(name, interval, scheduled.getTask().getLastExecutionOutcome(), clock.instant());
    }

    static Job evaluate(String name, Duration interval, TaskExecutionOutcome last, Instant now) {
        String error = last.throwable() == null ? null : last.throwable().getClass().getSimpleName();
        State state = switch (last.status()) {
            case NONE -> State.WAITING;
            case ERROR -> State.FAILED;
            case STARTED, SUCCESS -> interval != null && last.executionTime().plus(interval).plus(GRACE).isBefore(now)
                    ? State.STUCK : State.OK;
        };
        return new Job(name, state, last.executionTime(), error);
    }

    @Override
    public Health health() {
        List<Job> jobs = jobs();
        boolean broken = jobs.stream().anyMatch(j -> j.state() == State.FAILED || j.state() == State.STUCK);
        Health.Builder health = broken ? Health.down() : Health.up();
        jobs.forEach(j -> health.withDetail(j.name(), j.error() == null ? j.state() : j.state() + " (" + j.error() + ")"));
        return health.build();
    }
}
