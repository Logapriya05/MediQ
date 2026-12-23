package com.mediq.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    Optional<Payment> findFirstByAppointmentIdOrderByCreatedAtDesc(Long appointmentId);

    long countByStatus(PaymentStatus status);

    List<Payment> findByAppointmentIdIn(Collection<Long> appointmentIds);

    Optional<Payment> findByAppointmentIdAndIdempotencyKey(Long appointmentId, String idempotencyKey);

    @Query("select p.appointmentId from Payment p where p.provider = :provider and p.providerOrderId = :orderId")
    Optional<Long> findAppointmentIdByProviderOrder(String provider, String orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.provider = :provider and p.providerOrderId = :orderId")
    Optional<Payment> findByProviderOrderForUpdate(String provider, String orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id")
    Optional<Payment> findByIdForUpdate(Long id);

    @Query("""
            select p.id from Payment p where p.status = com.mediq.payment.PaymentStatus.REFUND_PENDING
            and (p.refundNextAttemptAt is null or p.refundNextAttemptAt <= :now) order by p.id""")
    List<Long> findDueRefundIds(Instant now, Limit limit);

    /** Orders that could still be, or already have been, paid although the slot hold has run out. */
    @Query("""
            select p from Payment p, Appointment a where a.id = p.appointmentId
            and a.status = com.mediq.appointment.AppointmentStatus.PENDING_PAYMENT and a.expiresAt < :now
            and p.providerOrderId is not null order by a.expiresAt, p.id""")
    List<Payment> findOrdersOfExpiredHolds(Instant now);

    @Query("select p.id from Payment p where p.reconcileNextAt <= :now order by p.reconcileNextAt, p.id")
    List<Long> findDueReconciliationIds(Instant now, Limit limit);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.appointmentId = :appointmentId order by p.createdAt desc")
    List<Payment> findByAppointmentIdForUpdate(Long appointmentId);
}
