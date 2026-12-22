package com.mediq.admin;

import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.appointment.AppointmentService;
import com.mediq.auth.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Admin management of specialties, users and booking rules. */
class AdminManagementIT extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired AppointmentService appointments;
    private User admin;

    @BeforeEach
    void setUp() { admin = admin(); }

    private ResultActions call(HttpMethod method, String path, User caller, String body) throws Exception {
        var req = request(method, "/api/v1" + path);
        if (caller != null) req.header("Authorization", bearer(caller));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req);
    }

    private int audits(String action) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE action = ?", Integer.class, action);
    }

    @Test
    void everyEndpointIsForAdminsOnly() throws Exception {
        User patient = patient("p@test");
        String policy = "{\"paymentHoldMinutes\":20,\"cancellationCutoffHours\":1,\"maxReschedules\":1}";
        call(HttpMethod.POST, "/admin/specialties", patient, "{\"name\":\"X\"}").andExpect(status().isForbidden());
        call(HttpMethod.PUT, "/admin/specialties/1", patient, "{\"name\":\"X\"}").andExpect(status().isForbidden());
        call(HttpMethod.DELETE, "/admin/specialties/1", patient, null).andExpect(status().isForbidden());
        call(HttpMethod.GET, "/admin/users", patient, null).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/admin/users/" + patient.getId() + "/disable", patient, null).andExpect(status().isForbidden());
        call(HttpMethod.PUT, "/admin/booking-policy", patient, policy).andExpect(status().isForbidden());
        call(HttpMethod.GET, "/booking-policy", null, null).andExpect(status().isUnauthorized());
    }

    @Test
    void specialtyCanBeAddedRenamedAndDeleted() throws Exception {
        call(HttpMethod.POST, "/admin/specialties", admin, "{\"name\":\" Cardiologist \"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Cardiologist"));
        Long id = specialties.findByNameIgnoreCase("Cardiologist").orElseThrow().getId();
        call(HttpMethod.POST, "/admin/specialties", admin, "{\"name\":\"cardiologist\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SPECIALTY_EXISTS"));
        call(HttpMethod.PUT, "/admin/specialties/" + id, admin, "{\"name\":\"dermatologist\"}").andExpect(status().isConflict());
        call(HttpMethod.PUT, "/admin/specialties/" + id, admin, "{\"name\":\"Heart specialist\"}").andExpect(status().isOk());
        call(HttpMethod.GET, "/specialties", null, null).andExpect(jsonPath("$[*].name", hasItem("Heart specialist")));
        call(HttpMethod.DELETE, "/admin/specialties/" + id, admin, null).andExpect(status().isNoContent());
        call(HttpMethod.GET, "/specialties", null, null).andExpect(jsonPath("$[*].name", not(hasItem("Heart specialist"))));
        call(HttpMethod.POST, "/admin/specialties", admin, "{\"name\":\" \"}").andExpect(status().isBadRequest());
        assertThat(audits("SPECIALTY_CREATED") + audits("SPECIALTY_RENAMED") + audits("SPECIALTY_DELETED")).isEqualTo(3);
    }

    @Test
    void specialtyInUseCannotBeDeleted() throws Exception {
        Long id = doctors.findWithDetails(doctor("d@test").getId()).orElseThrow().getSpecialty().getId();
        call(HttpMethod.DELETE, "/admin/specialties/" + id, admin, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SPECIALTY_IN_USE"));
        assertThat(specialties.existsById(id)).isTrue();
    }

    @Test
    void disablingAPatientStopsTheirTokenAndLoginUntilEnabled() throws Exception {
        User p = patient("p@test");
        String login = "{\"email\":\"p@test\",\"password\":\"Password1!\"}";
        call(HttpMethod.GET, "/me", p, null).andExpect(status().isOk());

        call(HttpMethod.POST, "/admin/users/" + p.getId() + "/disable", admin, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISABLED"));
        call(HttpMethod.GET, "/me", p, null).andExpect(status().isUnauthorized());
        call(HttpMethod.POST, "/auth/login", null, login).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));

        call(HttpMethod.POST, "/admin/users/" + p.getId() + "/enable", admin, null).andExpect(status().isOk());
        call(HttpMethod.GET, "/me", p, null).andExpect(status().isOk());
        call(HttpMethod.POST, "/auth/login", null, login).andExpect(status().isOk());
        assertThat(audits("USER_DISABLED") + audits("USER_ENABLED")).isEqualTo(2);
    }

    @Test
    void disabledDoctorDisappearsButKeepsBookedAppointments() throws Exception {
        User d = doctor("d@test");
        User p = patient("p@test");
        Long id = appointments.book(as(p), new BookAppointmentRequest(d.getId(), tomorrowAt(10, 0), null), null).appointment().id();
        String days = "?from=" + tomorrowAt(0, 0).toString().substring(0, 10) + "&to=" + tomorrowAt(0, 0).toString().substring(0, 10);

        call(HttpMethod.POST, "/admin/users/" + d.getId() + "/disable", admin, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.upcomingAppointments").value(1));
        call(HttpMethod.GET, "/doctors", null, null).andExpect(jsonPath("$.totalElements").value(0));
        call(HttpMethod.GET, "/doctors/" + d.getId(), null, null).andExpect(status().isNotFound());
        call(HttpMethod.GET, "/doctors/" + d.getId() + "/availability" + days, null, null).andExpect(status().isNotFound());
        call(HttpMethod.POST, "/appointments", p, "{\"doctorId\":" + d.getId() + ",\"startAt\":\"" + tomorrowAt(11, 0) + "\"}")
                .andExpect(status().isNotFound());
        call(HttpMethod.POST, "/appointments/" + id + "/reschedule", p, "{\"newStartAt\":\"" + tomorrowAt(11, 0) + "\"}")
                .andExpect(status().isConflict());
        call(HttpMethod.GET, "/appointments/" + id, p, null).andExpect(jsonPath("$.status").value("PENDING_PAYMENT"));
    }

    @Test
    void adminAccountsCannotBeDisabled() throws Exception {
        call(HttpMethod.POST, "/admin/users/" + admin.getId() + "/disable", admin, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_PROTECTED"));
    }

    @Test
    void usersCanBeFilteredAndSearched() throws Exception {
        patient("anna@test");
        User ben = patient("ben@test");
        doctor("d@test");
        call(HttpMethod.POST, "/admin/users/" + ben.getId() + "/disable", admin, null);
        call(HttpMethod.GET, "/admin/users", admin, null).andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.content[0].passwordHash").doesNotExist());
        call(HttpMethod.GET, "/admin/users?role=PATIENT", admin, null).andExpect(jsonPath("$.totalElements").value(2));
        call(HttpMethod.GET, "/admin/users?status=DISABLED", admin, null).andExpect(jsonPath("$.content[0].email").value("ben@test"));
        call(HttpMethod.GET, "/admin/users?q=ANNA", admin, null).andExpect(jsonPath("$.totalElements").value(1));
        call(HttpMethod.GET, "/admin/users?q=%25", admin, null).andExpect(jsonPath("$.totalElements").value(0)); // % is not a wildcard
    }

    @Test
    void savedBookingPolicyIsAppliedToBookings() throws Exception {
        User d = doctor("d@test");
        User p = patient("p@test");
        call(HttpMethod.GET, "/booking-policy", p, null).andExpect(jsonPath("$.maxReschedules").value(2)); // the default
        call(HttpMethod.PUT, "/admin/booking-policy", admin, "{\"paymentHoldMinutes\":60,\"cancellationCutoffHours\":168,\"maxReschedules\":0}")
                .andExpect(status().isOk());
        call(HttpMethod.GET, "/booking-policy", p, null).andExpect(jsonPath("$.cancellationCutoffHours").value(168));

        var a = appointments.book(as(p), new BookAppointmentRequest(d.getId(), tomorrowAt(10, 0), null), null).appointment();
        assertThat(Duration.between(Instant.now(), a.expiresAt()).toMinutes()).isBetween(58L, 60L);
        jdbc.update("UPDATE appointments SET status = 'CONFIRMED' WHERE id = ?", a.id());
        call(HttpMethod.POST, "/appointments/" + a.id() + "/cancel", p, "{}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANCELLATION_WINDOW_CLOSED"));

        call(HttpMethod.PUT, "/admin/booking-policy", admin, "{\"paymentHoldMinutes\":60,\"cancellationCutoffHours\":0,\"maxReschedules\":0}");
        call(HttpMethod.POST, "/appointments/" + a.id() + "/reschedule", p, "{\"newStartAt\":\"" + tomorrowAt(11, 0) + "\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESCHEDULE_LIMIT_REACHED"));
        call(HttpMethod.POST, "/appointments/" + a.id() + "/cancel", p, "{}").andExpect(status().isOk());
        assertThat(audits("BOOKING_POLICY_UPDATED")).isEqualTo(2);
    }

    @Test
    void bookingPolicyOutsideTheLimitsIsRejected() throws Exception {
        call(HttpMethod.PUT, "/admin/booking-policy", admin, "{\"paymentHoldMinutes\":1,\"cancellationCutoffHours\":2,\"maxReschedules\":2}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.paymentHoldMinutes").exists());
        call(HttpMethod.PUT, "/admin/booking-policy", admin, "{\"paymentHoldMinutes\":15}").andExpect(status().isBadRequest());
    }
}
