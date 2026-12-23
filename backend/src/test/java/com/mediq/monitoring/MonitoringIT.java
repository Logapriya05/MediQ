package com.mediq.monitoring;

import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.appointment.AppointmentService;
import com.mediq.auth.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.actuate.endpoint.HealthEndpointGroups;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(OutputCaptureExtension.class)
class MonitoringIT extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired AppointmentService appointments;
    @Autowired HealthEndpointGroups healthGroups;

    @Test
    void healthIsPublicButDetailsAreForAdmins() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP")).andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/health").header("Authorization", bearer(patient("p@test"))))
                .andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/health").header("Authorization", bearer(admin())))
                .andExpect(jsonPath("$.components.db.status").value("UP"))
                .andExpect(jsonPath("$.components.backgroundJobs.details", hasKey("RefundService.processDue")));
    }

    @Test
    void probesDoNotDependOnTheDatabase() throws Exception {
        for (String probe : new String[]{"liveness", "readiness"}) {
            mvc.perform(get("/actuator/health/" + probe)).andExpect(status().isOk());
            assertThat(healthGroups.get(probe).isMember(probe + "State")).isTrue();
            assertThat(healthGroups.get(probe).isMember("db")).isFalse();
            assertThat(healthGroups.get(probe).isMember("backgroundJobs")).isFalse();
        }
    }

    @Test
    void metricsAndSystemStatusRequireAdmin() throws Exception {
        String patient = bearer(patient("p@test"));
        String admin = bearer(admin());
        for (String path : new String[]{"/actuator/metrics", "/api/v1/admin/system"}) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization", patient)).andExpect(status().isForbidden());
            mvc.perform(get(path).header("Authorization", admin)).andExpect(status().isOk());
        }
    }

    @Test
    void systemStatusReportsTrafficQueuesAndActivity() throws Exception {
        User p = patient("p@test");
        appointments.book(as(p), new BookAppointmentRequest(doctor("d@test").getId(), tomorrowAt(10, 0), null), null);
        String admin = bearer(admin());
        // The counts are shared with the other test classes, so make this endpoint one of the busiest.
        for (int i = 0; i < 50; i++) mvc.perform(get("/api/v1/doctors")).andExpect(status().isOk());

        mvc.perform(get("/api/v1/admin/system").header("Authorization", admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.jobs[*].name", hasItems("AppointmentExpiryJob.sweep", "EmailSender.sendDue", "RefundService.processDue")))
                .andExpect(jsonPath("$.requests.minutes.length()").value(60))
                .andExpect(jsonPath("$.requests.succeeded", greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.endpoints[*].route", hasItem("/api/v1/doctors")))
                .andExpect(jsonPath("$.resources.dbConnectionsMax").value(20))
                .andExpect(jsonPath("$.queues.refundsPending").value(0))
                .andExpect(jsonPath("$.queues.messagesDue").value(0)).andExpect(jsonPath("$.queues.messagesFailed").value(0))
                .andExpect(jsonPath("$.last24h.APPOINTMENT_BOOKED").value(1));
    }

    @Test
    void oneRequestIdLinksResponseErrorBodyAndLogs(CapturedOutput output) throws Exception {
        User p = patient("p@test");
        mvc.perform(get("/api/v1/appointments/999?note=secret").header("Authorization", bearer(p)).header("X-Request-Id", "test-request-1"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Request-Id", "test-request-1"))
                .andExpect(jsonPath("$.requestId").value("test-request-1"));
        assertThat(output).contains("[test-request-1]").contains("GET /api/v1/appointments/999 -> 404").doesNotContain("secret");

        // Security's own refusals carry one too, and text that is not a plain id is replaced.
        mvc.perform(get("/api/v1/me").header("X-Request-Id", "bad id {}")).andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Request-Id", matchesPattern("[0-9a-f-]{36}")))
                .andExpect(jsonPath("$.requestId").exists());
    }

    @Test
    void callerMistakesAreNotReportedAsServerErrors() throws Exception {
        mvc.perform(post("/api/v1/auth/unknown")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType());
    }
}
