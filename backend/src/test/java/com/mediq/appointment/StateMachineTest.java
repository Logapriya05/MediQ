package com.mediq.appointment;

import com.mediq.payment.PaymentStatus;
import org.junit.jupiter.api.Test;

import static com.mediq.appointment.AppointmentStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

class StateMachineTest {
    @Test
    void appointmentTransitions() {
        assertThat(PENDING_PAYMENT.canTransitionTo(CONFIRMED)).isTrue();
        assertThat(PENDING_PAYMENT.canTransitionTo(EXPIRED)).isTrue();
        assertThat(CONFIRMED.canTransitionTo(COMPLETED)).isTrue();
        assertThat(CONFIRMED.canTransitionTo(PENDING_PAYMENT)).isFalse();
        // Terminal states can never be revived, e.g. by a delayed webhook.
        for (AppointmentStatus terminal : new AppointmentStatus[]{CANCELLED, EXPIRED, COMPLETED, NO_SHOW}) {
            for (AppointmentStatus target : AppointmentStatus.values()) {
                assertThat(terminal.canTransitionTo(target)).isFalse();
            }
        }
    }

    @Test
    void holdsSlotMatchesDatabaseConstraint() {
        assertThat(PENDING_PAYMENT.holdsSlot()).isTrue();
        assertThat(CONFIRMED.holdsSlot()).isTrue();
        assertThat(CANCELLED.holdsSlot()).isFalse();
        assertThat(EXPIRED.holdsSlot()).isFalse();
    }

    @Test
    void paymentTransitions() {
        assertThat(PaymentStatus.PENDING.canTransitionTo(PaymentStatus.CAPTURED)).isTrue();
        assertThat(PaymentStatus.CAPTURED.canTransitionTo(PaymentStatus.FAILED)).isFalse();
        assertThat(PaymentStatus.CAPTURED.canTransitionTo(PaymentStatus.REFUND_PENDING)).isTrue();
        assertThat(PaymentStatus.REFUNDED.canTransitionTo(PaymentStatus.CAPTURED)).isFalse();
    }
}
