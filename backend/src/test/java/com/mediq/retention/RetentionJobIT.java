package com.mediq.retention;

import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.appointment.AppointmentService;
import com.mediq.auth.User;
import com.mediq.common.MediqProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every rule of docs/data-retention.md, each with a row just inside and one just outside its period. */
class RetentionJobIT extends IntegrationTestBase {
    @Autowired RetentionJob job;
    @Autowired AppointmentService appointments;
    @Autowired MockMvc mvc;

    private int count(String sql, Object... args) { return jdbc.queryForObject("SELECT count(*) FROM " + sql, Integer.class, args); }

    private Long appointment(User patient, User doctor, int hour, int daysAgo) {
        Long id = appointments.book(as(patient), new BookAppointmentRequest(doctor.getId(), tomorrowAt(hour, 0), "headache"), null).appointment().id();
        jdbc.update("""
                UPDATE appointments SET status = 'COMPLETED', start_at = now() - make_interval(days => ?) - interval '1 hour',
                       end_at = now() - make_interval(days => ?) WHERE id = ?""", daysAgo, daysAgo, id);
        return id;
    }

    @Test
    void visitReasonsAreClearedAYearAfterTheAppointment() {
        User p = patient("p@test");
        User d = doctor("d@test");
        Long old = appointment(p, d, 9, 366);
        Long recent = appointment(p, d, 10, 364);
        job.apply();
        assertThat(count("appointments WHERE id = ? AND reason IS NULL AND status = 'COMPLETED'", old)).isEqualTo(1);
        assertThat(count("appointments WHERE id = ? AND reason = 'headache'", recent)).isEqualTo(1);
    }

    @Test
    void oldMessagesAndAuditEventsAreDeleted() {
        User p = patient("p@test");
        Long a = appointment(p, doctor("d@test"), 9, 1);
        for (int days : new int[]{91, 89}) {
            jdbc.update("INSERT INTO notifications (user_id, type, message, created_at) VALUES (?, 'T', 'm', now() - make_interval(days => ?))", p.getId(), days);
            for (String status : new String[]{"DELIVERED", "PENDING"}) {
                jdbc.update("""
                        INSERT INTO notification_deliveries (user_id, type, message, status, next_attempt_at, created_at)
                        VALUES (?, 'T', 'm', ?, now(), now() - make_interval(days => ?))""", p.getId(), status, days);
            }
            jdbc.update("""
                    INSERT INTO email_messages (user_id, appointment_id, type, status, send_after, next_attempt_at, created_at)
                    VALUES (?, ?, 'APPOINTMENT_REMINDER', 'SENT', now(), now(), now() - make_interval(days => ?))""", p.getId(), a, days);
            jdbc.update("""
                    INSERT INTO payment_webhook_events (provider, provider_event_id, event_type, status, received_at)
                    VALUES ('fake', ?, 't', 'PROCESSED', now() - make_interval(days => ?))""", "evt_" + days, days);
        }
        jdbc.update("""
                INSERT INTO email_messages (user_id, appointment_id, type, status, send_after, next_attempt_at, created_at)
                VALUES (?, ?, 'APPOINTMENT_REMINDER', 'PENDING', now(), now(), now() - interval '91 days')""", p.getId(), a);
        jdbc.update("INSERT INTO audit_events (action, entity_type, created_at) VALUES ('OLD', 'X', now() - interval '731 days'), ('KEPT', 'X', now() - interval '729 days')");

        job.apply();
        assertThat(count("notifications")).isEqualTo(1);
        assertThat(count("email_messages WHERE status = 'SENT'")).isEqualTo(1);
        assertThat(count("email_messages WHERE status = 'PENDING'")).isEqualTo(1); // a reminder that is still to be sent
        assertThat(count("notification_deliveries WHERE status = 'DELIVERED'")).isEqualTo(1);
        assertThat(count("notification_deliveries WHERE status = 'PENDING'")).isEqualTo(2); // still to be delivered
        assertThat(count("payment_webhook_events")).isEqualTo(1);
        assertThat(count("audit_events WHERE action = 'OLD'")).isZero();
        assertThat(count("audit_events WHERE action = 'KEPT'")).isEqualTo(1);
        assertThat(count("audit_events WHERE action = 'RETENTION_APPLIED'")).isEqualTo(1);

        job.apply(); // nothing left to do, so nothing is recorded
        assertThat(count("audit_events WHERE action = 'RETENTION_APPLIED'")).isEqualTo(1);
    }

    @Test
    void longDisabledPatientsAreErasedButTheirAppointmentsRemain() throws Exception {
        User gone = patient("gone@test");
        User recent = patient("recent@test");
        User booked = patient("booked@test");
        User d = doctor("d@test");
        Long kept = appointment(gone, d, 9, 10);
        appointments.book(as(booked), new BookAppointmentRequest(d.getId(), tomorrowAt(12, 0), null), null);
        jdbc.update("UPDATE users SET status = 'DISABLED', disabled_at = now() - interval '181 days' WHERE id IN (?, ?, ?)", gone.getId(), booked.getId(), d.getId());
        jdbc.update("UPDATE users SET status = 'DISABLED', disabled_at = now() - interval '179 days' WHERE id = ?", recent.getId());

        job.apply();
        User erased = users.findById(gone.getId()).orElseThrow();
        assertThat(erased.getFullName()).isEqualTo("Deleted patient");
        assertThat(erased.getEmail()).isEqualTo("erased-" + gone.getId() + "@erased.invalid");
        assertThat(patients.existsById(gone.getId())).isFalse();
        assertThat(count("appointments WHERE id = ? AND reason IS NULL", kept)).isEqualTo(1);
        assertThat(count("users WHERE erased_at IS NOT NULL")).isEqualTo(1); // not the recent one, the booked one or the doctor

        mvc.perform(post("/api/v1/admin/users/" + gone.getId() + "/enable").header(HttpHeaders.AUTHORIZATION, bearer(admin())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_ERASED"));
        patient("gone@test"); // the address is free again
    }

    @Test
    void dangerouslyShortPeriodsStopTheStart() {
        assertThatThrownBy(() -> new MediqProperties.Retention(true, 1000, 365, 0, 730, 180)).isInstanceOf(IllegalArgumentException.class);
    }
}
