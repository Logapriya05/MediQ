package com.mediq.notification;

import jakarta.persistence.*;

import java.time.Instant;

/** One email to send. Holds no address or text: both are read from the user and appointment when it is sent. */
@Entity
@Table(name = "email_messages")
public class EmailMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "appointment_id", nullable = false)
    private Long appointmentId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EmailType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EmailStatus status = EmailStatus.PENDING;

    @Column(name = "send_after", nullable = false)
    private Instant sendAfter;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected EmailMessage() {}

    public EmailMessage(Long userId, Long appointmentId, EmailType type, Instant sendAfter, Instant now) {
        this.userId = userId;
        this.appointmentId = appointmentId;
        this.type = type;
        this.sendAfter = sendAfter;
        this.nextAttemptAt = sendAfter;
        this.createdAt = now;
    }

    public boolean isDue(Instant now) {
        return status == EmailStatus.PENDING && !nextAttemptAt.isAfter(now);
    }

    /** Hides the row from other workers until the given time; if this worker dies, it becomes due again. */
    public void claimUntil(Instant until) { this.nextAttemptAt = until; }

    public void markSent(Instant now) {
        this.status = EmailStatus.SENT;
        this.sentAt = now;
        this.lastError = null;
    }

    public void skip() { this.status = EmailStatus.SKIPPED; }

    public void recordFailure(String error, int maxAttempts, Instant retryAt) {
        this.attempts++;
        this.lastError = error == null || error.length() <= 300 ? error : error.substring(0, 300);
        this.nextAttemptAt = retryAt;
        if (attempts >= maxAttempts) this.status = EmailStatus.FAILED;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public Long getAppointmentId() { return appointmentId; }
    public EmailType getType() { return type; }
    public EmailStatus getStatus() { return status; }
    public Instant getSendAfter() { return sendAfter; }
    public int getAttempts() { return attempts; }
}
