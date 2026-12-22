package com.mediq.appointment;

import com.mediq.IntegrationTestBase;
import com.mediq.auth.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;

import java.time.Instant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The patient's reschedule endpoint: ownership, free slot, limit and cut-off. */
class RescheduleIT extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired AppointmentService service;
    private User doctor;
    private User patient;
    private Long id;

    @BeforeEach
    void book() {
        doctor = doctor("doc@test");
        patient = patient("pat@test");
        id = service.book(as(patient), new BookAppointmentRequest(doctor.getId(), tomorrowAt(10, 0), null), null).appointment().id();
    }

    @Test
    void movesTheAppointmentAndFreesTheOldSlot() throws Exception {
        reschedule(patient, tomorrowAt(15, 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.startAt").value(tomorrowAt(15, 0).toString()))
                .andExpect(jsonPath("$.rescheduleCount").value(1));
        service.book(as(patient("other@test")), new BookAppointmentRequest(doctor.getId(), tomorrowAt(10, 0), null), null);
    }

    @Test
    void rejectsATakenSlot() throws Exception {
        service.book(as(patient("other@test")), new BookAppointmentRequest(doctor.getId(), tomorrowAt(11, 0), null), null);
        reschedule(patient, tomorrowAt(11, 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLOT_UNAVAILABLE"));
    }

    @Test
    void anotherPatientCannotMoveIt() throws Exception {
        reschedule(patient("other@test"), tomorrowAt(15, 0)).andExpect(status().isNotFound());
    }

    @Test
    void stopsAfterTwoMoves() throws Exception {
        reschedule(patient, tomorrowAt(11, 0)).andExpect(status().isOk());
        reschedule(patient, tomorrowAt(12, 0)).andExpect(status().isOk());
        reschedule(patient, tomorrowAt(13, 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESCHEDULE_LIMIT_REACHED"));
    }

    @Test
    void rejectsAfterTheCutOffAndAfterCancellation() throws Exception {
        jdbc.update("UPDATE appointments SET start_at = now() + interval '1 hour', end_at = now() + interval '90 minutes' WHERE id = ?", id);
        reschedule(patient, tomorrowAt(15, 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESCHEDULE_WINDOW_CLOSED"));
        service.cancel(as(patient), id, null);
        reschedule(patient, tomorrowAt(15, 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));
    }

    private ResultActions reschedule(User caller, Instant newStart) throws Exception {
        return mvc.perform(post("/api/v1/appointments/" + id + "/reschedule").header("Authorization", bearer(caller))
                .contentType(MediaType.APPLICATION_JSON).content("{\"newStartAt\":\"" + newStart + "\"}"));
    }
}
