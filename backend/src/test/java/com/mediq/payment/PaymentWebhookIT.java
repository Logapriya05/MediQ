package com.mediq.payment;

import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.AppointmentDto;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.appointment.AppointmentService;
import com.mediq.appointment.AppointmentStatus;
import com.mediq.auth.User;
import com.mediq.payment.PaymentDtos.PaymentDto;
import com.mediq.payment.PaymentDtos.WebhookOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentWebhookIT extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired AppointmentService appointments;
    @Autowired PaymentService payments;
    @Autowired FakePaymentProvider fake;
    @Autowired WebhookEventStore events;

    User patient;
    AppointmentDto appointment;
    PaymentDto order;

    @BeforeEach
    void bookAndCreateOrder() {
        User doctor = doctor("doc@test");
        patient = patient("p@test");
        appointment = appointments.book(as(patient), new BookAppointmentRequest(doctor.getId(), tomorrowAt(11, 0), null), null).appointment();
        order = payments.createOrder(as(patient), appointment.id(), "idem-1", "http://localhost:5173");
    }

    private String event(String id, String type, long amountMinor, String currency) {
        return """
                {"id":"%s","type":"%s","data":{"orderId":"%s","paymentId":"pay_1","amountMinor":%d,"currency":"%s"}}"""
                .formatted(id, type, order.providerOrderId(), amountMinor, currency);
    }

    private String send(String body, String signature) throws Exception {
        return mvc.perform(post("/api/v1/payments/webhooks/fake").contentType(MediaType.APPLICATION_JSON)
                        .header("X-MediQ-Signature", signature).content(body))
                .andReturn().getResponse().getContentAsString();
    }

    private AppointmentStatus appointmentStatus() { return appointments.get(as(patient), appointment.id()).status(); }
    private PaymentStatus paymentStatus() { return payments.latestForAppointment(as(patient), appointment.id()).status(); }

    @Test
    void serverDecidesAmountAndOrderCreationIsIdempotent() {
        assertThat(order.amount()).isEqualByComparingTo("500.00");
        assertThat(order.status()).isEqualTo(PaymentStatus.PENDING);
        PaymentDto again = payments.createOrder(as(patient), appointment.id(), "idem-1", "http://localhost:5173");
        assertThat(again.id()).isEqualTo(order.id());
        assertThat(again.providerOrderId()).isEqualTo(order.providerOrderId());
    }

    @Test
    void verifiedCaptureConfirmsAppointment() throws Exception {
        String body = event("evt_1", "payment.captured", 50000, "INR");
        assertThat(send(body, fake.sign(body))).contains("PROCESSED");
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.CAPTURED);
    }

    @Test
    void invalidSignatureIsRejectedAndChangesNothing() throws Exception {
        String body = event("evt_1", "payment.captured", 50000, "INR");
        mvc.perform(post("/api/v1/payments/webhooks/fake").contentType(MediaType.APPLICATION_JSON)
                        .header("X-MediQ-Signature", fake.sign(body + "tampered")).content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));
        mvc.perform(post("/api/v1/payments/webhooks/fake").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.PENDING_PAYMENT);
        assertThat(events.countByProviderEventId("fake", "evt_1")).isZero();
    }

    @Test
    void duplicateWebhookHasNoSecondEffect() throws Exception {
        String body = event("evt_dup", "payment.captured", 50000, "INR");
        assertThat(send(body, fake.sign(body))).contains("PROCESSED");
        assertThat(send(body, fake.sign(body))).contains("DUPLICATE");
        Integer audits = jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE action = 'PAYMENT_CAPTURED'", Integer.class);
        assertThat(audits).isEqualTo(1);
    }

    @Test
    void concurrentDuplicateDeliveriesAreProcessedOnce() throws Exception {
        String body = event("evt_race", "payment.captured", 50000, "INR");
        String sig = fake.sign(body);
        int n = 8;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<WebhookOutcome>> results = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            results.add(pool.submit(() -> { go.await(); return payments.handleWebhook("fake", body, sig, null).outcome(); }));
        }
        go.countDown();
        int processed = 0, duplicate = 0;
        for (Future<WebhookOutcome> f : results) {
            WebhookOutcome o = f.get(30, TimeUnit.SECONDS);
            if (o == WebhookOutcome.PROCESSED) processed++;
            if (o == WebhookOutcome.DUPLICATE) duplicate++;
        }
        pool.shutdown();
        assertThat(processed).isEqualTo(1);
        assertThat(duplicate).isEqualTo(n - 1);
    }

    @Test
    void amountOrCurrencyMismatchIsRejected() throws Exception {
        String cheap = event("evt_a", "payment.captured", 100, "INR");
        assertThat(send(cheap, fake.sign(cheap))).contains("REJECTED");
        String usd = event("evt_b", "payment.captured", 50000, "USD");
        assertThat(send(usd, fake.sign(usd))).contains("REJECTED");
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.PENDING_PAYMENT);
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void lateCaptureAfterCancellationDoesNotReviveAppointment() throws Exception {
        appointments.cancel(as(patient), appointment.id(), null);
        String body = event("evt_late", "payment.captured", 50000, "INR");
        assertThat(send(body, fake.sign(body))).contains("refund pending");
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.CANCELLED);
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
    }

    @Test
    void outOfOrderFailureAfterCaptureIsIgnored() throws Exception {
        String captured = event("evt_ok", "payment.captured", 50000, "INR");
        send(captured, fake.sign(captured));
        String failed = event("evt_fail_late", "payment.failed", 50000, "INR");
        assertThat(send(failed, fake.sign(failed))).contains("IGNORED");
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(appointmentStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
    }

    @Test
    void cancellingAPaidAppointmentMarksRefundPending() throws Exception {
        String captured = event("evt_ok", "payment.captured", 50000, "INR");
        send(captured, fake.sign(captured));
        appointments.cancel(as(patient), appointment.id(), "cannot attend");
        assertThat(paymentStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
    }
}
