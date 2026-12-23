package com.mediq.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediq.common.MediqProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The circuit breaker around Stripe and Razorpay calls, against a stub that always answers with one status. */
class ProviderCircuitBreakerTest {
    private final AtomicInteger received = new AtomicInteger();
    private volatile int status;
    private HttpServer stub;

    @BeforeEach
    void start() throws Exception {
        stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.createContext("/", ex -> {
            received.incrementAndGet();
            ex.sendResponseHeaders(status, -1);
            ex.close();
        });
        stub.start();
    }

    @AfterEach
    void stop() { stub.stop(0); }

    private PaymentProvider provider(String name) {
        String url = "http://127.0.0.1:" + stub.getAddress().getPort();
        var payments = new MediqProperties.Payments(name, 1000, 1000, null,
                new MediqProperties.Payments.Razorpay(url, "rzp_test_x", "s", "w"),
                new MediqProperties.Payments.Stripe(url, "sk_test_x", "w"));
        var props = new MediqProperties(null, null, null, payments, null, null, null, null, null);
        return name.equals("stripe")
                ? new StripePaymentProvider(props, new ObjectMapper(), RestClient.builder(), Clock.systemUTC())
                : new RazorpayPaymentProvider(props, new ObjectMapper(), RestClient.builder());
    }

    @ParameterizedTest
    @ValueSource(strings = {"stripe", "razorpay"})
    void failsFastOnceTheProviderIsDown(String name) {
        PaymentProvider provider = provider(name);
        status = 503;
        for (int i = 0; i < 5; i++) assertFails(provider, "HTTP 503");
        assertFails(provider, "recent calls failed");
        assertThat(received).hasValue(5); // the sixth call never left the server
    }

    @ParameterizedTest
    @ValueSource(strings = {"stripe", "razorpay"})
    void refusedRequestsDoNotCountAsAnOutage(String name) {
        PaymentProvider provider = provider(name);
        status = 400;
        for (int i = 0; i < 12; i++) assertFails(provider, "HTTP 400");
        assertThat(received).hasValue(12);
    }

    private static void assertFails(PaymentProvider provider, String message) {
        assertThatThrownBy(() -> provider.createOrder("ref", 100, "INR", "http://localhost/x?a=1"))
                .isInstanceOf(PaymentProviderException.class).hasMessageContaining(message);
    }
}
