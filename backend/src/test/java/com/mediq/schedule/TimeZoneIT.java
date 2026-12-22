package com.mediq.schedule;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediq.IntegrationTestBase;
import com.mediq.auth.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.*;
import java.time.zone.ZoneOffsetTransition;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Doctors outside India, over HTTP: registration with a time zone, weekly hours, availability and booking.
 * Dates are the zone's NEXT clock changes, looked up at run time, so the slots are always in the future.
 */
class TimeZoneIT extends IntegrationTestBase {
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final ZoneId AUCKLAND = ZoneId.of("Pacific/Auckland");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    private User admin;
    private User patient;

    @BeforeEach
    void setUp() {
        admin = admin();
        patient = patient("p@test");
    }

    private ResultActions call(HttpMethod method, String path, String token, String body) throws Exception {
        var req = request(method, "/api/v1" + path);
        if (token != null) req.header("Authorization", token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(req);
    }

    private JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private record Doctor(long id, String token) {}

    /** Registers, is approved, and works from start to end (local time) every day. */
    private Doctor doctorIn(ZoneId zone, String start, String end, int slotMinutes) throws Exception {
        JsonNode registered = read(call(HttpMethod.POST, "/auth/register-doctor", null, """
                {"fullName":"Dr Abroad","email":"abroad@test","password":"Password1!","specialtyId":1,"degree":"MD","experienceYears":5,
                 "about":"About","consultationFee":500,"licenseReference":"L1","timezone":"%s"}""".formatted(zone))
                .andExpect(status().isCreated()));
        Doctor d = new Doctor(registered.at("/user/id").asLong(), "Bearer " + registered.path("accessToken").asText());
        call(HttpMethod.POST, "/admin/doctors/" + d.id() + "/approve", bearer(admin), null).andExpect(status().isOk());
        List<String> rules = new ArrayList<>();
        for (int day = 1; day <= 7; day++) {
            rules.add("{\"weekday\":%d,\"startTime\":\"%s\",\"endTime\":\"%s\",\"slotDurationMinutes\":%d}".formatted(day, start, end, slotMinutes));
        }
        call(HttpMethod.PUT, "/doctor/schedule", d.token(), "{\"rules\":[" + String.join(",", rules) + "]}").andExpect(status().isOk());
        return d;
    }

    private List<Instant> slots(Doctor d, LocalDate day) throws Exception {
        List<Instant> starts = new ArrayList<>();
        read(call(HttpMethod.GET, "/doctors/" + d.id() + "/availability?from=" + day + "&to=" + day, null, null).andExpect(status().isOk()))
                .path("slots").forEach(s -> starts.add(Instant.parse(s.path("startAt").asText())));
        return starts;
    }

    private ResultActions book(Doctor d, Instant start) throws Exception {
        return call(HttpMethod.POST, "/appointments", bearer(patient), "{\"doctorId\":" + d.id() + ",\"startAt\":\"" + start + "\"}");
    }

    private static ZoneOffsetTransition nextChange(ZoneId zone, boolean gap) {
        ZoneOffsetTransition t = zone.getRules().nextTransition(Instant.now().plus(Duration.ofDays(2)));
        while (t.isGap() != gap) t = zone.getRules().nextTransition(t.getInstant());
        return t;
    }

    @Test
    void sameLocalHourMovesInUtcAcrossTheClockChange() throws Exception {
        Doctor d = doctorIn(NEW_YORK, "09:00", "10:00", 60);
        LocalDate change = nextChange(NEW_YORK, true).getDateTimeBefore().toLocalDate();
        Instant winter = change.minusDays(1).atTime(14, 0).toInstant(ZoneOffset.UTC); // 09:00 at UTC-5
        Instant summer = change.plusDays(1).atTime(13, 0).toInstant(ZoneOffset.UTC);  // 09:00 at UTC-4
        assertThat(slots(d, change.minusDays(1))).containsExactly(winter);
        assertThat(slots(d, change.plusDays(1))).containsExactly(summer);

        book(d, winter).andExpect(status().isCreated()).andExpect(jsonPath("$.doctorTimezone").value("America/New_York"))
                .andExpect(jsonPath("$.startAt").value(winter.toString()));
        book(d, summer).andExpect(status().isCreated());
        book(d, summer.plus(Duration.ofHours(1))).andExpect(status().isConflict()); // 10:00 local: right only for winter
    }

    @Test
    void hourThatDoesNotExistIsNotOffered() throws Exception {
        Doctor d = doctorIn(NEW_YORK, "01:00", "04:00", 60);
        LocalDate change = nextChange(NEW_YORK, true).getDateTimeBefore().toLocalDate();
        List<Instant> slots = slots(d, change);
        assertThat(slots).containsExactly(change.atTime(6, 0).toInstant(ZoneOffset.UTC),  // 01:00 at UTC-5
                change.atTime(7, 0).toInstant(ZoneOffset.UTC));                              // 03:00 at UTC-4
        for (Instant s : slots) book(d, s).andExpect(status().isCreated());
        assertThat(slots(d, change)).isEmpty();
    }

    @Test
    void hourThatHappensTwiceIsOfferedOnce() throws Exception {
        Doctor d = doctorIn(NEW_YORK, "01:00", "03:00", 60);
        LocalDate change = nextChange(NEW_YORK, false).getDateTimeBefore().toLocalDate();
        Instant first = change.atTime(5, 0).toInstant(ZoneOffset.UTC);  // 01:00 at UTC-4
        Instant second = change.atTime(6, 0).toInstant(ZoneOffset.UTC); // 01:00 again, at UTC-5
        assertThat(slots(d, change)).containsExactly(first, change.atTime(7, 0).toInstant(ZoneOffset.UTC));
        book(d, second).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SLOT_UNAVAILABLE"));
        book(d, first).andExpect(status().isCreated());
    }

    @Test
    void localDayThatIsYesterdayInUtcWorksFromSlotToReschedule() throws Exception {
        Doctor d = doctorIn(AUCKLAND, "09:00", "11:00", 60);
        LocalDate day = LocalDate.now(AUCKLAND).plusDays(4);
        Instant nine = day.atTime(9, 0).atZone(AUCKLAND).toInstant();
        assertThat(LocalDate.ofInstant(nine, ZoneOffset.UTC)).isEqualTo(day.minusDays(1));
        assertThat(slots(d, day)).containsExactly(nine, nine.plus(Duration.ofHours(1)));

        long id = read(book(d, nine).andExpect(status().isCreated())).path("id").asLong();
        assertThat(slots(d, day)).containsExactly(nine.plus(Duration.ofHours(1)));

        // Leave for the whole local day: nothing is left on it, and the days around it are untouched.
        call(HttpMethod.POST, "/doctor/schedule-exceptions", d.token(), "{\"type\":\"LEAVE\",\"startAt\":\"%s\",\"endAt\":\"%s\"}".formatted(
                day.atStartOfDay(AUCKLAND).toInstant(), day.plusDays(1).atStartOfDay(AUCKLAND).toInstant())).andExpect(status().isCreated());
        assertThat(slots(d, day)).isEmpty();
        assertThat(slots(d, day.minusDays(1))).hasSize(2);
        List<Instant> nextDay = slots(d, day.plusDays(1));
        assertThat(nextDay).hasSize(2);

        call(HttpMethod.POST, "/appointments/" + id + "/reschedule", bearer(patient), "{\"newStartAt\":\"" + nextDay.getFirst() + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.startAt").value(nextDay.getFirst().toString()));
        assertThat(slots(d, day.plusDays(1))).containsExactly(nextDay.get(1));
    }
}
