package com.mediq.payment;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.HttpClientErrorException;

import java.time.Duration;

/**
 * Stops calling a provider that is down. Without it, every payment click and every background check waits for the full
 * timeout (up to 20 s) and holds a thread. After half of the last 10 calls failed (at least 5 calls), calls fail at once
 * for 30 seconds; then two trial calls decide whether the provider is back.
 */
final class ProviderCircuitBreaker {
    private static final Logger log = LoggerFactory.getLogger(ProviderCircuitBreaker.class);

    private ProviderCircuitBreaker() {}

    static CircuitBreaker create(String provider) {
        CircuitBreaker breaker = CircuitBreaker.of(provider, CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(2)
                // A 4xx is an answer about one request, not a sign that the provider is down. 429 is: back off.
                .recordException(e -> !(e instanceof HttpClientErrorException c) || c.getStatusCode().value() == 429)
                .build());
        breaker.getEventPublisher().onStateTransition(e -> log.warn("Payment provider {}: circuit breaker {} -> {}", provider,
                e.getStateTransition().getFromState(), e.getStateTransition().getToState()));
        return breaker;
    }
}
