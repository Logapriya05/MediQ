package com.mediq.appointment;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Appointment state machine. Payment state is tracked separately (PaymentStatus).
 *
 * PENDING_PAYMENT -> CONFIRMED | CANCELLED | EXPIRED
 * CONFIRMED       -> CANCELLED | COMPLETED | NO_SHOW
 * CANCELLED, COMPLETED, NO_SHOW, EXPIRED are terminal: e.g. a delayed "payment captured"
 * webhook can never revive a cancelled or expired appointment (the payment is refunded instead).
 */
public enum AppointmentStatus {
    PENDING_PAYMENT, CONFIRMED, CANCELLED, COMPLETED, NO_SHOW, EXPIRED;

    private static final Map<AppointmentStatus, Set<AppointmentStatus>> ALLOWED = Map.of(
            PENDING_PAYMENT, EnumSet.of(CONFIRMED, CANCELLED, EXPIRED),
            CONFIRMED, EnumSet.of(CANCELLED, COMPLETED, NO_SHOW),
            CANCELLED, EnumSet.noneOf(AppointmentStatus.class),
            COMPLETED, EnumSet.noneOf(AppointmentStatus.class),
            NO_SHOW, EnumSet.noneOf(AppointmentStatus.class),
            EXPIRED, EnumSet.noneOf(AppointmentStatus.class));

    public boolean canTransitionTo(AppointmentStatus target) {
        return ALLOWED.get(this).contains(target);
    }

    /** Statuses that hold the doctor's time (must match the DB exclusion constraint's WHERE clause). */
    public boolean holdsSlot() {
        return this == PENDING_PAYMENT || this == CONFIRMED;
    }
}
