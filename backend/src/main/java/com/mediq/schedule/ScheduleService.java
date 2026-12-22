package com.mediq.schedule;

import com.mediq.appointment.AppointmentRepository;
import com.mediq.audit.AuditService;
import com.mediq.common.ApiException;
import com.mediq.common.MediqProperties;
import com.mediq.doctor.DoctorProfile;
import com.mediq.doctor.DoctorProfileRepository;
import com.mediq.schedule.ScheduleDtos.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ScheduleService {
    private static final Duration FAR_AHEAD = Duration.ofDays(3650);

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
                schedules.findByDoctorIdOrderByWeekdayAscStartTimeAsc(doctorId).stream().map(ScheduleRuleDto::from).toList(),
                appointmentsOutsideHours(d));
    }

    private long appointmentsOutsideHours(DoctorProfile d) {
        List<SlotGenerator.Rule> rules = schedules.findByDoctorIdOrderByWeekdayAscStartTimeAsc(d.getUserId()).stream().map(ScheduleService::rule).toList();
        Instant now = clock.instant();
        return appointments.findActiveOverlapping(d.getUserId(), now, now.plus(FAR_AHEAD)).stream()
                .filter(a -> rules.stream().noneMatch(r -> SlotGenerator.covers(r, a.getStartAt().atZone(d.zoneId()), a.getEndAt().atZone(d.zoneId()))))
                .count();
    }

    /**
     * Replaces the caller's own weekly schedule. The doctor id always comes from the token,
     * so a doctor cannot edit someone else's schedule. Existing appointments stay; the answer says how many no longer fit.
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
        appointments.lockDoctorCalendar(doctorId); // a booking in progress finishes first, so the count below includes it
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
        appointments.lockDoctorCalendar(doctorId); // no booking can slip into the leave while it is being saved
        ScheduleException e = exceptions.save(new ScheduleException(doctorId, req.startAt(), req.endAt(), req.type(),
                req.reason(), clock.instant()));
        audit.record(doctorId, "SCHEDULE_EXCEPTION_ADDED", "SCHEDULE_EXCEPTION", e.getId(), "type=" + req.type());
        return dto(e);
    }

    @Transactional(readOnly = true)
    public List<ExceptionDto> upcomingExceptions(Long doctorId) {
        return exceptions.findByDoctorIdAndEndAtAfterOrderByStartAt(doctorId, clock.instant())
                .stream().map(this::dto).toList();
    }

    private ExceptionDto dto(ScheduleException e) {
        return ExceptionDto.from(e, appointments.findActiveOverlapping(e.getDoctorId(), e.getStartAt(), e.getEndAt()).size());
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
                .filter(DoctorProfile::isListed)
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

    /** The given doctors who still have a free slot on this date (in each doctor's own time zone). Three queries, however many doctors. */
    @Transactional(readOnly = true)
    public Set<Long> withFreeSlotOn(LocalDate date, Collection<DoctorProfile> candidates) {
        List<Long> ids = candidates.stream().map(DoctorProfile::getUserId).toList();
        if (ids.isEmpty()) return Set.of();
        // Wide enough for the local day in every time zone.
        Instant from = date.minusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant to = date.plusDays(3).atStartOfDay(ZoneOffset.UTC).toInstant();
        Map<Long, List<SlotGenerator.Rule>> rules = schedules.findByDoctorIdInOrderByStartTimeAsc(ids).stream()
                .collect(Collectors.groupingBy(DoctorSchedule::getDoctorId, Collectors.mapping(ScheduleService::rule, Collectors.toList())));
        Map<Long, List<TimeRange>> blocked = new HashMap<>();
        exceptions.findOverlapping(ids, from, to)
                .forEach(e -> blocked.computeIfAbsent(e.getDoctorId(), k -> new ArrayList<>()).add(new TimeRange(e.getStartAt(), e.getEndAt())));
        appointments.findActiveOverlapping(ids, from, to)
                .forEach(a -> blocked.computeIfAbsent(a.getDoctor().getUserId(), k -> new ArrayList<>()).add(new TimeRange(a.getStartAt(), a.getEndAt())));
        Instant now = clock.instant();
        return candidates.stream()
                .filter(d -> !SlotGenerator.generate(date, date, d.zoneId(), rules.getOrDefault(d.getUserId(), List.of()),
                        blocked.getOrDefault(d.getUserId(), List.of()), now).isEmpty())
                .map(DoctorProfile::getUserId).collect(Collectors.toSet());
    }

    private static SlotGenerator.Rule rule(DoctorSchedule s) {
        return new SlotGenerator.Rule(s.getWeekday(), s.getStartTime(), s.getEndTime(), s.getSlotDurationMinutes());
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
                .map(ScheduleService::rule)
                .toList();
        return SlotGenerator.generate(from, to, zone, rules, blocked, clock.instant());
    }
}
