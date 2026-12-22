package com.mediq.security;

import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.appointment.AppointmentService;
import com.mediq.auth.User;
import com.mediq.doctor.ApprovalStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AccessControlIT extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired AppointmentService appointments;

    @Test
    void patientCannotReadOrCancelAnotherPatientsAppointment() throws Exception {
        User doctor = doctor("doc@test");
        User owner = patient("owner@test");
        User other = patient("other@test");
        var a = appointments.book(as(owner), new BookAppointmentRequest(doctor.getId(), tomorrowAt(10, 0), "private"), null).appointment();

        mvc.perform(get("/api/v1/appointments/" + a.id()).header("Authorization", bearer(other)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/appointments/" + a.id() + "/cancel").header("Authorization", bearer(other)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/appointments/" + a.id() + "/payment-order").header("Authorization", bearer(other)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/appointments/" + a.id()).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reason").value("private"));
    }

    @Test
    void doctorSeesOnlyOwnAppointmentsAndAdminDoesNotSeeReason() throws Exception {
        User doctorA = doctor("a@test");
        User doctorB = doctor("b@test");
        User p = patient("p@test");
        var a = appointments.book(as(p), new BookAppointmentRequest(doctorA.getId(), tomorrowAt(10, 0), "headache"), null).appointment();

        mvc.perform(get("/api/v1/appointments/" + a.id()).header("Authorization", bearer(doctorB)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/appointments/" + a.id()).header("Authorization", bearer(doctorA)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/doctor/appointments").header("Authorization", bearer(doctorA)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/v1/doctor/appointments?from=" + tomorrowAt(0, 0)).header("Authorization", bearer(doctorB)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/appointments/" + a.id()).header("Authorization", bearer(admin())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reason").doesNotExist());
    }

    @Test
    void scheduleEndpointsAreForDoctorsAndOnlyTouchTheCallersSchedule() throws Exception {
        User doctorA = doctor("a@test");
        User doctorB = doctor("b@test");
        User p = patient("p@test");
        String body = """
                {"rules":[{"weekday":1,"startTime":"09:00","endTime":"12:00","slotDurationMinutes":20}]}""";
        mvc.perform(put("/api/v1/doctor/schedule").header("Authorization", bearer(p))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/doctor/schedule").header("Authorization", bearer(doctorA))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rules.length()").value(1));
        // Doctor B's 7 rules are untouched: there is no way to address another doctor's schedule.
        org.assertj.core.api.Assertions.assertThat(schedules.findByDoctorIdOrderByWeekdayAscStartTimeAsc(doctorB.getId())).hasSize(7);
    }

    @Test
    void overlappingScheduleRulesAreRejected() throws Exception {
        User d = doctor("a@test");
        mvc.perform(put("/api/v1/doctor/schedule").header("Authorization", bearer(d)).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rules":[{"weekday":1,"startTime":"09:00","endTime":"12:00","slotDurationMinutes":30},
                                          {"weekday":1,"startTime":"11:00","endTime":"13:00","slotDurationMinutes":30}]}"""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OVERLAPPING_SCHEDULE"));
    }

    @Test
    void adminAreaRequiresAdmin() throws Exception {
        User p = patient("p@test");
        User d = doctor("d@test");
        mvc.perform(get("/api/v1/admin/dashboard")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/dashboard").header("Authorization", bearer(p))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/dashboard").header("Authorization", bearer(d))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/dashboard").header("Authorization", bearer(admin()))).andExpect(status().isOk());
    }

    @Test
    void unapprovedDoctorIsInvisibleUntilAdminApproves() throws Exception {
        User pending = doctor("new@test", ApprovalStatus.PENDING);
        User admin = admin();
        mvc.perform(get("/api/v1/doctors/" + pending.getId())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/doctors")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(post("/api/v1/admin/doctors/" + pending.getId() + "/approve").header("Authorization", bearer(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.approvalStatus").value("APPROVED"));
        mvc.perform(get("/api/v1/doctors/" + pending.getId())).andExpect(status().isOk());
    }

    @Test
    void doctorCannotBookAndValidationErrorsUseProblemDetails() throws Exception {
        User d = doctor("d@test");
        User p = patient("p@test");
        mvc.perform(post("/api/v1/appointments").header("Authorization", bearer(d)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doctorId\":" + d.getId() + ",\"startAt\":\"" + tomorrowAt(10, 0) + "\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/appointments").header("Authorization", bearer(p)).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.doctorId").exists());
    }

    @Test
    void registerLoginAndMe() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"New Person\",\"email\":\"New@Test.com\",\"password\":\"Password1!\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.user.role").value("PATIENT"));
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Dup\",\"email\":\"new@test.com\",\"password\":\"Password1!\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"new@test.com\",\"password\":\"wrong-pass\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer not-a-jwt")).andExpect(status().isUnauthorized());
    }
}
