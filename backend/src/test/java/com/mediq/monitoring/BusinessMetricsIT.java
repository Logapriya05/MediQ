package com.mediq.monitoring;

import com.mediq.IntegrationTestBase;
import com.mediq.auth.User;
import com.mediq.payment.FakePaymentProvider;
import com.mediq.payment.PaymentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class BusinessMetricsIT extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired PaymentService payments;
    @Autowired FakePaymentProvider fake;

    private JsonNode business(String admin) throws Exception {
        return json.readTree(mvc.perform(get("/api/v1/admin/system").header("Authorization", admin)).andReturn().getResponse().getContentAsString()).get("business");
    }

    /** The counters are shared with the other test classes, so compare before and after. */
    private static Map<String, Long> increase(JsonNode before, JsonNode after) {
        Map<String, Long> result = new TreeMap<>();
        after.properties().forEach(e -> {
            long n = e.getValue().asLong() - (before.has(e.getKey()) ? before.get(e.getKey()).asLong() : 0);
            if (n != 0) result.put(e.getKey(), n);
        });
        return result;
    }

    private void book(User p, User d, Instant start, String key) throws Exception {
        mvc.perform(post("/api/v1/appointments").header("Authorization", bearer(p)).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"doctorId\":" + d.getId() + ",\"startAt\":\"" + start + "\"}"));
    }

    private void webhook(String body, String signature) throws Exception {
        mvc.perform(post("/api/v1/payments/webhooks/fake").contentType(MediaType.APPLICATION_JSON).header("X-MediQ-Signature", signature).content(body));
    }

    @Test
    void countsConflictsPaymentsAndWebhookResults() throws Exception {
        User p = patient("p@test");
        User d = doctor("d@test");
        String admin = bearer(admin());
        JsonNode before = business(admin);

        book(p, d, tomorrowAt(10, 0), "k1");
        book(p, d, tomorrowAt(10, 0), "k1");
        book(patient("late@test"), d, tomorrowAt(10, 0), "k1");
        book(p, d, tomorrowAt(11, 0), "k1");

        String order = payments.createOrder(as(p), 1L, null, "http://localhost").providerOrderId();
        String body = """
                {"id":"evt_metrics","type":"payment.captured","data":{"orderId":"%s","paymentId":"pay_1","amountMinor":%d,"currency":"INR"}}""";
        String wrongAmount = body.replace("evt_metrics", "evt_wrong").formatted(order, 1);
        String paid = body.formatted(order, 50000);
        webhook(wrongAmount, fake.sign(wrongAmount));
        webhook(paid, "forged");
        webhook(paid, fake.sign(paid));
        webhook(paid, fake.sign(paid));

        JsonNode after = business(admin);
        assertThat(increase(before.get("bookings"), after.get("bookings"))).isEqualTo(Map.of("booked", 1L, "replayed", 1L, "conflict", 1L, "refused", 1L));
        assertThat(increase(before.get("payments"), after.get("payments"))).isEqualTo(Map.of("captured", 1L));
        assertThat(increase(before.get("webhooks"), after.get("webhooks")))
                .isEqualTo(Map.of("processed", 1L, "duplicate", 1L, "rejected", 1L, "invalid_signature", 1L));
    }
}
