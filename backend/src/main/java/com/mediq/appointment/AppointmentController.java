package com.mediq.appointment;

import com.mediq.common.ApiException;
import com.mediq.common.BusinessMetrics;
import com.mediq.common.RateLimited;
import com.mediq.appointment.AppointmentDtos.*;
import com.mediq.auth.CurrentUser;
import com.mediq.common.PageResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1")
public class AppointmentController {
    private final AppointmentService service;
    private final BusinessMetrics metrics;

    public AppointmentController(AppointmentService service, BusinessMetrics metrics) {
        this.service = service;
        this.metrics = metrics;
    }

    @PostMapping("/appointments")
    @RateLimited(name = "booking", limit = 10, windowSeconds = 60)
    @PreAuthorize("hasRole('PATIENT')")
    @ApiResponse(responseCode = "201", description = "Slot held until payment")
    @ApiResponse(responseCode = "200", description = "Repeat of an earlier request with the same Idempotency-Key: the appointment it created")
    @ApiResponse(responseCode = "409", description = "SLOT_UNAVAILABLE or IDEMPOTENCY_KEY_REUSED", content = @Content)
    public ResponseEntity<AppointmentDto> book(@Valid @RequestBody BookAppointmentRequest req,
                                               @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                               Authentication auth) {
        BookingResult result = metrics.timeBooking("book", () -> service.book(CurrentUser.from(auth), req, checkKey(idempotencyKey)),
                r -> r.replayed() ? "replayed" : "booked");
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(result.appointment());
    }

    private static String checkKey(String key) {
        if (key == null || key.isBlank()) return null;
        if (key.trim().length() > 100) throw ApiException.badRequest("INVALID_IDEMPOTENCY_KEY", "Idempotency-Key may have at most 100 characters");
        return key.trim();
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
        return metrics.timeBooking("reschedule", () -> service.reschedule(CurrentUser.from(auth), id, req.newStartAt()), r -> "moved");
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
