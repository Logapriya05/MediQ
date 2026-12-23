package com.mediq.payment;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.mediq.common.MediqProperties;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Local stand-in for a real provider. Signature scheme mirrors Razorpay's:
 * hex(HMAC-SHA256(webhookSecret, rawBody)) in the X-MediQ-Signature header.
 *
 * Event body:
 * {"id":"evt_..","type":"payment.captured","data":{"orderId":"..","paymentId":"..","amountMinor":50000,"currency":"INR"}}
 */
@Component
public class FakePaymentProvider implements PaymentProvider {
    private final String secret;
    private final ObjectMapper mapper;

    public FakePaymentProvider(MediqProperties props, ObjectMapper mapper) {
        this.secret = props.payments().fake().webhookSecret();
        this.mapper = mapper;
    }

    @Override public String name() { return "fake"; }

    @Override public String signatureHeader() { return "X-MediQ-Signature"; }

    @Override
    public String createOrder(String internalReference, long amountMinor, String currency, String returnUrl) {
        return "order_fake_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
    }

    /** Refunds succeed immediately; the id is derived from the key, so a repeated call returns the same refund. */
    @Override
    public RefundResult refund(String providerPaymentId, long amountMinor, String idempotencyKey) {
        return new RefundResult("rfnd_fake_" + idempotencyKey, RefundState.PROCESSED);
    }

    @Override
    public RefundResult fetchRefund(String refundId) { return new RefundResult(refundId, RefundState.PROCESSED); }

    public String sign(String rawBody) { return HmacSignature.sign(secret, rawBody); }

    @Override
    public boolean verifySignature(String rawBody, String signature) {
        return HmacSignature.matches(secret, rawBody, signature);
    }

    @Override
    public Optional<ProviderEvent> parse(String rawBody, String ignoredEventId) {
        try {
            JsonNode root = mapper.readTree(rawBody);
            JsonNode data = root.path("data");
            String type = root.path("type").asString("");
            EventKind kind = switch (type) {
                case "payment.authorized" -> EventKind.AUTHORIZED;
                case "payment.captured" -> EventKind.CAPTURED;
                case "payment.failed" -> EventKind.FAILED;
                default -> EventKind.UNKNOWN;
            };
            String id = root.path("id").asString("");
            String orderId = data.path("orderId").asString("");
            if (id.isBlank() || orderId.isBlank() || !data.path("amountMinor").canConvertToLong()) {
                return Optional.empty();
            }
            return Optional.of(new ProviderEvent(id, type, kind, orderId, data.path("paymentId").asString(null),
                    data.path("amountMinor").asLong(), data.path("currency").asString(""), null));
        } catch (Exception e) {
            return Optional.empty();
        }
    }
}
