package com.mediq.notification;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface EmailMessageRepository extends JpaRepository<EmailMessage, Long> {
    @Query("""
            select m.id from EmailMessage m
            where m.status = com.mediq.notification.EmailStatus.PENDING and m.nextAttemptAt <= :now
            order by m.nextAttemptAt, m.id""")
    List<Long> findDueIds(Instant now, Limit limit);

    long countByStatus(EmailStatus status);

    long countByStatusAndNextAttemptAtLessThanEqual(EmailStatus status, Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from EmailMessage m where m.id = :id")
    Optional<EmailMessage> findByIdForUpdate(Long id);

    /** The appointment moved or was cancelled: whatever is still queued for it is out of date. */
    @Modifying(flushAutomatically = true)
    @Query("""
            update EmailMessage m set m.status = com.mediq.notification.EmailStatus.SKIPPED
            where m.appointmentId = :appointmentId and m.status = com.mediq.notification.EmailStatus.PENDING""")
    int skipPending(Long appointmentId);

    /** True when a closer reminder is due as well, e.g. after downtime: then only that one should go out. */
    @Query("""
            select count(m) > 0 from EmailMessage m
            where m.appointmentId = :appointmentId and m.type = com.mediq.notification.EmailType.APPOINTMENT_REMINDER
              and m.status <> com.mediq.notification.EmailStatus.SKIPPED
              and m.sendAfter > :sendAfter and m.sendAfter <= :now""")
    boolean existsNewerDueReminder(Long appointmentId, Instant sendAfter, Instant now);
}
