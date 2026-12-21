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
    }

    public void attachProviderOrder(String providerOrderId, Instant now) {
        this.providerOrderId = providerOrderId;
        transitionTo(PaymentStatus.PENDING, now);
    }

    public void setProviderPaymentId(String providerPaymentId) { this.providerPaymentId = providerPaymentId; }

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
