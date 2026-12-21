package com.mediq.payment;

import com.mediq.appointment.Appointment;
import com.mediq.appointment.AppointmentService;
import com.mediq.appointment.AppointmentStatus;
import com.mediq.audit.AuditService;
import com.mediq.auth.CurrentUser;
import com.mediq.common.ApiException;
import com.mediq.payment.PaymentDtos.*;
import com.mediq.payment.PaymentProvider.ProviderEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Payment flow:
 *  1. Patient asks for a payment order -> server computes the amount from the appointment.
 *  2. Provider order is created OUTSIDE a DB transaction (no locks held during network I/O).
 *  3. The browser's redirect proves nothing. Only a signature-verified, deduplicated webhook
 *     moves money state and confirms the appointment.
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
    private final Map<String, PaymentProvider> providers;
    private final PaymentProvider defaultProvider;

    public PaymentService(PaymentRepository payments, AppointmentService appointmentService,
                          WebhookEventStore webhookEvents, AuditService audit, TransactionTemplate tx, Clock clock,
                          List<PaymentProvider> providerList, FakePaymentProvider defaultProvider) {
        this.payments = payments;
        this.appointmentService = appointmentService;
        this.webhookEvents = webhookEvents;
        this.audit = audit;
        this.tx = tx;
        this.clock = clock;
        this.providers = providerList.stream().collect(Collectors.toMap(PaymentProvider::name, Function.identity()));
        this.defaultProvider = defaultProvider;
    }

    public PaymentDto createOrder(CurrentUser caller, Long appointmentId, String idempotencyKey) {
        // Step 1 (transaction): validate and reserve an internal payment record.
        Payment payment = tx.execute(status -> {
            Instant now = clock.instant();
            Appointment a = appointmentService.lockAndLoad(appointmentId);
            if (!a.getPatient().getId().equals(caller.id())) throw ApiException.notFound("Appointment");
            if (idempotencyKey != null) {
                var existing = payments.findByAppointmentIdAndIdempotencyKey(appointmentId, idempotencyKey);
                if (existing.isPresent()) return existing.get();
            }
            if (a.getStatus() != AppointmentStatus.PENDING_PAYMENT) {
                throw ApiException.conflict("NOT_AWAITING_PAYMENT", "Appointment is " + a.getStatus());
            }
            if (a.getExpiresAt() != null && a.getExpiresAt().isBefore(now)) {
                throw ApiException.conflict("PAYMENT_WINDOW_EXPIRED", "The payment window for this slot has expired");
            }
            var open = payments.findByAppointmentIdForUpdate(appointmentId).stream()
                    .filter(p -> p.getStatus().isOpen()).findFirst();
            if (open.isPresent()) return open.get(); // one open order per appointment
            Payment p = new Payment(appointmentId, defaultProvider.name(), "pay_" + UUID.randomUUID(),
                    a.getFee(), a.getCurrency(), idempotencyKey, now);
            payments.save(p);
            audit.record(caller.id(), "PAYMENT_CREATED", "PAYMENT", p.getId(), "appointmentId=" + appointmentId);
            return p;
        });

        if (payment.getProviderOrderId() != null) return PaymentDto.from(payment);

        // Step 2 (no transaction): network call to the provider.
        PaymentProvider provider = provider(payment.getProvider());
        String orderId = provider.createOrder(payment.getInternalReference(), toMinor(payment), payment.getCurrency());

        // Step 3 (transaction): store the provider order id.
        return tx.execute(status -> {
            Payment p = payments.findById(payment.getId()).orElseThrow();
            if (p.getProviderOrderId() == null) {
                p.attachProviderOrder(orderId, clock.instant());
            }
            return PaymentDto.from(p);
        });
    }

    public PaymentDto latestForAppointment(CurrentUser caller, Long appointmentId) {
        return tx.execute(status -> {
            // Reuse the appointment ownership rule.
            appointmentService.get(caller, appointmentId);
            return payments.findFirstByAppointmentIdOrderByCreatedAtDesc(appointmentId)
                    .map(PaymentDto::from)
                    .orElseThrow(() -> ApiException.notFound("Payment"));
        });
    }

    /**
     * Webhook entry point. Order of checks matters:
     * signature (reject forgeries before touching the DB) -> parse -> dedupe -> validate -> transition.
     * Dedupe row and state change commit in ONE transaction: if processing fails, the event row
     * rolls back too and the provider's retry will be processed again.
     */
    public WebhookResponse handleWebhook(String providerName, String rawBody, String signature) {
        PaymentProvider provider = provider(providerName);
        if (!provider.verifySignature(rawBody, signature)) {
            log.warn("Rejected webhook with invalid signature for provider {}", providerName);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "Webhook signature verification failed");
        }
        ProviderEvent event = provider.parse(rawBody)
                .orElseThrow(() -> ApiException.badRequest("MALFORMED_EVENT", "Webhook payload is malformed"));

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
        // Lock order: appointment first, then payment (same order as cancel/expiry => no deadlocks).
        Long appointmentId = payments.findAppointmentIdByProviderOrder(provider.name(), event.orderId()).orElse(null);
        if (appointmentId == null) {
            return new WebhookResponse(WebhookOutcome.REJECTED, "Unknown order");
        }
        Appointment appointment = appointmentService.lockAndLoad(appointmentId);
        Payment payment = payments.findByProviderOrderForUpdate(provider.name(), event.orderId()).orElseThrow();
        if (event.amountMinor() != toMinor(payment) || !payment.getCurrency().equalsIgnoreCase(event.currency())) {
            audit.record(null, "PAYMENT_WEBHOOK_REJECTED", "PAYMENT", payment.getId(), "reason=amount_or_currency_mismatch");
            return new WebhookResponse(WebhookOutcome.REJECTED, "Amount or currency mismatch");
        }

        switch (event.kind()) {
            case CAPTURED -> {
                PaymentStatus s = payment.getStatus();
                if (s == PaymentStatus.CAPTURED || s == PaymentStatus.REFUND_PENDING || s == PaymentStatus.REFUNDED) {
                    return new WebhookResponse(WebhookOutcome.IGNORED, "Payment already captured");
                }
                payment.transitionTo(PaymentStatus.CAPTURED, now);
                payment.setProviderPaymentId(event.paymentId());
                audit.record(null, "PAYMENT_CAPTURED", "PAYMENT", payment.getId(), "eventId=" + event.eventId());
                if (appointment.getStatus() == AppointmentStatus.PENDING_PAYMENT) {
                    appointmentService.confirmPaid(appointment, now);
                    return new WebhookResponse(WebhookOutcome.PROCESSED, "Payment captured, appointment confirmed");
                }
                // Reconciliation policy: money arrived for an appointment that is already cancelled/expired.
                // Never revive it (the slot may be taken); flag the money for refund instead.
                payment.transitionTo(PaymentStatus.REFUND_PENDING, now);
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

    PaymentProvider provider(String name) {
        PaymentProvider p = providers.get(name);
        if (p == null) throw ApiException.notFound("Payment provider");
        return p;
    }

    static long toMinor(Payment p) {
        return p.getAmount().movePointRight(2).longValueExact();
    }
}
