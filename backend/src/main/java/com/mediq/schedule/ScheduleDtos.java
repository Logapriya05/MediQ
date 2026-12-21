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

    public record WeeklyScheduleResponse(String timezone, List<ScheduleRuleDto> rules) {}

    public record CreateExceptionRequest(
            @NotNull Instant startAt,
            @NotNull Instant endAt,
            @NotNull ScheduleException.Type type,
            @Size(max = 200) String reason) {}

    public record ExceptionDto(Long id, Instant startAt, Instant endAt, ScheduleException.Type type, String reason) {
        static ExceptionDto from(ScheduleException e) {
            return new ExceptionDto(e.getId(), e.getStartAt(), e.getEndAt(), e.getType(), e.getReason());
        }
    }

    public record SlotDto(Instant startAt, Instant endAt) {}

    public record AvailabilityResponse(Long doctorId, String timezone, List<SlotDto> slots) {}
}
