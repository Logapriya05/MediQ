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
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Razorpay, Test Mode only: live keys are refused at startup.
 * Docs: https://razorpay.com/docs/webhooks/validate-test and https://razorpay.com/docs/api/refunds
 */
@Component
public class RazorpayPaymentProvider implements PaymentProvider {
    private final MediqProperties.Payments.Razorpay config;
    private final ObjectMapper mapper;
    private final RestClient http;
    private final CircuitBreaker breaker = ProviderCircuitBreaker.create("razorpay");

    public RazorpayPaymentProvider(MediqProperties props, ObjectMapper mapper, RestClient.Builder builder) {
        this.config = props.payments().razorpay();
        this.mapper = mapper;
        if (!isBlank(config.keyId()) && !config.keyId().startsWith("rzp_test_")) {
            throw new IllegalStateException("MEDIQ_RAZORPAY_KEY_ID must be a Test Mode key (rzp_test_...)");
        }
        if (name().equals(props.payments().provider())
                && (isBlank(config.keyId()) || isBlank(config.keySecret()) || isBlank(config.webhookSecret()))) {
            throw new IllegalStateException("MEDIQ_PAYMENT_PROVIDER=razorpay needs MEDIQ_RAZORPAY_KEY_ID, "
                    + "MEDIQ_RAZORPAY_KEY_SECRET and MEDIQ_RAZORPAY_WEBHOOK_SECRET");
        }
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        factory.setReadTimeout(Duration.ofSeconds(20));
        this.http = builder.baseUrl(config.baseUrl()).requestFactory(factory)
                .defaultHeaders(h -> h.setBasicAuth(nullToEmpty(config.keyId()), nullToEmpty(config.keySecret())))
                .build();
    }

    @Override public String name() { return "razorpay"; }
    @Override public String signatureHeader() { return "X-Razorpay-Signature"; }
    @Override public String eventIdHeader() { return "X-Razorpay-Event-Id"; }
    @Override public String checkoutKey() { return config.keyId(); }

    @Override
    public String createOrder(String internalReference, long amountMinor, String currency, String returnUrl) {
        JsonNode order = call("create order", () -> http.post().uri("/v1/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("amount", amountMinor, "currency", currency, "receipt", internalReference,
                        // Capture automatically, whatever the account's dashboard setting is.
                        "payment", Map.of("capture", "automatic",
                                "capture_options", Map.of("automatic_expiry_period", 12, "refund_speed", "normal"))))
                .retrieve().body(JsonNode.class));
        return requiredId(order, "create order");
    }

    @Override
    public List<ProviderEvent> fetchPayments(String orderId) {
        JsonNode list = call("fetch payments", () -> http.get().uri("/v1/orders/{id}/payments", orderId)
                .retrieve().body(JsonNode.class));
        List<ProviderEvent> events = new ArrayList<>();
        for (JsonNode p : list.path("items")) {
            String status = p.path("status").asText();
            EventKind kind = switch (status) {
                case "authorized" -> EventKind.AUTHORIZED;
                case "captured" -> EventKind.CAPTURED;
                case "failed" -> EventKind.FAILED;
                default -> EventKind.UNKNOWN; // "refunded" too: that money already went back, so it confirms nothing
            };
            // Deterministic id: asking twice about the same payment is deduplicated like a repeated webhook.
            events.add(paymentEvent("sync_" + p.path("id").asText() + "_" + kind, "sync." + status, kind, p));
        }
        return events;
    }

    @Override
    public RefundResult refund(String providerPaymentId, long amountMinor, String idempotencyKey) {
        return refundResult(call("refund", () -> http.post().uri("/v1/payments/{id}/refund", providerPaymentId)
                .header("X-Refund-Idempotency", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("amount", amountMinor, "speed", "normal"))
                .retrieve().body(JsonNode.class)));
    }

    @Override
    public RefundResult fetchRefund(String refundId) {
        return refundResult(call("fetch refund", () -> http.get().uri("/v1/refunds/{id}", refundId)
                .retrieve().body(JsonNode.class)));
    }

    @Override
    public boolean verifySignature(String rawBody, String signature) {
        return HmacSignature.matches(config.webhookSecret(), rawBody, signature);
    }

    @Override
    public Optional<ProviderEvent> parse(String rawBody, String eventIdHeader) {
        JsonNode root;
        try {
            root = mapper.readTree(rawBody);
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
        String type = root.path("event").asText("");
        if (type.isBlank()) return Optional.empty();
        // The header is not covered by the signature. That is fine: a replay under a new id is still harmless,
        // because the payment state machine ignores a second capture or refund.
        String eventId = isBlank(eventIdHeader) || eventIdHeader.length() > 100 ? "sha256_" + sha256(rawBody) : eventIdHeader;

        JsonNode payment = root.path("payload").path("payment").path("entity");
        JsonNode refund = root.path("payload").path("refund").path("entity");
        return Optional.of(switch (type) {
            case "payment.authorized" -> paymentEvent(eventId, type, EventKind.AUTHORIZED, payment);
            case "payment.captured" -> paymentEvent(eventId, type, EventKind.CAPTURED, payment);
            case "payment.failed" -> paymentEvent(eventId, type, EventKind.FAILED, payment);
            case "refund.processed" -> refundEvent(eventId, type, EventKind.REFUND_PROCESSED, payment, refund);
            case "refund.failed" -> refundEvent(eventId, type, EventKind.REFUND_FAILED, payment, refund);
            default -> new ProviderEvent(eventId, type, EventKind.UNKNOWN, null, null, 0, null, null);
        });
    }

    private static ProviderEvent paymentEvent(String eventId, String type, EventKind kind, JsonNode payment) {
        return new ProviderEvent(eventId, type, kind, payment.path("order_id").asText(null), payment.path("id").asText(null),
                payment.path("amount").asLong(-1), payment.path("currency").asText(""), null);
    }

    private static ProviderEvent refundEvent(String eventId, String type, EventKind kind, JsonNode payment, JsonNode refund) {
        // captured=false marks Razorpay's own auto-refund of a payment we never captured: not our refund.
        EventKind effective = payment.path("captured").asBoolean(true) ? kind : EventKind.UNKNOWN;
        return new ProviderEvent(eventId, type, effective, payment.path("order_id").asText(null),
                refund.path("payment_id").asText(null), refund.path("amount").asLong(-1),
                refund.path("currency").asText(""), refund.path("id").asText(null));
    }

    private static RefundResult refundResult(JsonNode refund) {
        return new RefundResult(requiredId(refund, "refund"), switch (refund.path("status").asText("")) {
            case "processed" -> RefundState.PROCESSED;
            case "failed" -> RefundState.FAILED;
            default -> RefundState.PENDING;
        });
    }

    private JsonNode call(String action, Supplier<JsonNode> request) {
        if (isBlank(config.keyId()) || isBlank(config.keySecret())) {
            throw new PaymentProviderException("Razorpay " + action + ": API keys are not configured", null);
        }
        try {
            JsonNode body = breaker.executeSupplier(request);
            if (body == null) throw new PaymentProviderException("Razorpay " + action + ": empty response", null);
            return body;
        } catch (CallNotPermittedException e) {
            throw new PaymentProviderException("Razorpay " + action + ": not sent, because recent calls failed", e);
        } catch (RestClientResponseException e) {
            String reason;
            try {
                reason = mapper.readTree(e.getResponseBodyAsString()).path("error").path("description").asText("");
            } catch (JsonProcessingException notJson) {
                reason = "";
            }
            throw new PaymentProviderException("Razorpay " + action + ": HTTP " + e.getStatusCode().value() + " " + reason, e);
        } catch (RestClientException e) {
            throw new PaymentProviderException("Razorpay " + action + ": no usable response", e);
        }
    }

    private static String requiredId(JsonNode node, String action) {
        String id = node.path("id").asText("");
        if (id.isBlank()) throw new PaymentProviderException("Razorpay " + action + ": response has no id", null);
        return id;
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean isBlank(String s) { return s == null || s.isBlank(); }
    private static String nullToEmpty(String s) { return s == null ? "" : s; }
}
