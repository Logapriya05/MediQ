package com.mediq.payment;

import java.util.List;
import java.util.Optional;

/**
 * Adapter for an external payment provider. The rest of the code only talks to this interface.
 * Methods that do network I/O throw {@link PaymentProviderException} and must be called OUTSIDE any DB transaction.
 */
public interface PaymentProvider {
    String name();

    /** Name of the HTTP header carrying the webhook signature. */
    String signatureHeader();

    /** Header carrying the provider's unique event id, or null when the id is part of the body. */
    default String eventIdHeader() { return null; }

    /** Public key the browser needs to open the provider's checkout, or null. Never a secret. */
    default String checkoutKey() { return null; }

    /**
     * Creates an order at the provider.
     * @param returnUrl page of our site to come back to, with a query string; used by providers with their own page
     */
    String createOrder(String internalReference, long amountMinor, String currency, String returnUrl);

    /** The provider's own payment page for an unpaid order, or null when checkout opens inside our site. */
    default String checkoutUrl(String orderId) { return null; }

    /** True when an unpaid order can never be paid any more, so paying again needs a new one. */
    default boolean isExpired(String orderId) { return false; }

    /**
     * Stops further payment on an order whose slot is about to be released. Does nothing if the order is already paid or
     * closed, or if the provider cannot close orders. Returning normally does not mean "unpaid": ask fetchPayments next.
     */
    default void closeOrder(String orderId) {}

    /** Asks the provider which payments were made for an order (server to server, so it can be trusted). */
    default List<ProviderEvent> fetchPayments(String orderId) { return List.of(); }

    /** Refunds a captured payment in full. Repeating the call with the same key never refunds twice. */
    RefundResult refund(String providerPaymentId, long amountMinor, String idempotencyKey);

    /** Current state of a refund created earlier. */
    RefundResult fetchRefund(String refundId);

    /** Constant-time verification of the webhook signature over the exact raw request body. */
    boolean verifySignature(String rawBody, String signature);

    /**
     * Parses a verified webhook body; empty if it is malformed.
     * @param eventId value of {@link #eventIdHeader()}, or null
     */
    Optional<ProviderEvent> parse(String rawBody, String eventId);

    enum EventKind {
        AUTHORIZED, CAPTURED, FAILED, REFUND_PROCESSED, REFUND_FAILED, UNKNOWN;

        boolean isRefund() { return this == REFUND_PROCESSED || this == REFUND_FAILED; }
    }

    /** For refund events, amountMinor is the refunded amount. refundId is null for payment events. */
    record ProviderEvent(String eventId, String rawType, EventKind kind, String orderId, String paymentId,
                         long amountMinor, String currency, String refundId) {}

    enum RefundState { PENDING, PROCESSED, FAILED }

    record RefundResult(String refundId, RefundState state) {}
}
