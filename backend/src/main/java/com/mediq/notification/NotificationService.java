package com.mediq.notification;

import com.mediq.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;
import java.util.List;

/**
 * In-app notifications. Written AFTER the booking/payment transaction commits, in a new
 * transaction, and failures are swallowed: a notification problem can never roll back
 * a confirmed appointment.
 */
@Service
public class NotificationService {
    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private final NotificationRepository repository;
    private final Clock clock;

    public NotificationService(NotificationRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(NotificationRequested event) {
        try {
            repository.save(new Notification(event.userId(), event.type(), event.message(), clock.instant()));
        } catch (RuntimeException ex) {
            log.warn("Notification {} for user {} could not be stored: {}", event.type(), event.userId(), ex.toString());
        }
    }

    @Transactional(readOnly = true)
    public List<NotificationDto> list(Long userId) {
        return repository.findTop50ByUserIdOrderByCreatedAtDesc(userId).stream().map(NotificationDto::from).toList();
    }

    @Transactional
    public void markRead(Long userId, Long notificationId) {
        Notification n = repository.findById(notificationId)
                .filter(x -> x.getUserId().equals(userId))
                .orElseThrow(() -> ApiException.notFound("Notification"));
        n.markRead();
    }

    public record NotificationDto(Long id, String type, String message, boolean read, java.time.Instant createdAt) {
        static NotificationDto from(Notification n) {
            return new NotificationDto(n.getId(), n.getType(), n.getMessage(), n.isRead(), n.getCreatedAt());
        }
    }
}
