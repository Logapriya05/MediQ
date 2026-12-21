package com.mediq.schedule;

import com.mediq.auth.CurrentUser;
import com.mediq.schedule.ScheduleDtos.*;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class ScheduleController {
    private final ScheduleService service;

    public ScheduleController(ScheduleService service) { this.service = service; }

    @GetMapping("/doctors/{doctorId}/availability")
    public AvailabilityResponse availability(@PathVariable Long doctorId,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.availability(doctorId, from, to);
    }

    @GetMapping("/doctor/schedule")
    public WeeklyScheduleResponse mySchedule(Authentication auth) {
        return service.weeklySchedule(CurrentUser.from(auth).id());
    }

    @PutMapping("/doctor/schedule")
    public WeeklyScheduleResponse replaceSchedule(@Valid @RequestBody WeeklyScheduleRequest req, Authentication auth) {
        return service.replaceWeeklySchedule(CurrentUser.from(auth).id(), req);
    }

    @GetMapping("/doctor/schedule-exceptions")
    public List<ExceptionDto> myExceptions(Authentication auth) {
        return service.upcomingExceptions(CurrentUser.from(auth).id());
    }

    @PostMapping("/doctor/schedule-exceptions")
    @ResponseStatus(HttpStatus.CREATED)
    public ExceptionDto addException(@Valid @RequestBody CreateExceptionRequest req, Authentication auth) {
        return service.addException(CurrentUser.from(auth).id(), req);
    }

    @DeleteMapping("/doctor/schedule-exceptions/{id}")
    public ResponseEntity<Void> deleteException(@PathVariable Long id, Authentication auth) {
        service.deleteException(CurrentUser.from(auth).id(), id);
        return ResponseEntity.noContent().build();
    }
}
