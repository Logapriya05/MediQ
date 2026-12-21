package com.mediq.payment;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Payment state machine, independent of the appointment state machine.
 *
 * CREATED    -> PENDING | FAILED
 * PENDING    -> AUTHORIZED | CAPTURED | FAILED
 * AUTHORIZED -> CAPTURED | FAILED
 * FAILED     -> CAPTURED   (a later successful attempt on the same provider order)
 * CAPTURED   -> REFUND_PENDING
 * REFUND_PENDING -> REFUNDED | REFUND_FAILED
 * REFUND_FAILED  -> REFUND_PENDING (admin retry) | REFUNDED (the provider settled it after all)
 */
public enum PaymentStatus {
    CREATED, PENDING, AUTHORIZED, CAPTURED, FAILED, REFUND_PENDING, REFUND_FAILED, REFUNDED;

    private static final Map<PaymentStatus, Set<PaymentStatus>> ALLOWED = Map.of(
            CREATED, EnumSet.of(PENDING, FAILED),
            PENDING, EnumSet.of(AUTHORIZED, CAPTURED, FAILED),
            AUTHORIZED, EnumSet.of(CAPTURED, FAILED),
            FAILED, EnumSet.of(CAPTURED),
            CAPTURED, EnumSet.of(REFUND_PENDING),
            REFUND_PENDING, EnumSet.of(REFUNDED, REFUND_FAILED),
            REFUND_FAILED, EnumSet.of(REFUND_PENDING, REFUNDED),
            REFUNDED, EnumSet.noneOf(PaymentStatus.class));

    public boolean canTransitionTo(PaymentStatus target) {
        return ALLOWED.get(this).contains(target);
    }

    /** Money has been received at some point (even if it was returned later). */
    public boolean wasCaptured() {
        return this == CAPTURED || this == REFUND_PENDING || this == REFUND_FAILED || this == REFUNDED;
    }

    public boolean isOpen() {
        return this == CREATED || this == PENDING || this == AUTHORIZED;
    }
}
