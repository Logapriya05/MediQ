package com.mediq.payment;

import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.AppointmentDto;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.appointment.AppointmentService;
import com.mediq.appointment.AppointmentStatus;
import com.mediq.auth.User;
import com.mediq.payment.PaymentDtos.PaymentDto;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The Razorpay adapter and refund worker against a local HTTP stub that answers like Razorpay's API. */
class RazorpayPaymentIT extends IntegrationTestBase {
    private static final String WEBHOOK_SECRET = "it-webhook-secret";
    private static final String ORDER = "order_IT1";
    private static final String PAY = "pay_IT1";

    record Call(String method, String path, String auth, String refundKey, String body) {}

    private static final List<Call> calls = new CopyOnWriteArrayList<>();
    private static volatile int refundHttpStatus;
    private static volatile String refundStatus;
    private static volatile String orderPayments;
    private static volatile int ordersHttpStatus;
    private static final HttpServer stub = startStub();

    private static HttpServer startStub() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.createContext("/", ex -> {
                String path = ex.getRequestURI().getPath();
                calls.add(new Call(ex.getRequestMethod(), path, ex.getRequestHeaders().getFirst("Authorization"),
                        ex.getRequestHeaders().getFirst("X-Refund-Idempotency"),
                        new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                int code = 200;
                String body;
                if (path.equals("/v1/orders")) {
                    body = "{\"id\":\"" + ORDER + "\",\"status\":\"created\"}";
                } else if (path.endsWith("/payments")) {
                    code = ordersHttpStatus;
                    body = orderPayments;
                } else { // POST /v1/payments/{id}/refund and GET /v1/refunds/{id}
                    code = refundHttpStatus;
                    body = code == 200 ? "{\"id\":\"rfnd_IT1\",\"status\":\"" + refundStatus + "\"}"
                            : "{\"error\":{\"description\":\"Server is busy\"}}";
                }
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
    static void razorpay(DynamicPropertyRegistry r) {
        r.add("mediq.payments.provider", () -> "razorpay");
        r.add("mediq.payments.razorpay.base-url", () -> "http://127.0.0.1:" + stub.getAddress().getPort());
        r.add("mediq.payments.razorpay.key-id", () -> "rzp_test_it");
        r.add("mediq.payments.razorpay.key-secret", () -> "it-key-secret");
        r.add("mediq.payments.razorpay.webhook-secret", () -> WEBHOOK_SECRET);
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
    PaymentDto order;

    @BeforeEach
    void bookAndCreateOrder() {
        calls.clear();
        refundHttpStatus = 200;
        refundStatus = "processed";
        orderPayments = "{\"items\":[]}";
        ordersHttpStatus = 200;
        User doctor = doctor("doc@test");
        patient = patient("p@test");
        appointment = appointments.book(as(patient), new BookAppointmentRequest(doctor.getId(), tomorrowAt(11, 0), null), null).appointment();
        order = payments.createOrder(as(patient), appointment.id(), "idem-1", "http://localhost:5173");
    }

    private static String paymentEntity(String status, long amount) {
        return """
                {"id":"%s","order_id":"%s","amount":%d,"currency":"INR","status":"%s","captured":true}"""
                .formatted(PAY, ORDER, amount, status);
    }

    private static String paymentEvent(String type, long amount) {
        return "{\"entity\":\"event\",\"event\":\"" + type + "\",\"payload\":{\"payment\":{\"entity\":"
                + paymentEntity("captured", amount) + "}}}";
    }

    private static String refundEvent(String type, String refundId, long amount) {
        return """
                {"entity":"event","event":"%s","payload":{"refund":{"entity":{"id":"%s","payment_id":"%s","amount":%d,"currency":"INR"}},
                "payment":{"entity":%s}}}""".formatted(type, refundId, PAY, amount, paymentEntity("captured", 50000));
    }

    private String send(String eventId, String body) throws Exception {
        return mvc.perform(post("/api/v1/payments/webhooks/razorpay").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", HmacSignature.sign(WEBHOOK_SECRET, body))
                        .header("X-Razorpay-Event-Id", eventId).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private void payAndCancel() throws Exception {
        send("evt_cap", paymentEvent("payment.captured", 50000));
        appointments.cancel(as(patient), appointment.id(), null);
        calls.clear();
    }

    private void makeDue() { jdbc.update("UPDATE payments SET refund_next_attempt_at = now() - interval '1 second'"); }

    private AppointmentStatus appointmentStatus() { return appointments.get(as(patient), appointment.id()).status(); }
    private PaymentStatus paymentStatus() { return payments.latestForAppointment(as(patient), appointment.id()).status(); }

    @Test
    void orderIsCreatedWithServerAmountAndAutomaticCapture() {
        assertThat(order.provider()).isEqualTo("razorpay");
        assertThat(order.providerOrderId()).isEqualTo(ORDER);
        assertThat(order.checkoutKey()).isEqualTo("rzp_test_it");
        Call c = calls.get(0);
        assertThat(c.path()).isEqualTo("/v1/orders");
        assertThat(c.auth()).startsWith("Basic ");
        assertThat(c.body()).contains("\"amount\":50000").contains("\"capture\":\"automatic\"");
    }

    @Test
    void signedWebhookConfirmsOnceAndIsDeduplicatedByEventIdHeader() throws Exception {
        String body = paymentEvent("payment.captured", 50000);
        assertThat(send("evt_1", body)).contains("PROCESSED");
        assertThat(send("evt_1", body)).contains("DUPLICATE");
        assertThat(send("evt_replayed_under_new_id", body)).contains("IGNORED");
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
    }

    @Test
    void forgedOrMismatchedWebhooksChangeNothing() throws Exception {
        String body = paymentEvent("payment.captured", 50000);
        mvc.perform(post("/api/v1/payments/webhooks/razorpay").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", HmacSignature.sign("wrong", body)).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/payments/webhooks/razorpay").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        assertThat(send("evt_cheap", paymentEvent("payment.captured", 100))).contains("REJECTED");
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.PENDING_PAYMENT);
    }

    @Test
    void unrelatedEventTypesAreAcknowledged() throws Exception {
        assertThat(send("evt_other", "{\"event\":\"payment.downtime.started\",\"payload\":{}}")).contains("IGNORED");
    }

    @Test
    void failedAttemptThenSuccessOnTheSameOrderConfirms() throws Exception {
        assertThat(send("evt_f", paymentEvent("payment.failed", 50000))).contains("PROCESSED");
        assertThat(send("evt_c", paymentEvent("payment.captured", 50000))).contains("PROCESSED");
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
    }

    @Test
    void syncTrustsOnlyWhatRazorpayReports() throws Exception {
        String url = "/api/v1/appointments/" + appointment.id() + "/payment/sync";
        mvc.perform(post(url).header("Authorization", bearer(patient))).andExpect(status().isOk());
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.PENDING_PAYMENT);
        mvc.perform(post(url).header("Authorization", bearer(patient("other@test")))).andExpect(status().isNotFound());

        orderPayments = "{\"items\":[" + paymentEntity("captured", 50000) + "]}";
        mvc.perform(post(url).header("Authorization", bearer(patient))).andExpect(status().isOk());
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
        assertThat(send("evt_after_sync", paymentEvent("payment.captured", 50000))).contains("IGNORED");
    }

    @Test
    void cancellingAPaidAppointmentRefundsItOnce() throws Exception {
        payAndCancel();
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
        refunds.processDue();
        refunds.processDue();
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(calls).hasSize(1);
        assertThat(calls.get(0).path()).isEqualTo("/v1/payments/" + PAY + "/refund");
        assertThat(calls.get(0).body()).contains("\"amount\":50000");
        assertThat(calls.get(0).refundKey()).matches("[A-Za-z0-9_-]{10,}");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE type = 'PAYMENT_REFUNDED'", Integer.class)).isEqualTo(1);
    }

    @Test
    void providerErrorIsRetriedWithTheSameIdempotencyKey() throws Exception {
        payAndCancel();
        refundHttpStatus = 503;
        refunds.processDue();
        refunds.processDue(); // not due yet: backing off
        assertThat(calls).hasSize(1);
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);

        refundHttpStatus = 200;
        makeDue();
        refunds.processDue();
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(calls.get(1).refundKey()).isEqualTo(calls.get(0).refundKey());
    }

    @Test
    void refundGivesUpAfterMaxAttemptsAndAdminCanRetryIt() throws Exception {
        payAndCancel();
        refundHttpStatus = 400;
        for (int i = 0; i < RefundService.MAX_ATTEMPTS; i++) { makeDue(); refunds.processDue(); }
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUND_FAILED);

        String url = "/api/v1/admin/appointments/" + appointment.id() + "/retry-refund";
        mvc.perform(post(url).header("Authorization", bearer(patient))).andExpect(status().isForbidden());
        mvc.perform(post(url).header("Authorization", bearer(admin()))).andExpect(status().isAccepted());
        refundHttpStatus = 200;
        refunds.processDue();
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(calls.getLast().refundKey()).isNotEqualTo(calls.getFirst().refundKey());
    }

    @Test
    void pendingRefundIsSettledByWebhookOrByPolling() throws Exception {
        payAndCancel();
        refundStatus = "pending";
        refunds.processDue();
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
        assertThat(send("evt_old", refundEvent("refund.failed", "rfnd_OTHER", 50000))).contains("IGNORED");
        assertThat(send("evt_part", refundEvent("refund.processed", "rfnd_IT1", 100))).contains("IGNORED");
        makeDue();
        refunds.processDue(); // asks for the known refund instead of creating another
        assertThat(calls.getLast().method()).isEqualTo("GET");
        assertThat(calls.getLast().path()).isEqualTo("/v1/refunds/rfnd_IT1");
        assertThat(send("evt_done", refundEvent("refund.processed", "rfnd_IT1", 50000))).contains("PROCESSED");
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
    }

    @Test
    void refundFailedWebhookIsRecorded() throws Exception {
        payAndCancel();
        refundStatus = "pending";
        refunds.processDue();
        assertThat(send("evt_rf", refundEvent("refund.failed", "rfnd_IT1", 50000))).contains("PROCESSED");
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUND_FAILED);
    }

    @Test
    void lateCaptureForACancelledAppointmentIsRefunded() throws Exception {
        appointments.cancel(as(patient), appointment.id(), null);
        assertThat(send("evt_late", paymentEvent("payment.captured", 50000))).contains("refund pending");
        refunds.processDue();
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.CANCELLED);
    }

    // --- Reconciliation: the webhook never arrives and the browser never comes back ---

    private void reconcileNow() {
        jdbc.update("UPDATE payments SET reconcile_next_at = now() - interval '1 second' WHERE reconcile_next_at IS NOT NULL");
        reconciler.checkDue();
    }

    private void orderIsOld(String age) { jdbc.update("UPDATE payments SET created_at = now() - ?::interval", age); }

    private Double minutesToNextCheck() {
        return jdbc.queryForObject("SELECT extract(epoch FROM reconcile_next_at - now()) / 60 FROM payments", Double.class);
    }

    private long lookups() { return calls.stream().filter(c -> c.path().equals("/v1/orders/" + ORDER + "/payments")).count(); }

    @Test
    void reconciliationConfirmsAPaymentWhoseWebhookWasLost() throws Exception {
        orderPayments = "{\"items\":[" + paymentEntity("captured", 50000) + "]}";
        reconciler.checkDue();
        assertThat(lookups()).isZero(); // the first check waits, so a normal webhook usually makes it unnecessary
        reconcileNow();
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.CAPTURED);
        reconcileNow();
        assertThat(lookups()).isEqualTo(1);
        assertThat(send("evt_after_reconcile", paymentEvent("payment.captured", 50000))).contains("IGNORED");
    }

    @Test
    void reconciliationRefundsMoneyThatArrivedAfterTheHoldExpired() {
        jdbc.update("UPDATE appointments SET expires_at = now() - interval '1 minute'");
        assertThat(appointments.expireStalePendingAppointments(java.util.Set.of())).isEqualTo(1);
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.FAILED);

        orderPayments = "{\"items\":[" + paymentEntity("captured", 50000) + "]}";
        reconcileNow();
        refunds.processDue();
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.EXPIRED);
    }

    @Test
    void reconciliationChecksOftenDuringTheHoldThenLessAndStopsAfterADay() {
        orderIsOld("10 minutes");
        reconcileNow();
        assertThat(minutesToNextCheck()).isBetween(1.5, 2.1);

        appointments.cancel(as(patient), appointment.id(), null);
        orderIsOld("60 minutes");
        reconcileNow();
        assertThat(minutesToNextCheck()).isBetween(29.0, 31.0);

        orderIsOld("25 hours");
        reconcileNow();
        assertThat(minutesToNextCheck()).isNull();
    }

    @Test
    void anUnansweredCheckIsNotTakenAsUnpaid() {
        orderIsOld("25 hours");
        ordersHttpStatus = 400;
        reconcileNow();
        assertThat(minutesToNextCheck()).isNotNull();

        orderIsOld("8 days");
        reconcileNow();
        assertThat(minutesToNextCheck()).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE action = 'PAYMENT_RECONCILIATION_GAVE_UP'", Integer.class)).isEqualTo(1);
    }

    @Test
    void aRefundedPaymentDoesNotConfirmTheAppointment() {
        orderPayments = "{\"items\":[" + paymentEntity("refunded", 50000) + "]}";
        reconcileNow();
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.PENDING_PAYMENT);
    }
}
