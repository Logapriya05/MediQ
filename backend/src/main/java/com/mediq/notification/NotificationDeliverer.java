package com.mediq.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;

/**
 * Puts queued in-app messages into the user's list: right after the commit, and again from a job when that failed or the
 * app stopped in between. The message and its DELIVERED mark commit together, so it never appears twice.
 */
@Component
public class NotificationDeliverer {
    private static final Logger log = LoggerFactory.getLogger(NotificationDeliverer.class);
    static final int MAX_ATTEMPTS = 8;

    private final NotificationDeliveryRepository deliveries;
    private final NotificationRepository notifications;
    private final TransactionTemplate newTx;
    private final Clock clock;

    public NotificationDeliverer(NotificationDeliveryRepository deliveries, NotificationRepository notifications,
                                 PlatformTransactionManager transactions, Clock clock) {
        this.deliveries = deliveries;
        this.notifications = notifications;
        this.newTx = new TransactionTemplate(transactions);
        // After a commit the old transaction is still attached to the thread; joining it would save nothing.
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(NotificationQueued event) { deliver(event.deliveryId()); }

    @Scheduled(fixedDelayString = "${mediq.notifications.sweep-ms}", initialDelayString = "${mediq.notifications.sweep-ms}")
    public void deliverDue() {
        deliveries.findDueIds(clock.instant(), Limit.of(50)).forEach(this::deliver);
    }

    /** Never throws: the change that caused the message is already committed and must look successful to the caller. */
    private void deliver(Long id) {
        try {
            newTx.executeWithoutResult(s -> {
                NotificationDelivery d = deliveries.findByIdForUpdate(id).orElseThrow();
                if (d.getStatus() != DeliveryStatus.PENDING) return; // another worker was faster
                notifications.saveAndFlush(d.toNotification());
                d.markDelivered(clock.instant());
            });
        } catch (RuntimeException e) {
            // Database messages can quote the row, so only the kind of error is kept.
            String error = e.getClass().getSimpleName();
            log.warn("In-app message {} could not be delivered ({})", id, error);
            recordFailure(id, error);
        }
    }

    private void recordFailure(Long id, String error) {
        try {
            newTx.executeWithoutResult(s -> deliveries.findByIdForUpdate(id)
                    .filter(d -> d.getStatus() == DeliveryStatus.PENDING)
                    .ifPresent(d -> d.recordFailure(error, MAX_ATTEMPTS, clock.instant().plus(backoff(d)))));
        } catch (RuntimeException e) {
            log.warn("The failure of in-app message {} could not be stored; it stays due", id); // e.g. the database is down
        }
    }

    /** 30 s, 1 min, 2 min ... about an hour in total before giving up, like the emails. */
    private static Duration backoff(NotificationDelivery d) { return Duration.ofSeconds(30L << d.getAttempts()); }
}
