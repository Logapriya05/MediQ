package com.mediq.payment;

import java.math.BigDecimal;
import java.time.Instant;

public final class PaymentDtos {
    private PaymentDtos() {}

    public record PaymentDto(Long id, Long appointmentId, String provider, String providerOrderId,
                             BigDecimal amount, String currency, PaymentStatus status, Instant updatedAt) {
        static PaymentDto from(Payment p) {
            return new PaymentDto(p.getId(), p.getAppointmentId(), p.getProvider(), p.getProviderOrderId(),
                    p.getAmount(), p.getCurrency(), p.getStatus(), p.getUpdatedAt());
        }
    }

    public enum WebhookOutcome { PROCESSED, IGNORED, DUPLICATE, REJECTED }

    public record WebhookResponse(WebhookOutcome outcome, String detail) {}

    public record SimulateRequest(boolean success) {}
}
