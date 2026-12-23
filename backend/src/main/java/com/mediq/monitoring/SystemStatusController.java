package com.mediq.monitoring;

import com.mediq.common.BusinessMetrics;
import com.mediq.audit.AuditEventRepository;
import com.mediq.monitoring.BackgroundJobs.Job;
import com.mediq.notification.DeliveryStatus;
import com.mediq.notification.EmailMessageRepository;
import com.mediq.notification.EmailStatus;
import com.mediq.notification.NotificationDeliveryRepository;
import com.mediq.payment.PaymentRepository;
import com.mediq.payment.PaymentStatus;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.boot.health.actuate.endpoint.CompositeHealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.contributor.Status;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.management.ManagementFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/** One read-only snapshot for the admin "System" page. Under /api/v1/admin, so it requires ROLE_ADMIN. */
@RestController
@RequestMapping("/api/v1/admin/system")
public class SystemStatusController {
    private static final int TOP_ENDPOINTS = 10;

    /** queues and last24h are null while the database is down: the rest of the page must still work then. */
    public record SystemStatus(String status, Map<String, String> components, Instant startedAt, List<Job> jobs,
                               RequestStats.Summary requests, List<Endpoint> endpoints, Resources resources,
                               Queues queues, Map<String, Long> last24h, Business business) {}
    /** Outcome -> count since the last restart. */
    public record Business(Map<String, Long> bookings, long bookingAverageMs, Map<String, Long> payments, Map<String, Long> webhooks) {}
    public record Endpoint(String method, String route, long count, long serverErrors, long averageMs) {}
    public record Resources(long heapUsedBytes, long heapMaxBytes, long dbConnectionsActive, long dbConnectionsMax) {}
    public record Queues(long emailsDue, long emailsFailed, long messagesDue, long messagesFailed,
                         long refundsPending, long refundsFailed) {}

    private final HealthEndpoint health;
    private final BackgroundJobs jobs;
    private final RequestStats requests;
    private final MeterRegistry meters;
    private final EmailMessageRepository emails;
    private final NotificationDeliveryRepository messages;
    private final PaymentRepository payments;
    private final AuditEventRepository audit;
    private final Clock clock;

    public SystemStatusController(HealthEndpoint health, BackgroundJobs jobs, RequestStats requests, MeterRegistry meters,
                                  EmailMessageRepository emails, NotificationDeliveryRepository messages,
                                  PaymentRepository payments, AuditEventRepository audit, Clock clock) {
        this.health = health;
        this.jobs = jobs;
        this.requests = requests;
        this.meters = meters;
        this.emails = emails;
        this.messages = messages;
        this.payments = payments;
        this.audit = audit;
        this.clock = clock;
    }

    @GetMapping
    public SystemStatus status() {
        var overall = health.health();
        Map<String, String> components = new TreeMap<>();
        if (overall instanceof CompositeHealthDescriptor composite) {
            composite.getComponents().forEach((name, c) -> components.put(name, c.getStatus().getCode()));
        }
        boolean databaseUp = Status.UP.getCode().equals(components.get("db"));
        return new SystemStatus(overall.getStatus().getCode(), components,
                Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime()), jobs.jobs(),
                requests.lastHour(), busiestEndpoints(), resources(),
                databaseUp ? queues() : null, databaseUp ? last24h() : null, business());
    }

    /** Since the last restart, from the timer Spring keeps for every request. */
    private List<Endpoint> busiestEndpoints() {
        record Key(String method, String route) {}
        Map<Key, List<Timer>> byRoute = meters.find("http.server.requests").timers().stream()
                .filter(t -> t.getId().getTag("uri").startsWith("/api/"))
                .collect(Collectors.groupingBy(t -> new Key(t.getId().getTag("method"), t.getId().getTag("uri"))));
        return byRoute.entrySet().stream().map(e -> {
            long count = e.getValue().stream().mapToLong(Timer::count).sum();
            double totalMs = e.getValue().stream().mapToDouble(t -> t.totalTime(TimeUnit.MILLISECONDS)).sum();
            long errors = e.getValue().stream().filter(t -> "SERVER_ERROR".equals(t.getId().getTag("outcome")))
                    .mapToLong(Timer::count).sum();
            return new Endpoint(e.getKey().method(), e.getKey().route(), count, errors, count == 0 ? 0 : Math.round(totalMs / count));
        }).sorted(Comparator.comparingLong(Endpoint::count).reversed().thenComparing(Endpoint::route)).limit(TOP_ENDPOINTS).toList();
    }

    private Business business() {
        Collection<Timer> bookings = meters.find(BusinessMetrics.BOOKINGS).timers();
        long count = bookings.stream().mapToLong(Timer::count).sum();
        double totalMs = bookings.stream().mapToDouble(t -> t.totalTime(TimeUnit.MILLISECONDS)).sum();
        return new Business(
                bookings.stream().collect(Collectors.groupingBy(t -> t.getId().getTag("outcome"), TreeMap::new, Collectors.summingLong(Timer::count))),
                count == 0 ? 0 : Math.round(totalMs / count),
                byOutcome(BusinessMetrics.PAYMENTS), byOutcome(BusinessMetrics.WEBHOOKS));
    }

    private Map<String, Long> byOutcome(String counter) {
        return meters.find(counter).counters().stream().collect(Collectors.groupingBy(
                c -> c.getId().getTag("outcome"), TreeMap::new, Collectors.summingLong(c -> Math.round(c.count()))));
    }

    private Resources resources() {
        var heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        return new Resources(heap.getUsed(), heap.getMax(), gauge("hikaricp.connections.active"), gauge("hikaricp.connections.max"));
    }

    private long gauge(String name) {
        return Math.round(meters.find(name).gauges().stream().mapToDouble(Gauge::value).filter(Double::isFinite).sum());
    }

    private Queues queues() {
        return new Queues(emails.countByStatusAndNextAttemptAtLessThanEqual(EmailStatus.PENDING, clock.instant()),
                emails.countByStatus(EmailStatus.FAILED),
                messages.countByStatus(DeliveryStatus.PENDING), messages.countByStatus(DeliveryStatus.FAILED),
                payments.countByStatus(PaymentStatus.REFUND_PENDING), payments.countByStatus(PaymentStatus.REFUND_FAILED));
    }

    /** From the audit log rather than counters in memory, so it survives restarts and only counts committed changes. */
    private Map<String, Long> last24h() {
        return audit.countByActionSince(clock.instant().minus(Duration.ofHours(24))).stream()
                .collect(Collectors.toMap(AuditEventRepository.ActionCount::getAction, AuditEventRepository.ActionCount::getTotal));
    }
}
