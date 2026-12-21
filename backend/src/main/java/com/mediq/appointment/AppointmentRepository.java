package com.mediq.appointment;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

    @Query("""
            select a from Appointment a
            where a.doctor.userId = :doctorId
              and a.status in (com.mediq.appointment.AppointmentStatus.PENDING_PAYMENT,
                               com.mediq.appointment.AppointmentStatus.CONFIRMED)
              and a.startAt < :to and a.endAt > :from
            """)
    List<Appointment> findActiveOverlapping(Long doctorId, Instant from, Instant to);

    /** SELECT ... FOR UPDATE: serialises concurrent state changes (cancel vs. webhook confirm). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Appointment a where a.id = :id")
    Optional<Appointment> findByIdForUpdate(Long id);

    @EntityGraph(attributePaths = {"patient", "doctor", "doctor.user", "doctor.specialty"})
    @Query("select a from Appointment a where a.id = :id")
    Optional<Appointment> findWithDetails(Long id);

    @EntityGraph(attributePaths = {"patient", "doctor", "doctor.user", "doctor.specialty"})
    Page<Appointment> findByPatientIdOrderByStartAtDesc(Long patientId, Pageable pageable);

    @EntityGraph(attributePaths = {"patient", "doctor", "doctor.user", "doctor.specialty"})
    @Query("""
            select a from Appointment a
            where a.doctor.userId = :doctorId
              and a.startAt >= :from and a.startAt < :to
            order by a.startAt asc
            """)
    Page<Appointment> findForDoctor(Long doctorId, Instant from, Instant to, Pageable pageable);

    @EntityGraph(attributePaths = {"patient", "doctor", "doctor.user", "doctor.specialty"})
    Page<Appointment> findAllByOrderByStartAtDesc(Pageable pageable);

    @Query("""
            select a.id from Appointment a
            where a.status = com.mediq.appointment.AppointmentStatus.PENDING_PAYMENT and a.expiresAt < :now
            """)
    List<Long> findExpiredPendingIds(Instant now);

    long countByStatus(AppointmentStatus status);

    long countByDoctorUserIdAndStatus(Long doctorId, AppointmentStatus status);

    /**
     * Serialises slot changes for ONE doctor until the current transaction ends. The exclusion constraint alone is
     * already correct, but inserts that race for the same range wait on each other and PostgreSQL can break the tie
     * with "deadlock detected" (a 500). Taking this lock first makes the losers wait, re-check, and get a clean 409.
     */
    @Query(value = "select 1 from (select pg_advisory_xact_lock(:doctorId)) l", nativeQuery = true)
    int lockDoctorCalendar(long doctorId);
}
