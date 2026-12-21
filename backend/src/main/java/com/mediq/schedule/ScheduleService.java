package com.mediq.schedule;

import com.mediq.appointment.AppointmentRepository;
import com.mediq.audit.AuditService;
import com.mediq.common.ApiException;
import com.mediq.common.MediqProperties;
import com.mediq.doctor.ApprovalStatus;
import com.mediq.doctor.DoctorProfile;
import com.mediq.doctor.DoctorProfileRepository;
import com.mediq.schedule.ScheduleDtos.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class ScheduleService {
    private final DoctorScheduleRepository schedules;
    private final ScheduleExceptionRepository exceptions;
    private final DoctorProfileRepository doctors;
    private final AppointmentRepository appointments;
    private final AuditService audit;
    private final MediqProperties props;
    private final Clock clock;

    public ScheduleService(DoctorScheduleRepository schedules, ScheduleExceptionRepository exceptions,
                           DoctorProfileRepository doctors, AppointmentRepository appointments,
                           AuditService audit, MediqProperties props, Clock clock) {
        this.schedules = schedules;
        this.exceptions = exceptions;
        this.doctors = doctors;
        this.appointments = appointments;
        this.audit = audit;
        this.props = props;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public WeeklyScheduleResponse weeklySchedule(Long doctorId) {
        DoctorProfile d = doctors.findById(doctorId).orElseThrow(() -> ApiException.notFound("Doctor"));
        return new WeeklyScheduleResponse(d.getTimezone(),
                schedules.findByDoctorIdOrderByWeekdayAscStartTimeAsc(doctorId).stream().map(ScheduleRuleDto::from).toList());
    }

    /**
     * Replaces the caller's own weekly schedule. The doctor id always comes from the token,
     * so a doctor cannot edit someone else's schedule. Existing appointments are unaffected.
     */
    @Transactional
    public WeeklyScheduleResponse replaceWeeklySchedule(Long doctorId, WeeklyScheduleRequest req) {
        List<SlotGenerator.Rule> rules = req.rules().stream()
                .map(r -> new SlotGenerator.Rule(r.weekday(), r.startTime(), r.endTime(), r.slotDurationMinutes()))
                .toList();
        for (int i = 0; i < rules.size(); i++) {
            SlotGenerator.Rule r = rules.get(i);
            if (!r.end().isAfter(r.start())) {
                throw ApiException.badRequest("INVALID_SCHEDULE", "endTime must be after startTime");
            }
            if (Duration.between(r.start(), r.end()).toMinutes() < r.slotMinutes()) {
                throw ApiException.badRequest("INVALID_SCHEDULE", "A block must fit at least one slot");
            }
            for (int j = i + 1; j < rules.size(); j++) {
                if (SlotGenerator.overlapping(r, rules.get(j))) {
                    throw ApiException.badRequest("OVERLAPPING_SCHEDULE", "Two blocks overlap on weekday " + r.weekday());
                }
            }
        }
        schedules.deleteAllForDoctor(doctorId);
        schedules.flush();
        rules.forEach(r -> schedules.save(new DoctorSchedule(doctorId, r.weekday(), r.start(), r.end(), r.slotMinutes())));
        audit.record(doctorId, "SCHEDULE_REPLACED", "DOCTOR", doctorId, "rules=" + rules.size());
        return weeklySchedule(doctorId);
    }

    @Transactional
    public ExceptionDto addException(Long doctorId, CreateExceptionRequest req) {
        if (!req.endAt().isAfter(req.startAt())) {
            throw ApiException.badRequest("INVALID_RANGE", "endAt must be after startAt");
        }
        if (Duration.between(req.startAt(), req.endAt()).toDays() > 90) {
            throw ApiException.badRequest("INVALID_RANGE", "An exception may span at most 90 days");
        }
        ScheduleException e = exceptions.save(new ScheduleException(doctorId, req.startAt(), req.endAt(), req.type(),
                req.reason(), clock.instant()));
        audit.record(doctorId, "SCHEDULE_EXCEPTION_ADDED", "SCHEDULE_EXCEPTION", e.getId(), "type=" + req.type());
        return ExceptionDto.from(e);
    }

    @Transactional(readOnly = true)
    public List<ExceptionDto> upcomingExceptions(Long doctorId) {
        return exceptions.findByDoctorIdAndEndAtAfterOrderByStartAt(doctorId, clock.instant())
                .stream().map(ExceptionDto::from).toList();
    }

    @Transactional
    public void deleteException(Long doctorId, Long exceptionId) {
        ScheduleException e = exceptions.findById(exceptionId)
                .filter(x -> x.getDoctorId().equals(doctorId)) // ownership: 404 for other doctors' rows
                .orElseThrow(() -> ApiException.notFound("Schedule exception"));
        exceptions.delete(e);
        audit.record(doctorId, "SCHEDULE_EXCEPTION_REMOVED", "SCHEDULE_EXCEPTION", exceptionId, null);
    }

    /** Public availability for an approved doctor, for local dates [from, to] in the doctor's zone. */
    @Transactional(readOnly = true)
    public AvailabilityResponse availability(Long doctorId, LocalDate from, LocalDate to) {
        DoctorProfile d = doctors.findById(doctorId)
                .filter(p -> p.getApprovalStatus() == ApprovalStatus.APPROVED)
                .orElseThrow(() -> ApiException.notFound("Doctor"));
        if (to.isBefore(from)) {
            throw ApiException.badRequest("INVALID_RANGE", "to must not be before from");
        }
        if (Duration.between(from.atStartOfDay(), to.atStartOfDay()).toDays() >= props.booking().availabilityMaxDays()) {
            throw ApiException.badRequest("RANGE_TOO_LARGE", "At most " + props.booking().availabilityMaxDays() + " days per query");
        }
        List<TimeRange> slots = d.isAcceptingAppointments() ? freeSlots(d, from, to, Optional.empty()) : List.of();
        return new AvailabilityResponse(doctorId, d.getTimezone(),
                slots.stream().map(s -> new SlotDto(s.start(), s.end())).toList());
    }

    /**
     * Backend re-validation at booking time: is [startAt, ...) a real, free slot right now?
     * Returns the slot (with its configured end) or empty. The DB exclusion constraint is still
     * the final guard against races; this check gives users a clear error for invalid times.
     *
     * @param ignoreAppointmentId appointment to ignore (used when rescheduling it)
     */
    @Transactional(readOnly = true)
    public Optional<TimeRange> findFreeSlotStartingAt(DoctorProfile d, Instant startAt, Optional<Long> ignoreAppointmentId) {
        LocalDate date = startAt.atZone(d.zoneId()).toLocalDate();
        return freeSlots(d, date, date, ignoreAppointmentId).stream()
                .filter(s -> s.start().equals(startAt))
                .findFirst();
    }

    private List<TimeRange> freeSlots(DoctorProfile d, LocalDate from, LocalDate to, Optional<Long> ignoreAppointmentId) {
        ZoneId zone = d.zoneId();
        // Widen by one day each side so ranges crossing midnight/UTC boundaries are included.
        Instant windowStart = from.minusDays(1).atStartOfDay(zone).toInstant();
        Instant windowEnd = to.plusDays(2).atStartOfDay(zone).toInstant();

        List<TimeRange> blocked = new ArrayList<>();
        exceptions.findOverlapping(d.getUserId(), windowStart, windowEnd)
                .forEach(e -> blocked.add(new TimeRange(e.getStartAt(), e.getEndAt())));
        appointments.findActiveOverlapping(d.getUserId(), windowStart, windowEnd).stream()
                .filter(a -> ignoreAppointmentId.map(id -> !id.equals(a.getId())).orElse(true))
                .forEach(a -> blocked.add(new TimeRange(a.getStartAt(), a.getEndAt())));

        List<SlotGenerator.Rule> rules = schedules.findByDoctorIdOrderByWeekdayAscStartTimeAsc(d.getUserId()).stream()
                .map(s -> new SlotGenerator.Rule(s.getWeekday(), s.getStartTime(), s.getEndTime(), s.getSlotDurationMinutes()))
                .toList();
        return SlotGenerator.generate(from, to, zone, rules, blocked, clock.instant());
    }
}
