package com.mediq.payment;

import java.util.Optional;

/**
 * Adapter for an external payment provider (Razorpay/Stripe/...). The rest of the code only
 * talks to this interface; tests and local development use FakePaymentProvider.
 */
public interface PaymentProvider {
    String name();

    /** Name of the HTTP header carrying the webhook signature. */
    String signatureHeader();

    /** Creates an order at the provider. Called OUTSIDE any database transaction. */
    String createOrder(String internalReference, long amountMinor, String currency);

    /** Constant-time verification of the webhook signature over the exact raw request body. */
    boolean verifySignature(String rawBody, String signature);

    /** Parses a verified webhook body; empty if it is malformed. */
    Optional<ProviderEvent> parse(String rawBody);

    enum EventKind { AUTHORIZED, CAPTURED, FAILED, UNKNOWN }

    record ProviderEvent(String eventId, String rawType, EventKind kind, String orderId, String paymentId,
                         long amountMinor, String currency) {}
}
