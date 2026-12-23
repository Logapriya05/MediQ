package com.mediq.notification;

import com.mediq.common.ApiException;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

/**
 * In-app notifications. A message is stored for delivery in the caller's transaction, so it exists exactly when the change
 * was committed. NotificationDeliverer then puts it into the user's list, with retries: a delivery problem can never
 * roll back a confirmed appointment.
 */
@Service
public class NotificationService {
    private final NotificationRepository repository;
    private final NotificationDeliveryRepository deliveries;
    private final Clock clock;

    public NotificationService(NotificationRepository repository, NotificationDeliveryRepository deliveries, Clock clock) {
        this.repository = repository;
        this.deliveries = deliveries;
        this.clock = clock;
    }

    /** Spring publishes the returned event, which starts the delivery after the commit. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public NotificationQueued on(NotificationRequested event) {
        return new NotificationQueued(deliveries.save(
                new NotificationDelivery(event.userId(), event.type(), event.message(), clock.instant())).getId());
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
