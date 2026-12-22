package com.mediq.appointment;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Booking rules an admin can change. The limits match the CHECK constraints in V5. */
public record BookingPolicy(
        @NotNull @Min(5) @Max(120) Integer paymentHoldMinutes,
        @NotNull @Min(0) @Max(168) Integer cancellationCutoffHours,
        @NotNull @Min(0) @Max(10) Integer maxReschedules) {}
