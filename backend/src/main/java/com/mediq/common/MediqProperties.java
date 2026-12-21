package com.mediq.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "mediq")
public record MediqProperties(Jwt jwt, Cors cors, Booking booking, Payments payments, Seed seed) {
    public record Jwt(String secret, long ttlMinutes) {}
    public record Cors(List<String> allowedOrigins) {}
    public record Booking(int paymentHoldMinutes, int cancellationCutoffHours, int maxReschedules,
                          int availabilityMaxDays, long expirySweepMs) {}
    public record Payments(Fake fake) {
        public record Fake(String webhookSecret, boolean simulatorEnabled) {}
    }
    public record Seed(boolean enabled, String demoPassword) {}
}
