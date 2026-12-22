package com.mediq.payment;

import java.math.BigDecimal;
import java.time.Instant;

public final class PaymentDtos {
    private PaymentDtos() {}

    public record PaymentDto(Long id, Long appointmentId, String provider, String providerOrderId,
                             BigDecimal amount, String currency, PaymentStatus status, Instant refundedAt, Instant updatedAt,
                             /* public key for the provider's checkout; null for the fake provider */ String checkoutKey,
                             /* the provider's payment page, only in the answer to a new order */ String checkoutUrl) {
        static PaymentDto from(Payment p, String checkoutKey, String checkoutUrl) {
            return new PaymentDto(p.getId(), p.getAppointmentId(), p.getProvider(), p.getProviderOrderId(),
                    p.getAmount(), p.getCurrency(), p.getStatus(), p.getRefundedAt(), p.getUpdatedAt(), checkoutKey, checkoutUrl);
        }
    }

    public enum WebhookOutcome { PROCESSED, IGNORED, DUPLICATE, REJECTED }

    public record WebhookResponse(WebhookOutcome outcome, String detail) {}

    public record SimulateRequest(boolean success) {}
}
