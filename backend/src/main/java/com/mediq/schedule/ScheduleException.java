package com.mediq.schedule;

import jakarta.persistence.*;

import java.time.Instant;

/** Leave, holiday or a blocked period. Stored as UTC instants. */
@Entity
@Table(name = "schedule_exceptions")
public class ScheduleException {
    public enum Type { LEAVE, BLOCKED, HOLIDAY }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "doctor_id", nullable = false)
    private Long doctorId;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "exception_type", nullable = false)
    private Type type;

    private String reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ScheduleException() {}

    public ScheduleException(Long doctorId, Instant startAt, Instant endAt, Type type, String reason, Instant createdAt) {
        this.doctorId = doctorId;
        this.startAt = startAt;
        this.endAt = endAt;
        this.type = type;
        this.reason = reason;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public Long getDoctorId() { return doctorId; }
    public Instant getStartAt() { return startAt; }
    public Instant getEndAt() { return endAt; }
    public Type getType() { return type; }
    public String getReason() { return reason; }
}
