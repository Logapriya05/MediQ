package com.mediq.appointment;

import com.mediq.appointment.AppointmentDtos.*;
import com.mediq.audit.AuditService;
import com.mediq.auth.CurrentUser;
import com.mediq.auth.UserRepository;
import com.mediq.common.ApiException;
import com.mediq.common.PageResponse;
import com.mediq.doctor.DoctorProfile;
import com.mediq.doctor.DoctorProfileRepository;
import com.mediq.notification.EmailOutbox;
import com.mediq.notification.NotificationRequested;
import com.mediq.payment.Payment;
import com.mediq.payment.PaymentRepository;
import com.mediq.payment.PaymentStatus;
import com.mediq.schedule.ScheduleService;
import com.mediq.schedule.TimeRange;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AppointmentService {
    private final AppointmentRepository appointments;
    private final DoctorProfileRepository doctors;
    private final UserRepository users;
    private final PaymentRepository payments;
    private final ScheduleService scheduleService;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final EmailOutbox emails;
    private final BookingPolicyService policy;
    private final Clock clock;

    public AppointmentService(AppointmentRepository appointments, DoctorProfileRepository doctors, UserRepository users,
                              PaymentRepository payments, ScheduleService scheduleService, AuditService audit,
                              ApplicationEventPublisher events, EmailOutbox emails, BookingPolicyService policy, Clock clock) {
        this.appointments = appointments;
        this.doctors = doctors;
        this.users = users;
        this.payments = payments;
        this.scheduleService = scheduleService;
        this.audit = audit;
        this.events = events;
        this.emails = emails;
        this.policy = policy;
        this.clock = clock;
    }

    /**
     * Books a slot. Two layers of protection:
     * 1. Re-validate that the requested start is a real, currently free slot (clear error message).
     * 2. Insert under the PostgreSQL exclusion constraint ex_appointments_no_overlap. If a concurrent
     *    request won the race between our check and our insert, the INSERT fails and we answer 409.
     *    Layer 2 is what actually guarantees "no double booking"; layer 1 alone would be a
     *    check-then-act race.
     *
     * Repeating a request with the same idempotency key (double click, lost answer) returns the first appointment in
     * its current state instead of a 409 for the patient's own booking. Without a key, a repeat is an ordinary conflict.
     */
    @Transactional
    public BookingResult book(CurrentUser caller, BookAppointmentRequest req, String idempotencyKey) {
        Instant now = clock.instant();
        appointments.lockDoctorCalendar(req.doctorId()); // racing bookings queue here instead of deadlocking
        if (idempotencyKey != null) {
            var earlier = appointments.findByPatientIdAndIdempotencyKey(caller.id(), idempotencyKey);
            if (earlier.isPresent()) return replay(caller, req, earlier.get());
        }
        DoctorProfile doctor = doctors.findWithDetails(req.doctorId())
                .filter(DoctorProfile::isBookable)
                .orElseThrow(() -> ApiException.notFound("Doctor"));
        TimeRange slot = scheduleService.findFreeSlotStartingAt(doctor, req.startAt(), Optional.empty())
                .orElseThrow(AppointmentService::slotUnavailable);

        Appointment appointment = new Appointment(users.getReferenceById(caller.id()), doctor, slot.start(), slot.end(),
                blankToNull(req.reason()), now, now.plus(Duration.ofMinutes(policy.current().paymentHoldMinutes())), idempotencyKey);
        try {
            appointments.saveAndFlush(appointment); // flush now so a constraint violation surfaces here
        } catch (DataIntegrityViolationException e) {
            // Two requests with one key but different doctors do not queue behind the same lock.
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains("ux_appointments_idempotency")) throw keyReused();
            throw slotUnavailable();
        }
        audit.record(caller.id(), "APPOINTMENT_BOOKED", "APPOINTMENT", appointment.getId(),
                "doctorId=" + doctor.getUserId() + ",startAt=" + slot.start());
        return new BookingResult(toDto(appointment, caller, null), false);
    }

    private BookingResult replay(CurrentUser caller, BookAppointmentRequest req, Appointment a) {
        boolean sameRequest = a.getDoctor().getUserId().equals(req.doctorId())
                && (a.getStartAt().equals(req.startAt()) || a.getRescheduleCount() > 0); // moved since: the original time is gone
        if (!sameRequest) throw keyReused();
        return new BookingResult(toDto(a, caller, latestPaymentStatus(a.getId())), true);
    }

    @Transactional(readOnly = true)
    public PageResponse<AppointmentDto> listForPatient(CurrentUser caller, int page, int size) {
        Page<Appointment> result = appointments.findByPatientIdOrderByStartAtDesc(caller.id(), pageable(page, size));
        return withPayments(result, caller);
    }

    @Transactional(readOnly = true)
    public PageResponse<AppointmentDto> listForDoctor(CurrentUser caller, Instant from, Instant to, int page, int size) {
        // Explicit bounds instead of "(:p is null or ...)": PostgreSQL cannot infer the type of a null timestamptz parameter.
        Instant lower = from != null ? from : Instant.EPOCH;
        Instant upper = to != null ? to : Instant.parse("9999-12-31T00:00:00Z");
        Page<Appointment> result = appointments.findForDoctor(caller.id(), lower, upper, pageable(page, size));
        return withPayments(result, caller);
    }

    /** For admins. Seeing who visits which doctor is sensitive, so each look is audited. */
    @Transactional
    public PageResponse<AppointmentDto> listAll(CurrentUser caller, int page, int size) {
        audit.record(caller.id(), "ADMIN_VIEWED_APPOINTMENTS", "APPOINTMENT", null, "page=" + page);
        return withPayments(appointments.findAllByOrderByStartAtDesc(pageable(page, size)), caller);
    }

    @Transactional
    public AppointmentDto get(CurrentUser caller, Long id) {
        Appointment a = appointments.findWithDetails(id).orElseThrow(() -> ApiException.notFound("Appointment"));
        requireCanView(caller, a);
        if (caller.isAdmin()) audit.record(caller.id(), "ADMIN_VIEWED_APPOINTMENT", "APPOINTMENT", id, null);
        return toDto(a, caller, latestPaymentStatus(a.getId()));
    }

    /**
     * Patient (owner), treating doctor, or admin may cancel. Patients must respect the cut-off.
     * If money was captured, the payment moves to REFUND_PENDING and RefundService executes it.
     */
    @Transactional
    public AppointmentDto cancel(CurrentUser caller, Long id, String reason) {
        Instant now = clock.instant();
        Appointment a = lockAndLoad(id);
        requireCanView(caller, a);
        if (caller.isPatient() && a.getStatus() == AppointmentStatus.CONFIRMED && withinCutoff(a, now)) {
            throw ApiException.conflict("CANCELLATION_WINDOW_CLOSED",
                    "Appointments can be cancelled up to " + policy.current().cancellationCutoffHours() + " hours before start");
        }
        boolean wasConfirmed = a.getStatus() == AppointmentStatus.CONFIRMED;
        a.cancel(caller.id(), blankToNull(reason), now);

        String refundOutcome = "NO_PAYMENT";
        for (Payment p : payments.findByAppointmentIdForUpdate(a.getId())) {
            if (p.getStatus() == PaymentStatus.CAPTURED) {
                p.requestRefund(now); // RefundService sends it to the provider after this commits
                refundOutcome = "REFUND_PENDING";
            } else if (p.getStatus().isOpen()) {
                p.closeWithAppointment(now); // a late success triggers a refund
            }
        }
        audit.record(caller.id(), "APPOINTMENT_CANCELLED", "APPOINTMENT", a.getId(),
                "by=" + caller.role() + ",policy=" + refundOutcome);
        notifyBoth(a, "APPOINTMENT_CANCELLED", "Appointment #" + a.getId() + " was cancelled");
        emails.cancelled(a, wasConfirmed);
        return toDto(a, caller, latestPaymentStatus(a.getId()));
    }

    /**
     * Controlled reschedule by the patient: same doctor, new slot must be free (exclusion constraint
     * again guards the race), limited number of times, before the cut-off. Old/new times are audited.
     */
    @Transactional
    public AppointmentDto reschedule(CurrentUser caller, Long id, Instant newStartAt) {
        Instant now = clock.instant();
        Appointment a = lockAndLoad(id);
        if (!a.getPatient().getId().equals(caller.id())) {
            throw ApiException.notFound("Appointment");
        }
        if (!a.getStatus().holdsSlot()) {
            throw ApiException.conflict("INVALID_STATE_TRANSITION", "Only pending or confirmed appointments can be rescheduled");
        }
        if (withinCutoff(a, now)) {
            throw ApiException.conflict("RESCHEDULE_WINDOW_CLOSED", "Too close to the appointment start to reschedule");
        }
        if (a.getRescheduleCount() >= policy.current().maxReschedules()) {
            throw ApiException.conflict("RESCHEDULE_LIMIT_REACHED", "This appointment was already rescheduled the maximum number of times");
        }
        DoctorProfile doctor = a.getDoctor();
        if (!doctor.isListed()) throw slotUnavailable();
        appointments.lockDoctorCalendar(doctor.getUserId());
        TimeRange slot = scheduleService.findFreeSlotStartingAt(doctor, newStartAt, Optional.of(a.getId()))
                .orElseThrow(AppointmentService::slotUnavailable);
        Instant oldStart = a.getStartAt();
        a.moveTo(slot.start(), slot.end(), now);
        try {
            appointments.saveAndFlush(a);
        } catch (DataIntegrityViolationException e) {
            throw slotUnavailable();
        }
        audit.record(caller.id(), "APPOINTMENT_RESCHEDULED", "APPOINTMENT", a.getId(),
                "from=" + oldStart + ",to=" + slot.start());
        notifyBoth(a, "APPOINTMENT_RESCHEDULED", "Appointment #" + a.getId() + " was rescheduled");
        // An unpaid hold gets its first email when the payment confirms it.
        if (a.getStatus() == AppointmentStatus.CONFIRMED) emails.rescheduled(a);
        return toDto(a, caller, latestPaymentStatus(a.getId()));
    }

    /** Treating doctor marks a confirmed appointment as COMPLETED or NO_SHOW once it has started. */
    @Transactional
    public AppointmentDto markOutcome(CurrentUser caller, Long id, AppointmentStatus outcome) {
        if (outcome != AppointmentStatus.COMPLETED && outcome != AppointmentStatus.NO_SHOW) {
            throw ApiException.badRequest("INVALID_OUTCOME", "Outcome must be COMPLETED or NO_SHOW");
        }
        Instant now = clock.instant();
        Appointment a = lockAndLoad(id);
        if (!a.getDoctor().getUserId().equals(caller.id())) {
            throw ApiException.notFound("Appointment");
        }
        if (now.isBefore(a.getStartAt())) {
            throw ApiException.conflict("TOO_EARLY", "The appointment has not started yet");
        }
        a.transitionTo(outcome, now);
        audit.record(caller.id(), "APPOINTMENT_" + outcome.name(), "APPOINTMENT", a.getId(), null);
        return toDto(a, caller, latestPaymentStatus(a.getId()));
    }

    /** Called by the payment module, inside its transaction, after a verified capture. */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void confirmPaid(Appointment a, Instant now) {
        a.transitionTo(AppointmentStatus.CONFIRMED, now);
        audit.record(null, "APPOINTMENT_CONFIRMED", "APPOINTMENT", a.getId(), "trigger=payment_webhook");
        notifyBoth(a, "APPOINTMENT_CONFIRMED", "Appointment #" + a.getId() + " is confirmed");
        emails.confirmed(a);
    }

    /**
     * Frees slots whose payment hold ran out. Runs periodically; each row is locked and re-checked.
     * @param keep appointments to leave alone this time, because it is not known yet whether they were paid
     */
    @Transactional
    public int expireStalePendingAppointments(Set<Long> keep) {
        Instant now = clock.instant();
        int count = 0;
        for (Long id : appointments.findExpiredPendingIds(now)) {
            if (keep.contains(id)) continue;
            Appointment a = appointments.findByIdForUpdate(id).orElse(null);
            if (a == null || a.getStatus() != AppointmentStatus.PENDING_PAYMENT
                    || a.getExpiresAt() == null || !a.getExpiresAt().isBefore(now)) {
                continue; // a webhook confirmed it meanwhile
            }
            a.transitionTo(AppointmentStatus.EXPIRED, now);
            for (Payment p : payments.findByAppointmentIdForUpdate(id)) {
                if (p.getStatus().isOpen()) p.closeWithAppointment(now);
            }
            audit.record(null, "APPOINTMENT_EXPIRED", "APPOINTMENT", id, null);
            count++;
        }
        return count;
    }

    public Appointment lockAndLoad(Long id) {
        return appointments.findByIdForUpdate(id).orElseThrow(() -> ApiException.notFound("Appointment"));
    }

    /** Ownership rule. Non-owners get 404 (not 403) so ids of other people's appointments are not confirmed. */
    public static void requireCanView(CurrentUser caller, Appointment a) {
        boolean allowed = caller.isAdmin()
                || (caller.isPatient() && a.getPatient().getId().equals(caller.id()))
                || (caller.isDoctor() && a.getDoctor().getUserId().equals(caller.id()));
        if (!allowed) throw ApiException.notFound("Appointment");
        if (caller.isDoctor() && !a.getDoctor().isApproved()) throw ApiException.doctorNotApproved();
    }

    private boolean withinCutoff(Appointment a, Instant now) {
        return now.plus(Duration.ofHours(policy.current().cancellationCutoffHours())).isAfter(a.getStartAt());
    }

    private void notifyBoth(Appointment a, String type, String message) {
        events.publishEvent(new NotificationRequested(a.getPatient().getId(), type, message));
        events.publishEvent(new NotificationRequested(a.getDoctor().getUserId(), type, message));
    }

    private PaymentStatus latestPaymentStatus(Long appointmentId) {
        return payments.findFirstByAppointmentIdOrderByCreatedAtDesc(appointmentId).map(Payment::getStatus).orElse(null);
    }

    private PageResponse<AppointmentDto> withPayments(Page<Appointment> page, CurrentUser caller) {
        List<Long> ids = page.getContent().stream().map(Appointment::getId).toList();
        Map<Long, Payment> latest = ids.isEmpty() ? Map.of() : payments.findByAppointmentIdIn(ids).stream()
                .collect(Collectors.toMap(Payment::getAppointmentId, Function.identity(),
                        (x, y) -> x.getCreatedAt().isAfter(y.getCreatedAt()) ? x : y));
        return PageResponse.of(page.map(a -> toDto(a, caller,
                Optional.ofNullable(latest.get(a.getId())).map(Payment::getStatus).orElse(null))));
    }

    private AppointmentDto toDto(Appointment a, CurrentUser caller, PaymentStatus paymentStatus) {
        DoctorProfile d = a.getDoctor();
        boolean mayReadReason = !caller.isAdmin();
        return new AppointmentDto(a.getId(), d.getUserId(), d.getUser().getFullName(), d.getSpecialty().getName(),
                d.getImageUrl(), d.getTimezone(), a.getPatient().getId(), a.getPatient().getFullName(),
                a.getStartAt(), a.getEndAt(), a.getStatus(), mayReadReason ? a.getReason() : null,
                a.getFee(), a.getCurrency(), a.getExpiresAt(), paymentStatus, a.getRescheduleCount(),
                a.getCancelledAt(), a.getCancellationReason(), a.getCreatedAt());
    }

    private static PageRequest pageable(int page, int size) {
        return PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static ApiException keyReused() {
        return ApiException.conflict("IDEMPOTENCY_KEY_REUSED", "This Idempotency-Key was already used for a different booking");
    }

    private static ApiException slotUnavailable() {
        return ApiException.conflict("SLOT_UNAVAILABLE", "This slot is no longer available");
    }
}
