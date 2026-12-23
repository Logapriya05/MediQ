package com.mediq.notification;

import jakarta.persistence.*;

import java.time.Instant;

/** One in-app message on its way to a user: what has to be delivered, and how that went. */
@Entity
@Table(name = "notification_deliveries")
public class NotificationDelivery {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false)
    private String type;

    @Column(nullable = false)
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DeliveryStatus status = DeliveryStatus.PENDING;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected NotificationDelivery() {}

    public NotificationDelivery(Long userId, String type, String message, Instant now) {
        this.userId = userId;
        this.type = type;
        this.message = message;
        this.nextAttemptAt = now;
        this.createdAt = now;
    }

    /** The message as the user will see it, dated when the event happened, not when a late retry got through. */
    Notification toNotification() { return new Notification(userId, type, message, createdAt); }

    void markDelivered(Instant now) {
        this.status = DeliveryStatus.DELIVERED;
        this.deliveredAt = now;
        this.lastError = null;
    }

    void recordFailure(String error, int maxAttempts, Instant retryAt) {
        this.attempts++;
        this.lastError = error;
        this.nextAttemptAt = retryAt;
        if (attempts >= maxAttempts) this.status = DeliveryStatus.FAILED;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public DeliveryStatus getStatus() { return status; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public int getAttempts() { return attempts; }
    public String getLastError() { return lastError; }
    public Instant getDeliveredAt() { return deliveredAt; }
}
