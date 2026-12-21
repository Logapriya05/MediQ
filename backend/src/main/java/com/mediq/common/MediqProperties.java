package com.mediq.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "mediq")
public record MediqProperties(Jwt jwt, Cors cors, Booking booking, Payments payments, RateLimit rateLimit, Seed seed) {
    public record RateLimit(boolean enabled) {}
    public record Jwt(String secret, long ttlMinutes) {}
    public record Cors(List<String> allowedOrigins) {}
    public record Booking(int paymentHoldMinutes, int cancellationCutoffHours, int maxReschedules,
                          int availabilityMaxDays, long expirySweepMs) {}
    public record Payments(String provider, long refundSweepMs, Fake fake, Razorpay razorpay) {
        public record Fake(String webhookSecret, boolean simulatorEnabled) {}
        public record Razorpay(String baseUrl, String keyId, String keySecret, String webhookSecret) {}
    }
    public record Seed(boolean enabled, String demoPassword) {}
}
