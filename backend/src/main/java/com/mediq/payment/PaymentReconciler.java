package com.mediq.payment;

import com.mediq.appointment.Appointment;
import com.mediq.appointment.AppointmentRepository;
import com.mediq.appointment.AppointmentStatus;
import com.mediq.audit.AuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

/**
 * Finds payments whose webhook never arrived and whose browser never came back: asks the provider about every order
 * that is not known to be paid. A capture it finds goes through the same checks as a webhook, so it confirms the
 * appointment, or is refunded when the hold has already expired.
 *
 * Same shape as RefundService: claim the row (tx) -> call the provider (no tx) -> store the result (tx).
 */
@Service
public class PaymentReconciler {
    private static final Logger log = LoggerFactory.getLogger(PaymentReconciler.class);
    static final Duration FIRST_CHECK = Duration.ofMinutes(2);
    /** After this, "not paid" is final. A Stripe session expires after 31 minutes; Razorpay retries webhooks for 24 hours. */
    static final Duration WINDOW = Duration.ofHours(24);
    /** If the provider never gave an answer at all, stop here and leave it to a person. */
    static final Duration GIVE_UP = Duration.ofDays(7);
    /** How long a slot stays blocked after its hold when the provider does not say whether it was paid. */
    static final Duration RELEASE_GRACE = Duration.ofMinutes(5);
    private static final Duration CLAIM = Duration.ofMinutes(2);
    private static final Duration MAX_PAUSE = Duration.ofHours(6);

    private final PaymentRepository payments;
    private final AppointmentRepository appointments;
    private final PaymentService paymentService;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PaymentReconciler(PaymentRepository payments, AppointmentRepository appointments, PaymentService paymentService,
                             AuditService audit, TransactionTemplate tx, Clock clock) {
        this.payments = payments;
        this.appointments = appointments;
        this.paymentService = paymentService;
        this.audit = audit;
        this.tx = tx;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${mediq.payments.reconcile-sweep-ms}", initialDelayString = "${mediq.payments.reconcile-sweep-ms}")
    public void checkDue() {
        for (Long id : payments.findDueReconciliationIds(clock.instant(), Limit.of(20))) {
            try {
                check(id);
            } catch (RuntimeException e) {
                log.error("Payment {} could not be reconciled", id, e); // keep going with the others
            }
        }
    }

    /**
     * Called just before expired holds are released. Closes the provider's payment page and looks for a payment made in the
     * last moments, which still confirms the appointment. Without this, a patient could pay for a slot that is gone.
     * @return appointments to keep for now, because the provider did not answer
     */
    public Set<Long> settleExpiredHolds() {
        Set<Long> keep = new HashSet<>();
        Instant now = clock.instant();
        for (Payment p : payments.findOrdersOfExpiredHolds(now)) {
            try {
                paymentService.closeAndApplyCaptures(p.getProvider(), p.getProviderOrderId());
            } catch (RuntimeException e) {
                log.warn("Payment {} could not be settled before its slot is released: {}", p.getId(), e.getMessage());
                boolean mayWait = appointments.findById(p.getAppointmentId()).map(Appointment::getExpiresAt)
                        .map(end -> end.plus(RELEASE_GRACE).isAfter(now)).orElse(false);
                if (mayWait) keep.add(p.getAppointmentId());
            }
        }
        return keep;
    }

    private record Claim(String provider, String orderId, boolean held) {}

    private void check(Long paymentId) {
        Claim claim = tx.execute(s -> {
            Instant now = clock.instant();
            Payment p = payments.findByIdForUpdate(paymentId).orElseThrow();
            if (p.getReconcileNextAt() == null || p.getReconcileNextAt().isAfter(now)) return null; // settled or taken meanwhile
            p.scheduleReconciliation(now.plus(CLAIM));
            return new Claim(p.getProvider(), p.getProviderOrderId(), slotIsHeld(p));
        });
        if (claim == null) return;

        boolean answered = true;
        try {
            if (claim.held()) paymentService.applyCaptures(claim.provider(), claim.orderId());
            else paymentService.closeAndApplyCaptures(claim.provider(), claim.orderId()); // cancelled or expired
        } catch (PaymentProviderException e) {
            log.warn("Payment {} could not be checked: {}", paymentId, e.getMessage());
            answered = false;
        }
        boolean gotAnswer = answered;
        tx.executeWithoutResult(s -> scheduleNext(payments.findByIdForUpdate(paymentId).orElseThrow(), gotAnswer));
    }

    private void scheduleNext(Payment p, boolean answered) {
        if (p.getStatus().wasCaptured()) return;
        Instant now = clock.instant();
        Duration age = Duration.between(p.getCreatedAt(), now);
        if (age.compareTo(GIVE_UP) >= 0 || (answered && age.compareTo(WINDOW) >= 0)) {
            p.scheduleReconciliation(null);
            if (!answered) audit.record(null, "PAYMENT_RECONCILIATION_GAVE_UP", "PAYMENT", p.getId(), null);
            return;
        }
        // While the slot is held, a late answer costs the patient the slot: look often. Afterwards only a refund is at stake.
        Duration pause = slotIsHeld(p) ? FIRST_CHECK : age.dividedBy(2);
        if (pause.compareTo(FIRST_CHECK) < 0) pause = FIRST_CHECK;
        if (pause.compareTo(MAX_PAUSE) > 0) pause = MAX_PAUSE;
        p.scheduleReconciliation(now.plus(pause));
    }

    private boolean slotIsHeld(Payment p) {
        return appointments.findById(p.getAppointmentId())
                .map(a -> a.getStatus() == AppointmentStatus.PENDING_PAYMENT).orElse(false);
    }
}
