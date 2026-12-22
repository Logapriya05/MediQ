package com.mediq.payment;

import com.mediq.appointment.AppointmentRepository;
import com.mediq.audit.AuditService;
import com.mediq.common.ApiException;
import com.mediq.common.BusinessMetrics;
import com.mediq.notification.NotificationRequested;
import com.mediq.payment.PaymentProvider.RefundResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Executes refunds. Cancelling (or a late capture) only marks the payment REFUND_PENDING inside its own transaction;
 * this worker then talks to the provider, so a slow or broken provider never blocks or undoes a cancellation.
 *
 * Each round: claim the row (tx) -> call the provider (no tx) -> store the result (tx). If the app dies in between,
 * the claim runs out and the call is repeated with the SAME idempotency key, so money is never refunded twice.
 */
@Service
public class RefundService {
    private static final Logger log = LoggerFactory.getLogger(RefundService.class);
    static final int MAX_ATTEMPTS = 8;
    private static final Duration CLAIM = Duration.ofMinutes(2);
    private static final Duration MAX_BACKOFF = Duration.ofHours(6);

    private final PaymentRepository payments;
    private final AppointmentRepository appointments;
    private final PaymentProviders providers;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final BusinessMetrics metrics;

    public RefundService(PaymentRepository payments, AppointmentRepository appointments, PaymentProviders providers,
                         AuditService audit, ApplicationEventPublisher events, TransactionTemplate tx, Clock clock,
                         BusinessMetrics metrics) {
        this.payments = payments;
        this.appointments = appointments;
        this.providers = providers;
        this.audit = audit;
        this.events = events;
        this.tx = tx;
        this.clock = clock;
        this.metrics = metrics;
    }

    @Scheduled(fixedDelayString = "${mediq.payments.refund-sweep-ms}", initialDelayString = "${mediq.payments.refund-sweep-ms}")
    public void processDue() {
        for (Long id : payments.findDueRefundIds(clock.instant(), Limit.of(20))) {
            try {
                process(id);
            } catch (RuntimeException e) {
                log.error("Refund for payment {} could not be processed", id, e); // keep going with the others
            }
        }
    }

    private record Claim(String provider, String providerPaymentId, long amountMinor, String refundId, String key) {}

    void process(Long paymentId) {
        Claim claim = tx.execute(s -> {
            Instant now = clock.instant();
            Payment p = payments.findByIdForUpdate(paymentId).orElseThrow();
            if (!p.isRefundDue(now)) return null; // another instance or a webhook got here first
            p.scheduleRefundCheck(now.plus(CLAIM), now);
            return new Claim(p.getProvider(), p.getProviderPaymentId(), PaymentService.toMinor(p),
                    p.getProviderRefundId(), p.refundIdempotencyKey());
        });
        if (claim == null) return;

        RefundResult result;
        try {
            PaymentProvider provider = providers.get(claim.provider());
            result = claim.refundId() == null
                    ? provider.refund(claim.providerPaymentId(), claim.amountMinor(), claim.key())
                    : provider.fetchRefund(claim.refundId());
        } catch (PaymentProviderException e) {
            log.warn("Refund attempt for payment {} failed: {}", paymentId, e.getMessage());
            tx.executeWithoutResult(s -> recordError(payments.findByIdForUpdate(paymentId).orElseThrow(), e.getMessage()));
            return;
        }

        tx.executeWithoutResult(s -> {
            Payment p = payments.findByIdForUpdate(paymentId).orElseThrow();
            if (p.getStatus() != PaymentStatus.REFUND_PENDING) return; // a webhook settled it meanwhile
            Instant now = clock.instant();
            p.setProviderRefundId(result.refundId());
            switch (result.state()) {
                case PROCESSED -> markRefunded(p, result.refundId(), now);
                case FAILED -> markFailed(p, "The provider reported the refund as failed", now);
                case PENDING -> {
                    if (claim.refundId() == null) {
                        audit.record(null, "REFUND_INITIATED", "PAYMENT", p.getId(), "refundId=" + result.refundId());
                    }
                    p.countRefundAttempt(null);
                    p.scheduleRefundCheck(now.plus(backoff(p)), now);
                }
            }
        });
    }

    private void recordError(Payment p, String error) {
        if (p.getStatus() != PaymentStatus.REFUND_PENDING) return;
        Instant now = clock.instant();
        p.countRefundAttempt(error);
        // Once the provider accepted the refund, keep polling: its state is unknown to us, not failed.
        if (p.getProviderRefundId() == null && p.getRefundAttempts() >= MAX_ATTEMPTS) {
            markFailed(p, error, now);
        } else {
            p.scheduleRefundCheck(now.plus(backoff(p)), now);
        }
    }

    private static Duration backoff(Payment p) {
        Duration d = Duration.ofSeconds(15L << Math.min(p.getRefundAttempts(), 11));
        return d.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : d;
    }

    /** Caller holds the payment row lock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void markRefunded(Payment p, String refundId, Instant now) {
        p.setProviderRefundId(refundId);
        p.completeRefund(now);
        metrics.payment(p.getProvider(), "refunded");
        audit.record(null, "PAYMENT_REFUNDED", "PAYMENT", p.getId(), "refundId=" + refundId);
        appointments.findById(p.getAppointmentId()).ifPresent(a -> events.publishEvent(new NotificationRequested(
                a.getPatient().getId(), "PAYMENT_REFUNDED",
                "Your payment for appointment #" + a.getId() + " was refunded")));
    }

    /** Caller holds the payment row lock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void markFailed(Payment p, String error, Instant now) {
        p.failRefund(error, now);
        metrics.payment(p.getProvider(), "refund_failed");
        audit.record(null, "REFUND_FAILED", "PAYMENT", p.getId(), "attempts=" + p.getRefundAttempts());
    }

    /** Admin action: put a failed refund back in the queue. */
    public void retry(Long adminId, Long appointmentId) {
        tx.executeWithoutResult(s -> {
            Payment p = payments.findByAppointmentIdForUpdate(appointmentId).stream()
                    .filter(x -> x.getStatus() == PaymentStatus.REFUND_FAILED).findFirst()
                    .orElseThrow(() -> ApiException.conflict("NO_FAILED_REFUND", "This appointment has no failed refund"));
            p.retryRefund(clock.instant());
            audit.record(adminId, "REFUND_RETRIED", "PAYMENT", p.getId(), null);
        });
    }
}
