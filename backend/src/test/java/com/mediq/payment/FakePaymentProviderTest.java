package com.mediq.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediq.common.MediqProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FakePaymentProviderTest {
    private final FakePaymentProvider provider = new FakePaymentProvider(
            new MediqProperties(null, null, null,
                    new MediqProperties.Payments("fake", 1000, 1000, new MediqProperties.Payments.Fake("test-secret", true), null, null), null, null, null, null, null),
            new ObjectMapper());

    private static final String BODY = """
            {"id":"evt_1","type":"payment.captured","data":{"orderId":"o1","paymentId":"p1","amountMinor":50000,"currency":"INR"}}""";

    @Test
    void acceptsCorrectSignatureOnly() {
        String sig = provider.sign(BODY);
        assertThat(provider.verifySignature(BODY, sig)).isTrue();
        assertThat(provider.verifySignature(BODY, sig.toUpperCase())).isTrue();
        assertThat(provider.verifySignature(BODY + " ", sig)).isFalse(); // any byte change breaks it
        assertThat(provider.verifySignature(BODY, null)).isFalse();
        assertThat(provider.verifySignature(BODY, "deadbeef")).isFalse();
    }

    @Test
    void parsesEvent() {
        var e = provider.parse(BODY, null).orElseThrow();
        assertThat(e.kind()).isEqualTo(PaymentProvider.EventKind.CAPTURED);
        assertThat(e.amountMinor()).isEqualTo(50000);
        assertThat(provider.parse("{not json", null)).isEmpty();
        assertThat(provider.parse("{\"id\":\"x\"}", null)).isEmpty();
    }
}
