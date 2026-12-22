package com.mediq.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.AppointmentDto;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.appointment.AppointmentService;
import com.mediq.appointment.AppointmentStatus;
import com.mediq.auth.User;
import com.mediq.common.MediqProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The Stripe adapter against a local HTTP stub that answers like Stripe's API. */
class StripePaymentIT extends IntegrationTestBase {
    private static final String WEBHOOK_SECRET = "whsec_it";
    private static final String SESSION = "cs_test_IT1";
    private static final String URL = "https://checkout.stripe.com/c/pay/cs_test_IT1";

    record Call(String method, String path, String auth, String idempotencyKey, String form) {}

    private static final List<Call> calls = new CopyOnWriteArrayList<>();
    private static volatile String session;
    private static volatile int refundHttpStatus;
    private static final HttpServer stub = startStub();

    private static HttpServer startStub() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.createContext("/", ex -> {
                String path = ex.getRequestURI().getPath();
                calls.add(new Call(ex.getRequestMethod(), path, ex.getRequestHeaders().getFirst("Authorization"),
                        ex.getRequestHeaders().getFirst("Idempotency-Key"),
                        URLDecoder.decode(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), StandardCharsets.UTF_8)));
                boolean refund = path.startsWith("/v1/refunds");
                int code = refund ? refundHttpStatus : 200;
                String body = !refund ? session
                        : code == 200 ? "{\"id\":\"re_IT1\",\"status\":\"succeeded\"}"
                        : "{\"error\":{\"type\":\"api_error\",\"message\":\"Try again\"}}";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(code, bytes.length);
                ex.getResponseBody().write(bytes);
                ex.close();
            });
            s.start();
            return s;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void stripe(DynamicPropertyRegistry r) {
        r.add("mediq.payments.provider", () -> "stripe");
        r.add("mediq.payments.stripe.base-url", () -> "http://127.0.0.1:" + stub.getAddress().getPort());
        r.add("mediq.payments.stripe.secret-key", () -> "sk_test_it");
        r.add("mediq.payments.stripe.webhook-secret", () -> WEBHOOK_SECRET);
    }

    @AfterAll
    static void stopStub() { stub.stop(0); }

    @Autowired MockMvc mvc;
    @Autowired AppointmentService appointments;
    @Autowired PaymentService payments;
    @Autowired RefundService refunds;
    @Autowired PaymentReconciler reconciler;

    User patient;
    AppointmentDto appointment;

    @BeforeEach
    void book() {
        calls.clear();
        refundHttpStatus = 200;
        session = sessionJson("unpaid", 50000);
        User doctor = doctor("doc@test");
        patient = patient("p@test");
        appointment = appointments.book(as(patient), new BookAppointmentRequest(doctor.getId(), tomorrowAt(11, 0), null), null).appointment();
        payments.createOrder(as(patient), appointment.id(), "idem-1", "http://localhost:5173");
    }

    private static String sessionJson(String paymentStatus, long amount) {
        boolean paid = paymentStatus.equals("paid");
        return """
                {"id":"%s","url":%s,"payment_status":"%s","payment_intent":%s,"amount_total":%d,"currency":"inr"}"""
                .formatted(SESSION, paid ? "null" : "\"" + URL + "\"", paymentStatus, paid ? "\"pi_IT1\"" : "null", amount);
    }

    private static String event(String id, String type, String session) {
        return "{\"id\":\"" + id + "\",\"type\":\"" + type + "\",\"data\":{\"object\":" + session + "}}";
    }

    private static String signature(String secret, String body, long timestamp) {
        return "t=" + timestamp + ",v1=" + HmacSignature.sign(secret, timestamp + "." + body) + ",v0=ignored";
    }

    private String send(String body) throws Exception {
        return mvc.perform(post("/api/v1/payments/webhooks/stripe").contentType(MediaType.APPLICATION_JSON)
                        .header("Stripe-Signature", signature(WEBHOOK_SECRET, body, Instant.now().getEpochSecond())).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private void sync() throws Exception {
        mvc.perform(post("/api/v1/appointments/" + appointment.id() + "/payment/sync").header("Authorization", bearer(patient)))
                .andExpect(status().isOk());
    }

    private AppointmentStatus appointmentStatus() { return appointments.get(as(patient), appointment.id()).status(); }
    private PaymentStatus paymentStatus() { return payments.latestForAppointment(as(patient), appointment.id()).status(); }

    @Test
    void sessionIsCreatedWithServerAmountAndReturnsToTheSite() {
        Call c = calls.get(0);
        assertThat(c.path()).isEqualTo("/v1/checkout/sessions");
        assertThat(c.auth()).isEqualTo("Bearer sk_test_it");
        assertThat(c.form()).contains("[unit_amount]=50000", "[currency]=inr", "mode=payment",
                "success_url=http://localhost:5173/my-appointments?appointment=" + appointment.id() + "&checkout=done");
    }

    @Test
    void payingAgainReturnsTheSameSessionPage() throws Exception {
        mvc.perform(post("/api/v1/appointments/" + appointment.id() + "/payment-order")
                        .header("Authorization", bearer(patient)).header("Idempotency-Key", "idem-1"))
                .andExpect(status().is2xxSuccessful())
                .andExpect(jsonPath("$.providerOrderId").value(SESSION))
                .andExpect(jsonPath("$.checkoutUrl").value(URL));
        assertThat(calls.stream().filter(c -> c.method().equals("POST"))).hasSize(1);
    }

    @Test
    void syncConfirmsOnlyWhenStripeSaysPaid() throws Exception {
        sync();
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.PENDING_PAYMENT);
        session = sessionJson("paid", 50000);
        sync();
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
        assertThat(send(event("evt_1", "checkout.session.completed", session))).contains("IGNORED");
    }

    @Test
    void syncRefusesAWrongAmount() throws Exception {
        session = sessionJson("paid", 100);
        sync();
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.PENDING_PAYMENT);
    }

    @Test
    void signedWebhookConfirmsOnce() throws Exception {
        assertThat(send(event("evt_0", "checkout.session.completed", session))).contains("IGNORED"); // not paid yet
        String body = event("evt_1", "checkout.session.completed", sessionJson("paid", 50000));
        assertThat(send(body)).contains("PROCESSED");
        assertThat(send(body)).contains("DUPLICATE");
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
    }

    @Test
    void forgedOrReplayedWebhooksAreRefused() throws Exception {
        String body = event("evt_1", "checkout.session.completed", sessionJson("paid", 50000));
        long now = Instant.now().getEpochSecond();
        for (String header : List.of(signature("wrong", body, now), signature(WEBHOOK_SECRET, body, now - 3600), "t=,v1=", "junk")) {
            mvc.perform(post("/api/v1/payments/webhooks/stripe").contentType(MediaType.APPLICATION_JSON)
                    .header("Stripe-Signature", header).content(body)).andExpect(status().isUnauthorized());
        }
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.PENDING_PAYMENT);
    }

    @Test
    void cancellingAPaidAppointmentRefundsItWithAStableKey() throws Exception {
        session = sessionJson("paid", 50000);
        sync();
        appointments.cancel(as(patient), appointment.id(), null);
        calls.clear();
        refundHttpStatus = 503;
        refunds.processDue();
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
        refundHttpStatus = 200;
        jdbc.update("UPDATE payments SET refund_next_attempt_at = now() - interval '1 second'");
        refunds.processDue();
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(calls).hasSize(2).allSatisfy(c -> assertThat(c.form()).contains("payment_intent=pi_IT1", "amount=50000"));
        assertThat(calls.get(0).idempotencyKey()).isNotBlank().isEqualTo(calls.get(1).idempotencyKey());
    }

    // --- The patient pays, closes the tab, and no webhook is set up ---

    private void reconcileNow() {
        jdbc.update("UPDATE payments SET reconcile_next_at = now() - interval '1 second' WHERE reconcile_next_at IS NOT NULL");
        reconciler.checkDue();
    }

    @Test
    void reconciliationConfirmsAPaymentNobodyReported() {
        reconcileNow();
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.PENDING_PAYMENT); // not paid yet, so ask again later
        session = sessionJson("paid", 50000);
        reconcileNow();
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.CAPTURED);
        calls.clear();
        reconcileNow();
        assertThat(calls).isEmpty();
    }

    /** Possible for every Stripe payment: the session outlives the slot hold. */
    @Test
    void reconciliationRefundsAPaymentMadeAfterTheHoldExpired() {
        jdbc.update("UPDATE appointments SET expires_at = now() - interval '1 minute'");
        assertThat(appointments.expireStalePendingAppointments()).isEqualTo(1);
        session = sessionJson("paid", 50000);
        reconcileNow();
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
        refunds.processDue();
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.EXPIRED);
        assertThat(calls).anySatisfy(c -> assertThat(c.form()).contains("payment_intent=pi_IT1", "amount=50000"));
    }

    @Test
    void liveOrMissingKeysAreRefusedAtStartup() {
        assertThatThrownBy(() -> provider("sk_live_x")).hasMessageContaining("test mode key").hasMessageNotContaining("sk_live_x");
        assertThatThrownBy(() -> provider("")).hasMessageContaining("MEDIQ_STRIPE_SECRET_KEY");
    }

    private static StripePaymentProvider provider(String key) {
        var config = new MediqProperties.Payments.Stripe("http://localhost", key, "");
        return new StripePaymentProvider(new MediqProperties(null, null, null,
                new MediqProperties.Payments("stripe", 1000, 1000, null, null, config), null, null, null, null),
                new ObjectMapper(), RestClient.builder(), Clock.systemUTC());
    }
}
