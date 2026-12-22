package com.mediq.appointment;

import com.mediq.payment.PaymentStatus;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;

public final class AppointmentDtos {
    private AppointmentDtos() {}

    public record BookAppointmentRequest(
            @NotNull Long doctorId,
            @NotNull @Future Instant startAt,
            @Size(max = 500) String reason) {}

    /** replayed: this request was already carried out, and the appointment is the one it created. */
    public record BookingResult(AppointmentDto appointment, boolean replayed) {}

    public record CancelRequest(@Size(max = 300) String reason) {}

    public record RescheduleRequest(@NotNull @Future Instant newStartAt) {}

    /**
     * reason is free-text health information: it is included only for the patient and the
     * treating doctor (see AppointmentService.toDto), never for admins.
     */
    public record AppointmentDto(Long id, Long doctorId, String doctorName, String doctorSpecialty, String doctorImageUrl,
                                 String doctorTimezone, Long patientId, String patientName,
                                 Instant startAt, Instant endAt, AppointmentStatus status, String reason,
                                 BigDecimal fee, String currency, Instant expiresAt, PaymentStatus paymentStatus,
                                 int rescheduleCount, Instant cancelledAt, String cancellationReason, Instant createdAt) {}
}
