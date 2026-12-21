package com.mediq.payment;

import com.mediq.auth.CurrentUser;
import com.mediq.common.RateLimited;
import com.mediq.payment.PaymentDtos.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class PaymentController {
    private final PaymentService service;

    public PaymentController(PaymentService service) { this.service = service; }

    @PostMapping("/appointments/{appointmentId}/payment-order")
    @RateLimited(name = "payment-order", limit = 10, windowSeconds = 60)
    @PreAuthorize("hasRole('PATIENT')")
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentDto createOrder(@PathVariable Long appointmentId,
                                  @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                  Authentication auth) {
        String key = idempotencyKey == null || idempotencyKey.isBlank() ? null
                : idempotencyKey.trim().substring(0, Math.min(idempotencyKey.trim().length(), 100));
        return service.createOrder(CurrentUser.from(auth), appointmentId, key);
    }

    @GetMapping("/appointments/{appointmentId}/payment")
    public PaymentDto payment(@PathVariable Long appointmentId, Authentication auth) {
        return service.latestForAppointment(CurrentUser.from(auth), appointmentId);
    }

    /**
     * Called by the browser when the provider's checkout closes. It carries no payment data on purpose:
     * the server asks the provider itself what happened. Covers a delayed or unreachable webhook.
     */
    @PostMapping("/appointments/{appointmentId}/payment/sync")
    @RateLimited(name = "payment-sync", limit = 30, windowSeconds = 60)
    @PreAuthorize("hasRole('PATIENT')")
    public PaymentDto sync(@PathVariable Long appointmentId, Authentication auth) {
        return service.syncWithProvider(CurrentUser.from(auth), appointmentId);
    }

    /**
     * Provider webhook. Body is read as a raw String: the signature is computed over the exact
     * bytes the provider sent, so we must verify BEFORE any JSON (re)serialisation.
     */
    @PostMapping(value = "/payments/webhooks/{provider}", consumes = "application/json")
    public WebhookResponse webhook(@PathVariable String provider, @RequestBody String rawBody, HttpServletRequest request) {
        PaymentProvider p = service.provider(provider);
        String eventId = p.eventIdHeader() == null ? null : request.getHeader(p.eventIdHeader());
        return service.handleWebhook(provider, rawBody, request.getHeader(p.signatureHeader()), eventId);
    }
}
