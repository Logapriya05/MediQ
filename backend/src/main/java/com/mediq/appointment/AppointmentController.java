package com.mediq.appointment;

import com.mediq.common.RateLimited;
import com.mediq.appointment.AppointmentDtos.*;
import com.mediq.auth.CurrentUser;
import com.mediq.common.PageResponse;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1")
public class AppointmentController {
    private final AppointmentService service;

    public AppointmentController(AppointmentService service) { this.service = service; }

    @PostMapping("/appointments")
    @RateLimited(name = "booking", limit = 10, windowSeconds = 60)
    @PreAuthorize("hasRole('PATIENT')")
    @ResponseStatus(HttpStatus.CREATED)
    public AppointmentDto book(@Valid @RequestBody BookAppointmentRequest req, Authentication auth) {
        return service.book(CurrentUser.from(auth), req);
    }

    @GetMapping("/appointments")
    @PreAuthorize("hasRole('PATIENT')")
    public PageResponse<AppointmentDto> mine(@RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size, Authentication auth) {
        return service.listForPatient(CurrentUser.from(auth), page, size);
    }

    @GetMapping("/appointments/{id}")
    public AppointmentDto get(@PathVariable Long id, Authentication auth) {
        return service.get(CurrentUser.from(auth), id);
    }

    @PostMapping("/appointments/{id}/cancel")
    public AppointmentDto cancel(@PathVariable Long id, @Valid @RequestBody(required = false) CancelRequest req,
                                 Authentication auth) {
        return service.cancel(CurrentUser.from(auth), id, req == null ? null : req.reason());
    }

    @PostMapping("/appointments/{id}/reschedule")
    @RateLimited(name = "booking", limit = 10, windowSeconds = 60)
    @PreAuthorize("hasRole('PATIENT')")
    public AppointmentDto reschedule(@PathVariable Long id, @Valid @RequestBody RescheduleRequest req, Authentication auth) {
        return service.reschedule(CurrentUser.from(auth), id, req.newStartAt());
    }

    @GetMapping("/doctor/appointments")
    public PageResponse<AppointmentDto> doctorAppointments(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size,
            Authentication auth) {
        return service.listForDoctor(CurrentUser.from(auth), from, to, page, size);
    }

    @PostMapping("/doctor/appointments/{id}/complete")
    public AppointmentDto complete(@PathVariable Long id, Authentication auth) {
        return service.markOutcome(CurrentUser.from(auth), id, AppointmentStatus.COMPLETED);
    }

    @PostMapping("/doctor/appointments/{id}/no-show")
    public AppointmentDto noShow(@PathVariable Long id, Authentication auth) {
        return service.markOutcome(CurrentUser.from(auth), id, AppointmentStatus.NO_SHOW);
    }
}
