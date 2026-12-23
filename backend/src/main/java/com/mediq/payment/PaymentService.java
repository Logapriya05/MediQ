package com.mediq.payment;

import com.mediq.appointment.Appointment;
import com.mediq.appointment.AppointmentService;
import com.mediq.appointment.AppointmentStatus;
import com.mediq.audit.AuditService;
import com.mediq.auth.CurrentUser;
import com.mediq.common.ApiException;
import com.mediq.common.BusinessMetrics;
import com.mediq.payment.PaymentDtos.*;
import com.mediq.payment.PaymentProvider.EventKind;
import com.mediq.payment.PaymentProvider.ProviderEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Payment flow:
 *  1. Patient asks for a payment order -> server computes the amount from the appointment.
 *  2. Provider order is created OUTSIDE a DB transaction (no locks held during network I/O).
 *  3. The browser's redirect proves nothing. Money state moves only on what the PROVIDER says: a
 *     signature-verified webhook, or the provider's API answering our own server (syncWithProvider).
 *     Both are deduplicated and go through the same checks in apply().
 *
 * Lock order is always: appointment row, then payment row (same as cancellation) to avoid deadlocks.
 */
@Service
public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository payments;
    private final AppointmentService appointmentService;
    private final WebhookEventStore webhookEvents;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final PaymentProviders providers;
    private final RefundService refunds;
    private final BusinessMetrics metrics;

    public PaymentService(PaymentRepository payments, AppointmentService appointmentService,
                          WebhookEventStore webhookEvents, AuditService audit, TransactionTemplate tx, Clock clock,
                          PaymentProviders providers, RefundService refunds, BusinessMetrics metrics) {
        this.payments = payments;
        this.appointmentService = appointmentService;
        this.webhookEvents = webhookEvents;
        this.audit = audit;
        this.tx = tx;
        this.clock = clock;
        this.providers = providers;
        this.refunds = refunds;
        this.metrics = metrics;
    }

    public PaymentDto createOrder(CurrentUser caller, Long appointmentId, String idempotencyKey, String siteUrl) {
        Payment payment = reserve(caller, appointmentId, idempotencyKey);
        if (payment.getProviderOrderId() != null) {
            PaymentDto existing = withCheckoutUrl(payment);
            if (existing.checkoutUrl() != null || payment.getStatus().wasCaptured() || !isExpired(payment)) return existing;
            // The provider's page ran out unpaid while the slot is still held: start again with a new one.
            tx.executeWithoutResult(status -> {
                appointmentService.lockAndLoad(appointmentId); // lock order: appointment first
                Payment p = payments.findByIdForUpdate(payment.getId()).orElseThrow();
                if (!p.getStatus().wasCaptured()) p.abandon(clock.instant());
            });
            Payment next = reserve(caller, appointmentId, idempotencyKey);
            return next.getProviderOrderId() != null ? withCheckoutUrl(next) : placeOrder(next, siteUrl);
        }
        return placeOrder(payment, siteUrl);
    }

    /** Transaction: validates the request and returns the open payment, or a new internal payment record. */
    private Payment reserve(CurrentUser caller, Long appointmentId, String idempotencyKey) {
        return tx.execute(status -> {
            Instant now = clock.instant();
            Appointment a = appointmentService.lockAndLoad(appointmentId);
            if (!a.getPatient().getId().equals(caller.id())) throw ApiException.notFound("Appointment");
            Payment repeated = idempotencyKey == null ? null
                    : payments.findByAppointmentIdAndIdempotencyKey(appointmentId, idempotencyKey).orElse(null);
            if (repeated != null && repeated.getStatus().wasCaptured()) return repeated;
            // Checked for repeats too: a cancelled or expired appointment must not lead back to the payment page.
            if (a.getStatus() != AppointmentStatus.PENDING_PAYMENT) {
                throw ApiException.conflict("NOT_AWAITING_PAYMENT", "Appointment is " + a.getStatus());
            }
            if (a.getExpiresAt() != null && a.getExpiresAt().isBefore(now)) {
                throw ApiException.conflict("PAYMENT_WINDOW_EXPIRED", "The payment window for this slot has expired");
            }
            if (repeated != null) return repeated;
            var open = payments.findByAppointmentIdForUpdate(appointmentId).stream()
                    .filter(p -> p.getStatus().isOpen()).findFirst();
            if (open.isPresent()) return open.get(); // one open order per appointment
            Payment p = new Payment(appointmentId, providers.active().name(), "pay_" + UUID.randomUUID(),
                    a.getFee(), a.getCurrency(), idempotencyKey, now);
            payments.save(p);
            audit.record(caller.id(), "PAYMENT_CREATED", "PAYMENT", p.getId(), "appointmentId=" + appointmentId);
            return p;
        });
    }

    private PaymentDto placeOrder(Payment payment, String siteUrl) {
        // No transaction: network call to the provider.
        PaymentProvider provider = provider(payment.getProvider());
        String orderId;
        try {
            orderId = provider.createOrder(payment.getInternalReference(), toMinor(payment), payment.getCurrency(),
                    siteUrl + "/my-appointments?appointment=" + payment.getAppointmentId());
        } catch (PaymentProviderException e) {
            throw providerUnavailable(e); // the payment stays CREATED; the next click tries again
        }

        // Transaction: store the provider order id. The row lock lets the first of two simultaneous clicks win.
        Payment ordered = tx.execute(status -> {
            Payment p = payments.findByIdForUpdate(payment.getId()).orElseThrow();
            if (p.getProviderOrderId() == null) {
                if (p.getStatus() != PaymentStatus.CREATED) {
                    throw ApiException.conflict("NOT_AWAITING_PAYMENT", "The appointment was closed in the meantime");
                }
                p.attachProviderOrder(orderId, clock.instant());
            }
            return p;
        });
        return withCheckoutUrl(ordered);
    }

    private boolean isExpired(Payment p) {
        try {
            return provider(p.getProvider()).isExpired(p.getProviderOrderId());
        } catch (PaymentProviderException e) {
            throw providerUnavailable(e);
        }
    }

    public PaymentDto latestForAppointment(CurrentUser caller, Long appointmentId) {
        return tx.execute(status -> {
            // Reuse the appointment ownership rule.
            appointmentService.get(caller, appointmentId);
            return payments.findFirstByAppointmentIdOrderByCreatedAtDesc(appointmentId)
                    .map(this::dto)
                    .orElseThrow(() -> ApiException.notFound("Payment"));
        });
    }

    /** Asks the provider about this appointment's order and applies a capture it reports. Changes nothing otherwise. */
    public PaymentDto syncWithProvider(CurrentUser caller, Long appointmentId) {
        PaymentDto payment = latestForAppointment(caller, appointmentId);
        if (payment.providerOrderId() == null || payment.status().wasCaptured()) return payment;
        try {
            applyCaptures(payment.provider(), payment.providerOrderId());
        } catch (PaymentProviderException e) {
            throw providerUnavailable(e);
        }
        return latestForAppointment(caller, appointmentId);
    }

    /** For an order whose slot is gone or about to go: first nobody can pay any more, then look whether somebody did. */
    void closeAndApplyCaptures(String providerName, String orderId) {
        provider(providerName).closeOrder(orderId);
        applyCaptures(providerName, orderId);
    }

    /** Network call, so never inside a transaction. Also used by PaymentReconciler. */
    void applyCaptures(String providerName, String orderId) {
        PaymentProvider provider = provider(providerName);
        for (ProviderEvent event : provider.fetchPayments(orderId)) {
            // Failed attempts are left alone: the patient may still be retrying on the same order.
            if (event.kind() == EventKind.CAPTURED && orderId.equals(event.orderId())) {
                recordAndApply(provider, event);
            }
        }
    }

    /**
     * Webhook entry point. Order of checks matters:
     * signature (reject forgeries before touching the DB) -> parse -> dedupe -> validate -> transition.
     * Dedupe row and state change commit in ONE transaction: if processing fails, the event row
     * rolls back too and the provider's retry will be processed again.
     */
    public WebhookResponse handleWebhook(String providerName, String rawBody, String signature, String eventId) {
        PaymentProvider provider = provider(providerName);
        String outcome = "error"; // rolled back: the provider will deliver it again
        try {
            WebhookResponse response = verifyAndApply(provider, rawBody, signature, eventId);
            outcome = response.outcome().name().toLowerCase(Locale.ROOT);
            return response;
        } catch (ApiException e) {
            outcome = e.getCode().toLowerCase(Locale.ROOT); // invalid_signature or malformed_event
            throw e;
        } finally {
            metrics.webhook(provider.name(), outcome);
        }
    }

    private WebhookResponse verifyAndApply(PaymentProvider provider, String rawBody, String signature, String eventId) {
        if (!provider.verifySignature(rawBody, signature)) {
            log.warn("Rejected webhook with invalid signature for provider {}", provider.name());
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "Webhook signature verification failed");
        }
        ProviderEvent event = provider.parse(rawBody, eventId)
                .orElseThrow(() -> ApiException.badRequest("MALFORMED_EVENT", "Webhook payload is malformed"));
        return recordAndApply(provider, event);
    }

    private WebhookResponse recordAndApply(PaymentProvider provider, ProviderEvent event) {
        return tx.execute(status -> {
            Instant now = clock.instant();
            if (!webhookEvents.tryRecord(provider.name(), event.eventId(), event.rawType(), now)) {
                return new WebhookResponse(WebhookOutcome.DUPLICATE, "Event already received");
            }
            WebhookResponse result = apply(provider, event, now);
            webhookEvents.markOutcome(provider.name(), event.eventId(),
                    result.outcome() == WebhookOutcome.REJECTED ? "REJECTED"
                            : result.outcome() == WebhookOutcome.IGNORED ? "IGNORED" : "PROCESSED",
                    result.detail(), now);
            return result;
        });
    }

    private WebhookResponse apply(PaymentProvider provider, ProviderEvent event, Instant now) {
        if (event.kind() == EventKind.UNKNOWN) {
            return new WebhookResponse(WebhookOutcome.IGNORED, "Unhandled event type");
        }
        // Lock order: appointment first, then payment (same order as cancel/expiry => no deadlocks).
        Long appointmentId = payments.findAppointmentIdByProviderOrder(provider.name(), event.orderId()).orElse(null);
        if (appointmentId == null) {
            return new WebhookResponse(WebhookOutcome.REJECTED, "Unknown order");
        }
        Appointment appointment = appointmentService.lockAndLoad(appointmentId);
        Payment payment = payments.findByProviderOrderForUpdate(provider.name(), event.orderId()).orElseThrow();
        if (event.kind().isRefund()) return applyRefund(payment, event, now);
        if (event.amountMinor() != toMinor(payment) || !payment.getCurrency().equalsIgnoreCase(event.currency())) {
            audit.record(null, "PAYMENT_WEBHOOK_REJECTED", "PAYMENT", payment.getId(), "reason=amount_or_currency_mismatch");
            return new WebhookResponse(WebhookOutcome.REJECTED, "Amount or currency mismatch");
        }

        switch (event.kind()) {
            case CAPTURED -> {
                if (payment.getStatus().wasCaptured()) {
                    return new WebhookResponse(WebhookOutcome.IGNORED, "Payment already captured");
                }
                payment.transitionTo(PaymentStatus.CAPTURED, now);
                payment.setProviderPaymentId(event.paymentId());
                metrics.payment(provider.name(), appointment.getStatus() == AppointmentStatus.PENDING_PAYMENT ? "captured" : "captured_late");
                audit.record(null, "PAYMENT_CAPTURED", "PAYMENT", payment.getId(), "eventId=" + event.eventId());
                if (appointment.getStatus() == AppointmentStatus.PENDING_PAYMENT) {
                    appointmentService.confirmPaid(appointment, now);
                    return new WebhookResponse(WebhookOutcome.PROCESSED, "Payment captured, appointment confirmed");
                }
                // Reconciliation policy: money arrived for an appointment that is already cancelled/expired.
                // Never revive it (the slot may be taken); flag the money for refund instead.
                payment.requestRefund(now);
                audit.record(null, "LATE_PAYMENT_REFUND_PENDING", "PAYMENT", payment.getId(),
                        "appointmentStatus=" + appointment.getStatus());
                return new WebhookResponse(WebhookOutcome.PROCESSED, "Late payment; refund pending");
            }
            case FAILED -> {
                if (!payment.getStatus().isOpen()) {
                    // Out-of-order: a failure arriving after capture must not undo the capture.
                    return new WebhookResponse(WebhookOutcome.IGNORED, "Payment no longer open");
                }
                payment.transitionTo(PaymentStatus.FAILED, now);
                metrics.payment(provider.name(), "failed");
                audit.record(null, "PAYMENT_FAILED", "PAYMENT", payment.getId(), "eventId=" + event.eventId());
                return new WebhookResponse(WebhookOutcome.PROCESSED, "Payment failed");
            }
            case AUTHORIZED -> {
                if (payment.getStatus() != PaymentStatus.PENDING) {
                    return new WebhookResponse(WebhookOutcome.IGNORED, "Authorization not applicable");
                }
                payment.transitionTo(PaymentStatus.AUTHORIZED, now);
                return new WebhookResponse(WebhookOutcome.PROCESSED, "Payment authorized");
            }
            default -> {
                return new WebhookResponse(WebhookOutcome.IGNORED, "Unhandled event type");
            }
        }
    }

    private WebhookResponse applyRefund(Payment payment, ProviderEvent event, Instant now) {
        if (event.refundId() == null || !payment.getStatus().wasCaptured()
                || !Objects.equals(event.paymentId(), payment.getProviderPaymentId())) {
            return new WebhookResponse(WebhookOutcome.IGNORED, "Refund does not belong to the captured payment");
        }
        if (payment.getStatus() == PaymentStatus.REFUNDED) {
            return new WebhookResponse(WebhookOutcome.IGNORED, "Already refunded");
        }
        if (event.kind() == EventKind.REFUND_FAILED) {
            // Only the refund we are waiting for may fail; an older round's failure must not stop a retry.
            if (payment.getStatus() != PaymentStatus.REFUND_PENDING || !event.refundId().equals(payment.getProviderRefundId())) {
                return new WebhookResponse(WebhookOutcome.IGNORED, "Not the current refund");
            }
            refunds.markFailed(payment, "The provider reported the refund as failed", now);
            return new WebhookResponse(WebhookOutcome.PROCESSED, "Refund failed");
        }
        if (event.amountMinor() != toMinor(payment) || !payment.getCurrency().equalsIgnoreCase(event.currency())) {
            audit.record(null, "PARTIAL_REFUND_IGNORED", "PAYMENT", payment.getId(), "refundId=" + event.refundId());
            return new WebhookResponse(WebhookOutcome.IGNORED, "Not a full refund");
        }
        // CAPTURED here means someone refunded it in the provider's dashboard: record it, keep the appointment.
        if (payment.getStatus() == PaymentStatus.CAPTURED) payment.requestRefund(now);
        refunds.markRefunded(payment, event.refundId(), now);
        return new WebhookResponse(WebhookOutcome.PROCESSED, "Payment refunded");
    }

    private static ApiException providerUnavailable(PaymentProviderException e) {
        log.warn("Payment provider call failed: {}", e.getMessage());
        return new ApiException(HttpStatus.BAD_GATEWAY, "PAYMENT_PROVIDER_UNAVAILABLE",
                "The payment provider is not responding. Please try again in a moment.");
    }

    private PaymentDto dto(Payment p) {
        return PaymentDto.from(p, provider(p.getProvider()).checkoutKey(), null);
    }

    /** May call the provider, so never inside a transaction. */
    private PaymentDto withCheckoutUrl(Payment p) {
        PaymentProvider provider = provider(p.getProvider());
        try {
            return PaymentDto.from(p, provider.checkoutKey(), provider.checkoutUrl(p.getProviderOrderId()));
        } catch (PaymentProviderException e) {
            throw providerUnavailable(e);
        }
    }

    PaymentProvider provider(String name) { return providers.get(name); }

    static long toMinor(Payment p) {
        return p.getAmount().movePointRight(2).longValueExact();
    }
}
