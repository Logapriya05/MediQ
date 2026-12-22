package com.mediq.appointment;

import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.appointment.AppointmentDtos.BookingResult;
import com.mediq.auth.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** A repeated booking request (double click, lost answer) must not look like somebody else took the slot. */
class BookingIdempotencyIT extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired AppointmentService service;

    User doctor;
    User patient;

    @BeforeEach
    void people() {
        doctor = doctor("doc@test");
        patient = patient("p@test");
    }

    private ResultActions book(User as, User with, Instant start, String key) throws Exception {
        var request = post("/api/v1/appointments").header("Authorization", bearer(as)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"doctorId\":" + with.getId() + ",\"startAt\":\"" + start + "\"}");
        return mvc.perform(key == null ? request : request.header("Idempotency-Key", key));
    }

    private int appointmentCount() {
        return jdbc.queryForObject("SELECT count(*) FROM appointments", Integer.class);
    }

    @Test
    void repeatWithTheSameKeyReturnsTheFirstAppointment() throws Exception {
        book(patient, doctor, tomorrowAt(10, 0), "key-1").andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(1));
        book(patient, doctor, tomorrowAt(10, 0), "key-1").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(1));
        assertThat(appointmentCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE action = 'APPOINTMENT_BOOKED'", Integer.class)).isEqualTo(1);
    }

    @Test
    void repeatShowsTheCurrentStateEvenAfterACancellation() throws Exception {
        book(patient, doctor, tomorrowAt(10, 0), "key-1").andExpect(status().isCreated());
        service.cancel(as(patient), 1L, null);
        book(patient, doctor, tomorrowAt(10, 0), "key-1").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void repeatWithoutAKeyIsAConflict() throws Exception {
        book(patient, doctor, tomorrowAt(10, 0), null).andExpect(status().isCreated());
        book(patient, doctor, tomorrowAt(10, 0), null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SLOT_UNAVAILABLE"));
    }

    @Test
    void aKeyBelongsToOneBookingOfOnePatient() throws Exception {
        User otherDoctor = doctor("doc2@test");
        book(patient, doctor, tomorrowAt(10, 0), "key-1").andExpect(status().isCreated());
        book(patient, doctor, tomorrowAt(11, 0), "key-1").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        book(patient, otherDoctor, tomorrowAt(10, 0), "key-1").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        // Another patient may happen to send the same key, and must never be shown the first patient's appointment.
        User other = patient("other@test");
        book(other, doctor, tomorrowAt(10, 0), "key-1").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SLOT_UNAVAILABLE"));
        book(other, doctor, tomorrowAt(11, 0), "key-1").andExpect(status().isCreated());
    }

    @Test
    void tooLongKeyIsRefused() throws Exception {
        book(patient, doctor, tomorrowAt(10, 0), "k".repeat(101)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));
    }

    @Test
    void simultaneousRepeatsFromOnePatientCreateOneAppointment() throws Exception {
        int n = 8;
        CountDownLatch go = new CountDownLatch(1);
        List<Future<BookingResult>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(n)) {
            for (int i = 0; i < n; i++) {
                futures.add(pool.submit(() -> {
                    go.await();
                    return service.book(as(patient), new BookAppointmentRequest(doctor.getId(), tomorrowAt(10, 0), null), "key-1");
                }));
            }
            go.countDown();
            int created = 0;
            for (Future<BookingResult> f : futures) {
                BookingResult r = f.get(30, TimeUnit.SECONDS);
                assertThat(r.appointment().id()).isEqualTo(1);
                if (!r.replayed()) created++;
            }
            assertThat(created).isEqualTo(1);
        }
        assertThat(appointmentCount()).isEqualTo(1);
    }

    @Test
    void theDatabaseRefusesASecondUseOfAKeyThatSlipsPastTheCheck() {
        service.book(as(patient), new BookAppointmentRequest(doctor.getId(), tomorrowAt(10, 0), null), "key-1");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO appointments (patient_id, doctor_id, start_at, end_at, status, fee, currency, idempotency_key)
                SELECT patient_id, doctor_id, start_at + interval '1 day', end_at + interval '1 day', status, fee, currency, idempotency_key
                FROM appointments"""))
                .hasMessageContaining("ux_appointments_idempotency");
    }
}
