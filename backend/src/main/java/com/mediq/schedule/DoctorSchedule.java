package com.mediq.schedule;

import jakarta.persistence.*;

import java.time.LocalTime;

/** One weekly working block, in the doctor's local time zone. */
@Entity
@Table(name = "doctor_schedules")
public class DoctorSchedule {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "doctor_id", nullable = false)
    private Long doctorId;

    @Column(nullable = false)
    private short weekday;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @Column(name = "slot_duration_minutes", nullable = false)
    private int slotDurationMinutes;

    protected DoctorSchedule() {}

    public DoctorSchedule(Long doctorId, int weekday, LocalTime startTime, LocalTime endTime, int slotDurationMinutes) {
        this.doctorId = doctorId;
        this.weekday = (short) weekday;
        this.startTime = startTime;
        this.endTime = endTime;
        this.slotDurationMinutes = slotDurationMinutes;
    }

    public Long getId() { return id; }
    public Long getDoctorId() { return doctorId; }
    public int getWeekday() { return weekday; }
    public LocalTime getStartTime() { return startTime; }
    public LocalTime getEndTime() { return endTime; }
    public int getSlotDurationMinutes() { return slotDurationMinutes; }
}
