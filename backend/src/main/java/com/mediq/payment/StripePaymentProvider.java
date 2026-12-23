package com.mediq.payment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediq.common.MediqProperties;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Stripe Checkout, test mode only: live keys are refused at startup. The "order" is a Checkout Session, and the
 * patient pays on Stripe's own page.
 * Docs: https://docs.stripe.com/api/checkout/sessions and https://docs.stripe.com/webhooks/signature
 */
@Component
public class StripePaymentProvider implements PaymentProvider {
    private static final String API_VERSION = "2026-12-16.endive";
    /** Stripe's minimum is 30 minutes. A payment that arrives after our shorter slot hold is refunded. */
    private static final Duration SESSION_LIFETIME = Duration.ofMinutes(31);
    /** Repeats of "create session" inside one window are the same request to Stripe. Short, because Stripe also repeats a saved error. */
    private static final Duration REPEAT_WINDOW = Duration.ofMinutes(2);
    private static final int IN_USE_RETRIES = 5;
    private static final Duration SIGNATURE_TOLERANCE = Duration.ofMinutes(5);

    private final MediqProperties.Payments.Stripe config;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final RestClient http;
    private final CircuitBreaker breaker = ProviderCircuitBreaker.create("stripe");

    public StripePaymentProvider(MediqProperties props, ObjectMapper mapper, RestClient.Builder builder, Clock clock) {
        this.config = props.payments().stripe();
        this.mapper = mapper;
        this.clock = clock;
        if (!isBlank(config.secretKey()) && !config.secretKey().matches("(sk|rk)_test_.+")) {
            throw new IllegalStateException("MEDIQ_STRIPE_SECRET_KEY must be a test mode key (sk_test_...)");
        }
        if (name().equals(props.payments().provider()) && isBlank(config.secretKey())) {
            throw new IllegalStateException("MEDIQ_PAYMENT_PROVIDER=stripe needs MEDIQ_STRIPE_SECRET_KEY");
        }
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        factory.setReadTimeout(Duration.ofSeconds(20));
        this.http = builder.baseUrl(config.baseUrl()).requestFactory(factory)
                .defaultHeader("Stripe-Version", API_VERSION)
                .defaultHeaders(h -> h.setBearerAuth(config.secretKey() == null ? "" : config.secretKey()))
                .build();
    }

    @Override public String name() { return "stripe"; }
    @Override public String signatureHeader() { return "Stripe-Signature"; }

    @Override
    public String createOrder(String internalReference, long amountMinor, String currency, String returnUrl) {
        // Stripe refuses a repeated key with different parameters, so the expiry must not change within the window either.
        long window = clock.instant().getEpochSecond() / REPEAT_WINDOW.toSeconds();
        Instant windowEnd = Instant.ofEpochSecond((window + 1) * REPEAT_WINDOW.toSeconds());
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("mode", "payment");
        form.add("client_reference_id", internalReference);
        form.add("line_items[0][quantity]", "1");
        form.add("line_items[0][price_data][currency]", currency.toLowerCase());
        form.add("line_items[0][price_data][unit_amount]", Long.toString(amountMinor));
        form.add("line_items[0][price_data][product_data][name]", "MediQ appointment");
        form.add("payment_intent_data[description]", "MediQ appointment " + internalReference);
        form.add("payment_method_types[0]", "card");
        form.add("success_url", returnUrl + "&checkout=done");
        form.add("cancel_url", returnUrl + "&checkout=cancelled");
        form.add("expires_at", Long.toString(windowEnd.plus(SESSION_LIFETIME).getEpochSecond()));
        return requiredId(createSession(form, internalReference + "-" + window), "create session");
    }

    /** With the same key a repeat (double click, lost answer) gets the first session instead of creating a second one. */
    private JsonNode createSession(MultiValueMap<String, String> form, String idempotencyKey) {
        for (int attempt = 1; ; attempt++) {
            try {
                return call("create session", () -> http.post().uri("/v1/checkout/sessions")
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                        .retrieve().body(JsonNode.class));
            } catch (PaymentProviderException e) {
                // Another click with this key is still being answered: wait for its result.
                if (!"idempotency_key_in_use".equals(e.code()) || attempt > IN_USE_RETRIES) throw e;
                try {
                    Thread.sleep(300);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    /** Null once the session is paid or expired. */
    @Override
    public String checkoutUrl(String orderId) { return session(orderId).path("url").asText(null); }

    @Override
    public boolean isExpired(String orderId) { return "expired".equals(session(orderId).path("status").asText()); }

    @Override
    public void closeOrder(String orderId) {
        if (!isOpen(orderId)) return;
        try {
            call("expire session", () -> http.post().uri("/v1/checkout/sessions/{id}/expire", orderId)
                    .retrieve().body(JsonNode.class));
        } catch (PaymentProviderException e) {
            if (isOpen(orderId)) throw e; // otherwise it was paid or expired in the meantime
        }
    }

    private boolean isOpen(String orderId) { return "open".equals(session(orderId).path("status").asText()); }

    @Override
    public List<ProviderEvent> fetchPayments(String orderId) {
        JsonNode session = session(orderId);
        if (!isPaid(session)) return List.of();
        // Deterministic id: asking twice about the same payment is deduplicated like a repeated webhook.
        return List.of(sessionEvent("sync_" + session.path("payment_intent").asText(), "sync.paid", EventKind.CAPTURED, session));
    }

    @Override
    public RefundResult refund(String providerPaymentId, long amountMinor, String idempotencyKey) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("payment_intent", providerPaymentId);
        form.add("amount", Long.toString(amountMinor));
        try {
            return refundResult(call("refund", () -> http.post().uri("/v1/refunds")
                    .header("Idempotency-Key", idempotencyKey)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().body(JsonNode.class)));
        } catch (PaymentProviderException e) {
            if (!"charge_already_refunded".equals(e.code())) throw e;
            return existingRefund(providerPaymentId, e); // somebody refunded it in the Stripe dashboard
        }
    }

    private RefundResult existingRefund(String providerPaymentId, PaymentProviderException cause) {
        JsonNode refunds = call("list refunds", () -> http.get()
                .uri("/v1/refunds?payment_intent={id}&limit=100", providerPaymentId).retrieve().body(JsonNode.class));
        for (JsonNode refund : refunds.path("data")) {
            RefundResult result = refundResult(refund);
            if (result.state() != RefundState.FAILED) return result;
        }
        throw cause;
    }

    @Override
    public RefundResult fetchRefund(String refundId) {
        return refundResult(call("fetch refund", () -> http.get().uri("/v1/refunds/{id}", refundId)
                .retrieve().body(JsonNode.class)));
    }

    /** Header format: "t=<unix seconds>,v1=<hex>[,v1=<hex>]"; each v1 signs "<t>.<body>". */
    @Override
    public boolean verifySignature(String rawBody, String signature) {
        if (signature == null) return false;
        String timestamp = null;
        for (String part : signature.split(",")) {
            if (part.trim().startsWith("t=")) timestamp = part.trim().substring(2);
        }
        if (timestamp == null || !timestamp.matches("\\d{1,12}")) return false;
        Duration age = Duration.between(Instant.ofEpochSecond(Long.parseLong(timestamp)), clock.instant()).abs();
        if (age.compareTo(SIGNATURE_TOLERANCE) > 0) return false; // replay of an old delivery
        for (String part : signature.split(",")) {
            if (part.trim().startsWith("v1=")
                    && HmacSignature.matches(config.webhookSecret(), timestamp + "." + rawBody, part.trim().substring(3))) {
                return true;
            }
        }
        return false;
    }

    /** Refund events are not used: the refund worker asks Stripe itself. */
    @Override
    public Optional<ProviderEvent> parse(String rawBody, String eventIdHeader) {
        JsonNode root;
        try {
            root = mapper.readTree(rawBody);
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
        String id = root.path("id").asText("");
        String type = root.path("type").asText("");
        if (id.isBlank() || type.isBlank()) return Optional.empty();
        JsonNode session = root.path("data").path("object");
        EventKind kind = switch (type) {
            // "completed" can arrive before the money does; then "async_payment_succeeded" follows.
            case "checkout.session.completed", "checkout.session.async_payment_succeeded" ->
                    isPaid(session) ? EventKind.CAPTURED : EventKind.UNKNOWN;
            case "checkout.session.async_payment_failed", "checkout.session.expired" -> EventKind.FAILED;
            default -> EventKind.UNKNOWN;
        };
        return Optional.of(sessionEvent(id, type, kind, session));
    }

    private JsonNode session(String id) {
        return call("fetch session", () -> http.get().uri("/v1/checkout/sessions/{id}", id).retrieve().body(JsonNode.class));
    }

    private static boolean isPaid(JsonNode session) { return "paid".equals(session.path("payment_status").asText()); }

    private static ProviderEvent sessionEvent(String eventId, String type, EventKind kind, JsonNode session) {
        return new ProviderEvent(eventId, type, kind, session.path("id").asText(null),
                session.path("payment_intent").asText(null), session.path("amount_total").asLong(-1),
                session.path("currency").asText(""), null);
    }

    private static RefundResult refundResult(JsonNode refund) {
        return new RefundResult(requiredId(refund, "refund"), switch (refund.path("status").asText("")) {
            case "succeeded" -> RefundState.PROCESSED;
            case "failed", "canceled" -> RefundState.FAILED;
            default -> RefundState.PENDING;
        });
    }

    private JsonNode call(String action, Supplier<JsonNode> request) {
        if (isBlank(config.secretKey())) {
            throw new PaymentProviderException("Stripe " + action + ": the API key is not configured", null);
        }
        try {
            JsonNode body = breaker.executeSupplier(request);
            if (body == null) throw new PaymentProviderException("Stripe " + action + ": empty response", null);
            return body;
        } catch (CallNotPermittedException e) {
            throw new PaymentProviderException("Stripe " + action + ": not sent, because recent calls failed", e);
        } catch (RestClientResponseException e) {
            String reason;
            try {
                // The code, not the message: Stripe's messages can quote part of the API key.
                JsonNode error = mapper.readTree(e.getResponseBodyAsString()).path("error");
                reason = error.path("code").asText(error.path("type").asText(""));
            } catch (JsonProcessingException notJson) {
                reason = "";
            }
            throw new PaymentProviderException("Stripe " + action + ": HTTP " + e.getStatusCode().value() + " " + reason, reason, e);
        } catch (RestClientException e) {
            throw new PaymentProviderException("Stripe " + action + ": no usable response", e);
        }
    }

    private static String requiredId(JsonNode node, String action) {
        String id = node.path("id").asText("");
        if (id.isBlank()) throw new PaymentProviderException("Stripe " + action + ": response has no id", null);
        return id;
    }

    private static boolean isBlank(String s) { return s == null || s.isBlank(); }
}
