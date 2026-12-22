package com.mediq.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediq.common.MediqProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The circuit breaker around Razorpay calls, against a stub that always answers with one status. */
class ProviderCircuitBreakerTest {
    private final AtomicInteger received = new AtomicInteger();
    private volatile int status;
    private HttpServer stub;
    private RazorpayPaymentProvider provider;

    @BeforeEach
    void start() throws Exception {
        stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.createContext("/", ex -> {
            received.incrementAndGet();
            ex.sendResponseHeaders(status, -1);
            ex.close();
        });
        stub.start();
        var razorpay = new MediqProperties.Payments.Razorpay("http://127.0.0.1:" + stub.getAddress().getPort(), "rzp_test_x", "s", "w");
        var payments = new MediqProperties.Payments("razorpay", 1000, 1000, new MediqProperties.Payments.Fake("s", false), razorpay);
        provider = new RazorpayPaymentProvider(new MediqProperties(null, null, null, payments, null, null, null, null),
                new ObjectMapper(), RestClient.builder());
    }

    @AfterEach
    void stop() { stub.stop(0); }

    @Test
    void failsFastOnceTheProviderIsDown() {
        status = 503;
        for (int i = 0; i < 5; i++) assertFails("HTTP 503");
        assertFails("recent calls failed");
        assertThat(received).hasValue(5); // the sixth call never left the server
    }

    @Test
    void refusedRequestsDoNotCountAsAnOutage() {
        status = 400;
        for (int i = 0; i < 12; i++) assertFails("HTTP 400");
        assertThat(received).hasValue(12);
    }

    private void assertFails(String message) {
        assertThatThrownBy(() -> provider.createOrder("ref", 100, "INR"))
                .isInstanceOf(PaymentProviderException.class).hasMessageContaining(message);
    }
}
