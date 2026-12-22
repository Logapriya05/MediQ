package com.mediq.schedule;

import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.appointment.AppointmentService;
import com.mediq.appointment.AppointmentStatus;
import com.mediq.auth.User;
import com.mediq.common.ApiException;
import com.mediq.schedule.ScheduleDtos.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

/** Changing hours or taking leave never cancels a booking silently: the doctor is told what is affected. */
class ScheduleImpactIT extends IntegrationTestBase {
    @Autowired ScheduleService service;
    @Autowired AppointmentService appointments;

    User doctor;
    User patient;

    @BeforeEach
    void people() {
        doctor = doctor("doc@test");
        patient = patient("p@test");
    }

    private Long book(int hour) {
        return appointments.book(as(patient), new BookAppointmentRequest(doctor.getId(), tomorrowAt(hour, 0), null), null).appointment().id();
    }

    private CreateExceptionRequest leave(int from, int to) {
        return new CreateExceptionRequest(tomorrowAt(from, 0), tomorrowAt(to, 0), ScheduleException.Type.LEAVE, null);
    }

    @Test
    void newHoursReportAppointmentsTheyNoLongerCover() {
        Long early = book(9);
        book(15);
        Long cancelled = book(10);
        appointments.cancel(as(patient), cancelled, null);
        int weekday = tomorrowAt(0, 0).atZone(ZoneOffset.UTC).getDayOfWeek().getValue();

        var afternoons = new WeeklyScheduleRequest(List.of(new ScheduleRuleDto(weekday, LocalTime.of(14, 0), LocalTime.of(18, 0), 30)));
        assertThat(service.replaceWeeklySchedule(doctor.getId(), afternoons).appointmentsOutsideHours()).isEqualTo(1);
        assertThat(appointments.get(as(patient), early).status()).isEqualTo(AppointmentStatus.PENDING_PAYMENT);
        assertThat(service.replaceWeeklySchedule(doctor.getId(), new WeeklyScheduleRequest(List.of())).appointmentsOutsideHours()).isEqualTo(2);
    }

    @Test
    void leaveReportsTheAppointmentsInsideIt() {
        book(9);
        book(15);
        assertThat(service.addException(doctor.getId(), leave(8, 12)).bookedAppointments()).isEqualTo(1);
        assertThat(service.addException(doctor.getId(), leave(16, 18)).bookedAppointments()).isZero();
        assertThat(service.upcomingExceptions(doctor.getId())).extracting(ExceptionDto::bookedAppointments).containsExactly(1, 0);
    }

    /** Either the leave sees the booking, or the booking sees the leave. Never neither. */
    @Test
    void leaveAndBookingAtTheSameMomentNeverMissEachOther() throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (int hour = 8; hour < 20; hour++) {
                int h = hour;
                CyclicBarrier together = new CyclicBarrier(2);
                Future<Boolean> booking = pool.submit(() -> {
                    together.await();
                    try {
                        book(h);
                        return true;
                    } catch (ApiException e) {
                        return false;
                    }
                });
                Future<Integer> leave = pool.submit(() -> {
                    together.await();
                    return service.addException(doctor.getId(), leave(h, h + 1)).bookedAppointments();
                });
                assertThat(leave.get(30, TimeUnit.SECONDS)).isEqualTo(booking.get(30, TimeUnit.SECONDS) ? 1 : 0);
            }
        }
    }
}
