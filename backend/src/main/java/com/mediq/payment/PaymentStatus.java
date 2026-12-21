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
 * REFUND_PENDING -> REFUNDED
 */
public enum PaymentStatus {
    CREATED, PENDING, AUTHORIZED, CAPTURED, FAILED, REFUND_PENDING, REFUNDED;

    private static final Map<PaymentStatus, Set<PaymentStatus>> ALLOWED = Map.of(
            CREATED, EnumSet.of(PENDING, FAILED),
            PENDING, EnumSet.of(AUTHORIZED, CAPTURED, FAILED),
            AUTHORIZED, EnumSet.of(CAPTURED, FAILED),
            FAILED, EnumSet.of(CAPTURED),
            CAPTURED, EnumSet.of(REFUND_PENDING),
            REFUND_PENDING, EnumSet.of(REFUNDED),
            REFUNDED, EnumSet.noneOf(PaymentStatus.class));

    public boolean canTransitionTo(PaymentStatus target) {
        return ALLOWED.get(this).contains(target);
    }

    public boolean isOpen() {
        return this == CREATED || this == PENDING || this == AUTHORIZED;
    }
}
