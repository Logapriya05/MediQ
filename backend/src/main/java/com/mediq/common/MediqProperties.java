package com.mediq.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "mediq")
public record MediqProperties(Jwt jwt, Cors cors, Booking booking, Payments payments, RateLimit rateLimit, Mail mail,
                              Notifications notifications, Retention retention, Seed seed) {
    public record RateLimit(boolean enabled) {}
    public record Jwt(String secret, long ttlMinutes) {}
    public record Cors(List<String> allowedOrigins) {}
    public record Booking(int paymentHoldMinutes, int cancellationCutoffHours, int maxReschedules,
                          int availabilityMaxDays, long expirySweepMs) {}
    public record Payments(String provider, long refundSweepMs, long reconcileSweepMs, Fake fake, Razorpay razorpay,
                           Stripe stripe) {
        public record Fake(String webhookSecret, boolean simulatorEnabled) {}
        public record Stripe(String baseUrl, String secretKey, String webhookSecret) {}
        public record Razorpay(String baseUrl, String keyId, String keySecret, String webhookSecret) {}
    }
    /** reminderHours: how many hours before the start each reminder goes out. */
    public record Mail(boolean enabled, String from, String appUrl, List<Integer> reminderHours, long sweepMs) {}
    /** sweepMs: how often in-app messages that did not get through are tried again. */
    public record Notifications(long sweepMs) {}
    public record Retention(boolean enabled, long sweepMs, int healthNotesDays, int messagesDays, int auditDays,
                            int disabledPatientsDays) {
        /** Deleting cannot be undone, so a typo such as 0 must stop the start instead of emptying the tables. */
        public Retention {
            if (Math.min(Math.min(healthNotesDays, messagesDays), Math.min(auditDays, disabledPatientsDays)) < 30) {
                throw new IllegalArgumentException("mediq.retention periods must be at least 30 days");
            }
        }
    }
    public record Seed(boolean enabled, String demoPassword) {}
}
