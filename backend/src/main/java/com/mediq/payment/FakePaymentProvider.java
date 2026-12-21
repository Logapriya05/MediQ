package com.mediq.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediq.common.MediqProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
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
    private final byte[] secret;
    private final ObjectMapper mapper;

    public FakePaymentProvider(MediqProperties props, ObjectMapper mapper) {
        this.secret = props.payments().fake().webhookSecret().getBytes(StandardCharsets.UTF_8);
        this.mapper = mapper;
    }

    @Override public String name() { return "fake"; }

    @Override public String signatureHeader() { return "X-MediQ-Signature"; }

    @Override
    public String createOrder(String internalReference, long amountMinor, String currency) {
        return "order_fake_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
    }

    public String sign(String rawBody) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(rawBody.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC unavailable", e);
        }
    }

    @Override
    public boolean verifySignature(String rawBody, String signature) {
        if (signature == null || signature.isBlank()) return false;
        byte[] expected = sign(rawBody).getBytes(StandardCharsets.US_ASCII);
        byte[] actual = signature.trim().toLowerCase().getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, actual); // constant time: no timing side channel
    }

    @Override
    public Optional<ProviderEvent> parse(String rawBody) {
        try {
            JsonNode root = mapper.readTree(rawBody);
            JsonNode data = root.path("data");
            String type = root.path("type").asText("");
            EventKind kind = switch (type) {
                case "payment.authorized" -> EventKind.AUTHORIZED;
                case "payment.captured" -> EventKind.CAPTURED;
                case "payment.failed" -> EventKind.FAILED;
                default -> EventKind.UNKNOWN;
            };
            String id = root.path("id").asText("");
            String orderId = data.path("orderId").asText("");
            if (id.isBlank() || orderId.isBlank() || !data.path("amountMinor").canConvertToLong()) {
                return Optional.empty();
            }
            return Optional.of(new ProviderEvent(id, type, kind, orderId, data.path("paymentId").asText(null),
                    data.path("amountMinor").asLong(), data.path("currency").asText("")));
        } catch (Exception e) {
            return Optional.empty();
        }
    }
}
