package com.mediq.auth;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class AuthDtos {
    private AuthDtos() {}

    public record RegisterPatientRequest(
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 72, message = "must be 8-72 characters") String password) {}

    public record RegisterDoctorRequest(
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 72, message = "must be 8-72 characters") String password,
            @NotNull Long specialtyId,
            @NotBlank @Size(max = 80) String degree,
            @NotNull @Min(0) @Max(70) Integer experienceYears,
            @NotBlank @Size(max = 2000) String about,
            @NotNull @DecimalMin("1.00") @DecimalMax("100000.00") @Digits(integer = 8, fraction = 2) BigDecimal consultationFee,
            @NotBlank @Size(max = 60) String licenseReference,
            @Size(max = 200) String addressLine1,
            @Size(max = 200) String addressLine2,
            @Size(max = 60) String timezone) {}

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {}

    public record TokenResponse(String accessToken, String tokenType, long expiresInSeconds, MeResponse user) {}

    public record MeResponse(Long id, String email, String fullName, Role role,
                             String phone, String gender, LocalDate dateOfBirth,
                             String addressLine1, String addressLine2,
                             String doctorApprovalStatus) {}

    public record UpdateMeRequest(
            @Size(min = 1, max = 120) String fullName,
            @Pattern(regexp = "^[0-9+\\- ]{6,20}$", message = "must be a valid phone number") String phone,
            @Pattern(regexp = "^(Male|Female|Other|Not Selected)$") String gender,
            @Past LocalDate dateOfBirth,
            @Size(max = 200) String addressLine1,
            @Size(max = 200) String addressLine2) {}
}
