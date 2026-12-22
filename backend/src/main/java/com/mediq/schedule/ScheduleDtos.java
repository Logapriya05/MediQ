package com.mediq.schedule;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.time.LocalTime;
import java.util.List;

public final class ScheduleDtos {
    private ScheduleDtos() {}

    public record ScheduleRuleDto(
            @NotNull @Min(1) @Max(7) Integer weekday,
            @NotNull LocalTime startTime,
            @NotNull LocalTime endTime,
            @NotNull @Min(5) @Max(240) Integer slotDurationMinutes) {
        static ScheduleRuleDto from(DoctorSchedule s) {
            return new ScheduleRuleDto(s.getWeekday(), s.getStartTime(), s.getEndTime(), s.getSlotDurationMinutes());
        }
    }

    public record WeeklyScheduleRequest(@NotNull @Size(max = 50) List<@Valid ScheduleRuleDto> rules) {}

    /** appointmentsOutsideHours: booked future appointments that no block covers. They stay booked until someone acts. */
    public record WeeklyScheduleResponse(String timezone, List<ScheduleRuleDto> rules, long appointmentsOutsideHours) {}

    public record CreateExceptionRequest(
            @NotNull Instant startAt,
            @NotNull Instant endAt,
            @NotNull ScheduleException.Type type,
            @Size(max = 200) String reason) {}

    /** bookedAppointments: active appointments inside this time. They stay booked until someone cancels or moves them. */
    public record ExceptionDto(Long id, Instant startAt, Instant endAt, ScheduleException.Type type, String reason, int bookedAppointments) {
        static ExceptionDto from(ScheduleException e, int bookedAppointments) {
            return new ExceptionDto(e.getId(), e.getStartAt(), e.getEndAt(), e.getType(), e.getReason(), bookedAppointments);
        }
    }

    public record SlotDto(Instant startAt, Instant endAt) {}

    public record AvailabilityResponse(Long doctorId, String timezone, List<SlotDto> slots) {}
}
