package com.mediq.notification;

import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.appointment.AppointmentService;
import com.mediq.appointment.AppointmentStatus;
import com.mediq.auth.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

class InAppNotificationIT extends IntegrationTestBase {
    @Autowired AppointmentService appointments;
    @Autowired NotificationService notifications;

    @Test
    void failureToStoreANotificationDoesNotUndoTheChange() {
        User p = patient("p@test");
        User d = doctor("d@test");
        var kept = appointments.book(as(p), new BookAppointmentRequest(d.getId(), tomorrowAt(10, 0), null), null).appointment();
        var other = appointments.book(as(p), new BookAppointmentRequest(d.getId(), tomorrowAt(11, 0), null), null).appointment();

        jdbc.execute("ALTER TABLE notifications RENAME TO notifications_broken");
        try {
            appointments.cancel(as(p), kept.id(), null);
        } finally {
            jdbc.execute("ALTER TABLE notifications_broken RENAME TO notifications");
        }
        assertThat(appointments.get(as(p), kept.id()).status()).isEqualTo(AppointmentStatus.CANCELLED);
        assertThat(notifications.list(p.getId())).isEmpty();

        appointments.cancel(as(p), other.id(), null);
        assertThat(notifications.list(p.getId())).hasSize(1);
        assertThat(notifications.list(d.getId())).hasSize(1);
    }
}
