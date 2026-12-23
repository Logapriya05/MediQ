package com.mediq.notification;

import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.appointment.AppointmentService;
import com.mediq.appointment.AppointmentStatus;
import com.mediq.auth.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InAppNotificationIT extends IntegrationTestBase {
    @Autowired AppointmentService appointments;
    @Autowired NotificationService notifications;
    @Autowired NotificationDeliverer deliverer;
    @Autowired ApplicationEventPublisher events;

    private Long booked(User p, User d, int hour) {
        return appointments.book(as(p), new BookAppointmentRequest(d.getId(), tomorrowAt(hour, 0), null), null).appointment().id();
    }

    /** Runs something while the users' message lists cannot be written. */
    private void whileListIsBroken(Runnable work) {
        jdbc.execute("ALTER TABLE notifications RENAME TO notifications_broken");
        try {
            work.run();
        } finally {
            jdbc.execute("ALTER TABLE notifications_broken RENAME TO notifications");
        }
    }

    private List<Map<String, Object>> deliveries() {
        return jdbc.queryForList("SELECT status, attempts, last_error, delivered_at, next_attempt_at > now() AS later FROM notification_deliveries ORDER BY id");
    }

    private void makeDue() { jdbc.update("UPDATE notification_deliveries SET next_attempt_at = now() - interval '1 second' WHERE status = 'PENDING'"); }

    @Test
    void messagesArriveRightAwayAndAreMarkedDelivered() {
        User p = patient("p@test");
        User d = doctor("d@test");
        appointments.cancel(as(p), booked(p, d, 10), null);
        assertThat(notifications.list(p.getId())).hasSize(1);
        assertThat(notifications.list(d.getId())).hasSize(1);
        assertThat(deliveries()).hasSize(2).allSatisfy(x -> {
            assertThat(x).containsEntry("status", "DELIVERED").containsEntry("attempts", 0);
            assertThat(x.get("delivered_at")).isNotNull();
        });
        deliverer.deliverDue();
        assertThat(notifications.list(p.getId())).hasSize(1); // nothing is delivered twice
    }

    @Test
    void aFailedDeliveryDoesNotUndoTheChangeAndIsRepeated() {
        User p = patient("p@test");
        User d = doctor("d@test");
        Long id = booked(p, d, 10);
        whileListIsBroken(() -> appointments.cancel(as(p), id, null));

        assertThat(appointments.get(as(p), id).status()).isEqualTo(AppointmentStatus.CANCELLED);
        assertThat(notifications.list(p.getId())).isEmpty();
        assertThat(deliveries()).hasSize(2).allSatisfy(x -> {
            assertThat(x).containsEntry("status", "PENDING").containsEntry("attempts", 1).containsEntry("later", true);
            assertThat((String) x.get("last_error")).endsWith("Exception").doesNotContain(" "); // the kind of error, no data
        });

        deliverer.deliverDue(); // still waiting for its next attempt
        assertThat(notifications.list(p.getId())).isEmpty();
        makeDue();
        deliverer.deliverDue();
        assertThat(notifications.list(p.getId())).hasSize(1);
        assertThat(notifications.list(d.getId())).hasSize(1);
        assertThat(deliveries()).allSatisfy(x -> assertThat(x).containsEntry("status", "DELIVERED").containsEntry("last_error", null));
    }

    @Test
    void deliveryGivesUpAfterTheLastAttempt() {
        User p = patient("p@test");
        Long id = booked(p, doctor("d@test"), 10);
        whileListIsBroken(() -> {
            appointments.cancel(as(p), id, null);
            for (int i = 1; i < NotificationDeliverer.MAX_ATTEMPTS; i++) {
                makeDue();
                deliverer.deliverDue();
            }
        });
        assertThat(deliveries()).allSatisfy(x ->
                assertThat(x).containsEntry("status", "FAILED").containsEntry("attempts", NotificationDeliverer.MAX_ATTEMPTS));
        deliverer.deliverDue();
        assertThat(notifications.list(p.getId())).isEmpty();
    }

    @Test
    void aMessageLeftBehindByACrashIsDeliveredByTheJob() {
        User p = patient("p@test");
        jdbc.update("INSERT INTO notification_deliveries (user_id, type, message, next_attempt_at) VALUES (?, 'T', 'left behind', now() - interval '1 second')", p.getId());
        deliverer.deliverDue();
        assertThat(notifications.list(p.getId())).extracting("message").containsExactly("left behind");
    }

    @Test
    void aChangeThatIsRolledBackSendsNothing() {
        User p = patient("p@test");
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            events.publishEvent(new NotificationRequested(p.getId(), "T", "never happened"));
            throw new IllegalStateException("rolled back");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(deliveries()).isEmpty();
        assertThat(notifications.list(p.getId())).isEmpty();
    }
}
