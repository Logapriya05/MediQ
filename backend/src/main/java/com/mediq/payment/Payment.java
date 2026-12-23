package com.mediq.payment;

import com.mediq.common.ApiException;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

/** One payment attempt for an appointment. No card data is ever stored. */
@Entity
@Table(name = "payments")
public class Payment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "appointment_id", nullable = false)
    private Long appointmentId;

    @Column(nullable = false)
    private String provider;

    @Column(name = "internal_reference", nullable = false, unique = true)
    private String internalReference;

    @Column(name = "provider_order_id")
    private String providerOrderId;

    @Column(name = "provider_payment_id")
    private String providerPaymentId;

    @Column(nullable = false)
    private BigDecimal amount;

    @Column(nullable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "provider_refund_id")
    private String providerRefundId;

    @Column(name = "refund_round", nullable = false)
    private int refundRound;

    @Column(name = "refund_attempts", nullable = false)
    private int refundAttempts;

    @Column(name = "refund_next_attempt_at")
    private Instant refundNextAttemptAt;

    @Column(name = "refund_last_error")
    private String refundLastError;

    @Column(name = "refunded_at")
    private Instant refundedAt;

    @Column(name = "reconcile_next_at")
    private Instant reconcileNextAt;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Payment() {}

    public Payment(Long appointmentId, String provider, String internalReference, BigDecimal amount, String currency,
                   String idempotencyKey, Instant now) {
        this.appointmentId = appointmentId;
        this.provider = provider;
        this.internalReference = internalReference;
        this.amount = amount;
        this.currency = currency;
        this.idempotencyKey = idempotencyKey;
        this.status = PaymentStatus.CREATED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void transitionTo(PaymentStatus target, Instant now) {
        if (!status.canTransitionTo(target)) {
            throw ApiException.conflict("INVALID_PAYMENT_TRANSITION", "Payment cannot move from " + status + " to " + target);
        }
        this.status = target;
        this.updatedAt = now;
        if (target.wasCaptured()) this.reconcileNextAt = null; // nothing left to find out
    }

    public void attachProviderOrder(String providerOrderId, Instant now) {
        this.providerOrderId = providerOrderId;
        transitionTo(PaymentStatus.PENDING, now);
        this.reconcileNextAt = now.plus(PaymentReconciler.FIRST_CHECK);
    }

    /** The appointment was cancelled or expired. A payment that still gets through is refunded, so look for one soon. */
    public void closeWithAppointment(Instant now) {
        transitionTo(PaymentStatus.FAILED, now);
        if (providerOrderId != null) this.reconcileNextAt = now;
    }

    /** The provider's order expired unpaid. Gives up the idempotency key, so that the next click starts a new payment. */
    public void abandon(Instant now) {
        if (status.isOpen()) transitionTo(PaymentStatus.FAILED, now);
        this.idempotencyKey = null;
    }

    /** Null means the provider does not have to be asked again. */
    public void scheduleReconciliation(Instant at) { this.reconcileNextAt = at; }
    public Instant getReconcileNextAt() { return reconcileNextAt; }

    public void setProviderPaymentId(String providerPaymentId) { this.providerPaymentId = providerPaymentId; }

    // --- Refund lifecycle (always a full refund; executed by RefundService) ---

    public void requestRefund(Instant now) {
        transitionTo(PaymentStatus.REFUND_PENDING, now);
        this.refundNextAttemptAt = now;
    }

    public boolean isRefundDue(Instant now) {
        return status == PaymentStatus.REFUND_PENDING && (refundNextAttemptAt == null || !refundNextAttemptAt.isAfter(now));
    }

    public void scheduleRefundCheck(Instant at, Instant now) {
        this.refundNextAttemptAt = at;
        this.updatedAt = now;
    }

    public void countRefundAttempt(String error) {
        this.refundAttempts++;
        this.refundLastError = truncate(error);
    }

    public void completeRefund(Instant now) {
        transitionTo(PaymentStatus.REFUNDED, now);
        this.refundedAt = now;
        this.refundNextAttemptAt = null;
        this.refundLastError = null;
    }

    public void failRefund(String error, Instant now) {
        transitionTo(PaymentStatus.REFUND_FAILED, now);
        this.refundNextAttemptAt = null;
        this.refundLastError = truncate(error);
    }

    /** New round = new idempotency key. Safe because the provider refuses to refund more than was captured. */
    public void retryRefund(Instant now) {
        requestRefund(now);
        this.refundRound++;
        this.refundAttempts = 0;
        this.providerRefundId = null;
    }

    public String refundIdempotencyKey() { return "refund-" + internalReference + "-" + refundRound; }

    private static String truncate(String s) { return s == null || s.length() <= 300 ? s : s.substring(0, 300); }

    public void setProviderRefundId(String providerRefundId) { this.providerRefundId = providerRefundId; }
    public String getProviderRefundId() { return providerRefundId; }
    public int getRefundAttempts() { return refundAttempts; }
    public String getRefundLastError() { return refundLastError; }
    public Instant getRefundedAt() { return refundedAt; }

    public Long getId() { return id; }
    public Long getAppointmentId() { return appointmentId; }
    public String getProvider() { return provider; }
    public String getInternalReference() { return internalReference; }
    public String getProviderOrderId() { return providerOrderId; }
    public String getProviderPaymentId() { return providerPaymentId; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public PaymentStatus getStatus() { return status; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
