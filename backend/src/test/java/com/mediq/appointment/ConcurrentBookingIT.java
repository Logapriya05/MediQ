package com.mediq.appointment;

import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.auth.User;
import com.mediq.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The key backend requirement: simultaneous requests can never double-book a doctor. */
class ConcurrentBookingIT extends IntegrationTestBase {
    @Autowired AppointmentService service;

    @Test
    void manySimultaneousBookingsForSameSlot_exactlyOneSucceeds() throws Exception {
        User doctor = doctor("doc@test");
        int attempts = 12;
        List<User> patientsList = new ArrayList<>();
        for (int i = 0; i < attempts; i++) patientsList.add(patient("p" + i + "@test"));
        Instant slot = tomorrowAt(10, 0);

        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch ready = new CountDownLatch(attempts);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger slotTaken = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (User p : patientsList) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await(); // release all threads at the same moment
                try {
                    service.book(as(p), new BookAppointmentRequest(doctor.getId(), slot, null), null);
                    success.incrementAndGet();
                } catch (ApiException e) {
                    if ("SLOT_UNAVAILABLE".equals(e.getCode())) slotTaken.incrementAndGet();
                    else throw e;
                }
                return null;
            }));
        }
        ready.await();
        go.countDown();
        for (Future<?> f : futures) f.get(30, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(success.get()).isEqualTo(1);
        assertThat(slotTaken.get()).isEqualTo(attempts - 1);
        Integer active = jdbc.queryForObject("""
                SELECT count(*) FROM appointments WHERE doctor_id = ? AND status IN ('PENDING_PAYMENT','CONFIRMED')
                """, Integer.class, doctor.getId());
        assertThat(active).isEqualTo(1);
    }

    @Test
    void databaseRejectsOverlappingRangesEvenWithDifferentDurations() {
        // Bypass all Java checks: the constraint alone must stop an overlapping 45-minute booking.
        User doctor = doctor("doc@test");
        User p1 = patient("p1@test");
        User p2 = patient("p2@test");
        insertRaw(p1, doctor, tomorrowAt(10, 0), tomorrowAt(10, 30), "CONFIRMED");
        assertThatThrownBy(() -> insertRaw(p2, doctor, tomorrowAt(10, 15), tomorrowAt(11, 0), "PENDING_PAYMENT"))
                .isInstanceOf(DataIntegrityViolationException.class);
        // Adjacent ranges ([10:30, 11:00)) are fine, and cancelled rows do not hold time.
        insertRaw(p2, doctor, tomorrowAt(10, 30), tomorrowAt(11, 0), "PENDING_PAYMENT");
        insertRaw(p2, doctor, tomorrowAt(10, 0), tomorrowAt(10, 30), "CANCELLED");
    }

    @Test
    void cancelledSlotCanBeBookedAgain() {
        User doctor = doctor("doc@test");
        User p1 = patient("p1@test");
        User p2 = patient("p2@test");
        var first = service.book(as(p1), new BookAppointmentRequest(doctor.getId(), tomorrowAt(9, 0), null), null).appointment();
        service.cancel(as(p1), first.id(), "changed plans");
        var second = service.book(as(p2), new BookAppointmentRequest(doctor.getId(), tomorrowAt(9, 0), null), null).appointment();
        assertThat(second.status()).isEqualTo(AppointmentStatus.PENDING_PAYMENT);
    }

    @Test
    void bookingOutsideScheduleOrOnLeaveIsRejected() {
        User doctor = doctor("doc@test");
        User p = patient("p@test");
        // 21:00 is outside 08:00-20:00; 10:10 is not a slot boundary.
        for (Instant bad : new Instant[]{tomorrowAt(21, 0), tomorrowAt(10, 10)}) {
            assertThatThrownBy(() -> service.book(as(p), new BookAppointmentRequest(doctor.getId(), bad, null), null).appointment())
                    .isInstanceOf(ApiException.class).hasMessageContaining("no longer available");
        }
        jdbc.update("INSERT INTO schedule_exceptions (doctor_id, start_at, end_at, exception_type) VALUES (?,?,?,'LEAVE')",
                doctor.getId(), Timestamp.from(tomorrowAt(12, 0)), Timestamp.from(tomorrowAt(14, 0)));
        assertThatThrownBy(() -> service.book(as(p), new BookAppointmentRequest(doctor.getId(), tomorrowAt(12, 30), null), null).appointment())
                .isInstanceOf(ApiException.class);
    }

    @Test
    void expiredHoldsReleaseTheSlot() {
        User doctor = doctor("doc@test");
        User p = patient("p@test");
        var a = service.book(as(p), new BookAppointmentRequest(doctor.getId(), tomorrowAt(15, 0), null), null).appointment();
        jdbc.update("UPDATE appointments SET expires_at = now() - interval '1 minute' WHERE id = ?", a.id());
        assertThat(service.expireStalePendingAppointments(java.util.Set.of())).isEqualTo(1);
        assertThat(service.get(as(p), a.id()).status()).isEqualTo(AppointmentStatus.EXPIRED);
        service.book(as(patient("p2@test")), new BookAppointmentRequest(doctor.getId(), tomorrowAt(15, 0), null), null);
    }

    private void insertRaw(User patient, User doctor, Instant start, Instant end, String status) {
        jdbc.update("""
                INSERT INTO appointments (patient_id, doctor_id, start_at, end_at, status, fee, currency)
                VALUES (?, ?, ?, ?, ?, 500, 'INR')
                """, patient.getId(), doctor.getId(), Timestamp.from(start), Timestamp.from(end), status);
    }
}
