package com.mediq.appointment;

import com.mediq.auth.User;
import com.mediq.common.ApiException;
import com.mediq.doctor.DoctorProfile;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "appointments")
public class Appointment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id")
    private User patient;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id")
    private DoctorProfile doctor;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AppointmentStatus status;

    private String reason;

    @Column(nullable = false)
    private BigDecimal fee;

    @Column(nullable = false)
    private String currency;

    @Column(name = "idempotency_key", updatable = false)
    private String idempotencyKey;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "reschedule_count", nullable = false)
    private int rescheduleCount;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancelled_by")
    private Long cancelledBy;

    @Column(name = "cancellation_reason")
    private String cancellationReason;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Appointment() {}

    public Appointment(User patient, DoctorProfile doctor, Instant startAt, Instant endAt, String reason,
                       Instant now, Instant expiresAt, String idempotencyKey) {
        this.patient = patient;
        this.doctor = doctor;
        this.startAt = startAt;
        this.endAt = endAt;
        this.reason = reason;
        this.fee = doctor.getConsultationFee();   // price is decided by the server, never the client
        this.currency = doctor.getCurrency();
        this.status = AppointmentStatus.PENDING_PAYMENT;
        this.expiresAt = expiresAt;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** The only way to change status: enforces the state machine. */
    public void transitionTo(AppointmentStatus target, Instant now) {
        if (!status.canTransitionTo(target)) {
            throw ApiException.conflict("INVALID_STATE_TRANSITION",
                    "Appointment cannot move from " + status + " to " + target);
        }
        this.status = target;
        this.updatedAt = now;
        if (!target.holdsSlot() || target == AppointmentStatus.CONFIRMED) {
            this.expiresAt = null;
        }
    }

    public void cancel(Long actorId, String reason, Instant now) {
        transitionTo(AppointmentStatus.CANCELLED, now);
        this.cancelledAt = now;
        this.cancelledBy = actorId;
        this.cancellationReason = reason;
    }

    public void moveTo(Instant newStart, Instant newEnd, Instant now) {
        this.startAt = newStart;
        this.endAt = newEnd;
        this.rescheduleCount++;
        this.updatedAt = now;
    }

    public Long getId() { return id; }
    public User getPatient() { return patient; }
    public DoctorProfile getDoctor() { return doctor; }
    public Instant getStartAt() { return startAt; }
    public Instant getEndAt() { return endAt; }
    public AppointmentStatus getStatus() { return status; }
    public String getReason() { return reason; }
    public BigDecimal getFee() { return fee; }
    public String getCurrency() { return currency; }
    public Instant getExpiresAt() { return expiresAt; }
    public int getRescheduleCount() { return rescheduleCount; }
    public Instant getCancelledAt() { return cancelledAt; }
    public Long getCancelledBy() { return cancelledBy; }
    public String getCancellationReason() { return cancellationReason; }
    public Instant getCreatedAt() { return createdAt; }
}
