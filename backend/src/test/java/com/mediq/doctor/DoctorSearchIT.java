package com.mediq.doctor;

import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.appointment.AppointmentService;
import com.mediq.auth.User;
import com.mediq.schedule.DoctorSchedule;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DoctorSearchIT extends IntegrationTestBase {
    @Autowired MockMvc mvc;
    @Autowired AppointmentService appointments;

    private final LocalDate tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1);

    private ResultActions search(String query) throws Exception {
        return mvc.perform(get("/api/v1/doctors?" + query)).andExpect(status().isOk());
    }

    /** Works only tomorrow's weekday, 10:00-10:30: a single slot. */
    private User doctorWithOneSlot(String email) {
        User d = doctor(email);
        jdbc.update("DELETE FROM doctor_schedules WHERE doctor_id = ?", d.getId());
        schedules.save(new DoctorSchedule(d.getId(), tomorrow.getDayOfWeek().getValue(), LocalTime.of(10, 0), LocalTime.of(10, 30), 30));
        return d;
    }

    @Test
    void dateFilterFindsOnlyDoctorsWithAFreeSlotThatDay() throws Exception {
        User free = doctorWithOneSlot("a-free@test");
        User booked = doctorWithOneSlot("b-booked@test");
        User onLeave = doctorWithOneSlot("c-leave@test");
        User paused = doctorWithOneSlot("d-paused@test");
        doctorWithOneSlot("e-other-day@test");
        jdbc.update("UPDATE doctor_schedules SET weekday = weekday % 7 + 1 WHERE doctor_id = 5");
        var held = appointments.book(as(patient("p@test")), new BookAppointmentRequest(booked.getId(), tomorrowAt(10, 0), null), null).appointment();
        jdbc.update("INSERT INTO schedule_exceptions (doctor_id, start_at, end_at, exception_type) VALUES (?,?,?,'LEAVE')",
                onLeave.getId(), Timestamp.from(tomorrowAt(0, 0)), Timestamp.from(tomorrowAt(23, 0)));
        jdbc.update("UPDATE doctor_profiles SET accepting_appointments = false WHERE user_id = ?", paused.getId());

        search("date=" + tomorrow).andExpect(jsonPath("$.content[*].id", contains(free.getId().intValue())))
                .andExpect(jsonPath("$.totalElements").value(1));
        search("").andExpect(jsonPath("$.totalElements").value(5));
        search("date=" + tomorrow.minusDays(7)).andExpect(jsonPath("$.content", empty()));

        appointments.cancel(as(users.findById(held.patientId()).orElseThrow()), held.id(), null);
        search("date=" + tomorrow).andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void dateIsTheDoctorsLocalDate() throws Exception {
        User d = doctorWithOneSlot("kolkata@test");
        // 02:00 in Kolkata is still the previous day in UTC.
        jdbc.update("UPDATE doctor_profiles SET timezone = 'Asia/Kolkata' WHERE user_id = ?", d.getId());
        LocalDate day = tomorrow.plusDays(1);
        jdbc.update("UPDATE doctor_schedules SET weekday = ?, start_time = '02:00', end_time = '02:30' WHERE doctor_id = ?",
                day.getDayOfWeek().getValue(), d.getId());
        search("date=" + day).andExpect(jsonPath("$.totalElements").value(1));
        search("date=" + day.minusDays(1)).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void sortsByAFixedListOfOrdersAndPagesTheDateFilter() throws Exception {
        for (int i = 1; i <= 3; i++) {
            User d = doctor("d" + i + "@test");
            jdbc.update("UPDATE doctor_profiles SET consultation_fee = ?, experience_years = ? WHERE user_id = ?", 1000 - i, i, d.getId());
        }
        search("sort=FEE").andExpect(jsonPath("$.content[*].id", contains(3, 2, 1)));
        search("sort=EXPERIENCE&date=" + tomorrow).andExpect(jsonPath("$.content[*].id", contains(3, 2, 1)));
        search("size=2&page=1&date=" + tomorrow).andExpect(jsonPath("$.content[*].id", contains(3)))
                .andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.totalPages").value(2));
        search("size=2&page=9&date=" + tomorrow).andExpect(jsonPath("$.content", empty()));
        mvc.perform(get("/api/v1/doctors?sort=user.passwordHash")).andExpect(status().isBadRequest());
    }

    @Test
    void nameSearchIgnoresCaseAndTreatsWildcardsAsText() throws Exception {
        doctor("meera@test");
        doctor("arjun@test");
        search("name=MEERA").andExpect(jsonPath("$.totalElements").value(1));
        search("name=meera&date=" + tomorrow).andExpect(jsonPath("$.totalElements").value(1));
        search("name=%25").andExpect(jsonPath("$.totalElements").value(0));
        search("name=_").andExpect(jsonPath("$.totalElements").value(0));
    }
}
