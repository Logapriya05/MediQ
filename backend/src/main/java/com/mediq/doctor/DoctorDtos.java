package com.mediq.doctor;

import jakarta.validation.constraints.*;

import org.springframework.data.domain.Sort;

import java.math.BigDecimal;

public final class DoctorDtos {
    private DoctorDtos() {}

    /** The only orders a client can ask for, so no text from the request reaches the query. The id makes paging stable. */
    public enum DoctorSort {
        NAME(Sort.by("user.fullName")), FEE(Sort.by("consultationFee")), EXPERIENCE(Sort.by("experienceYears").descending());

        private final Sort order;

        DoctorSort(Sort order) { this.order = order.and(Sort.by("userId")); }

        public Sort order() { return order; }
    }

    public record SpecialtyDto(Long id, String name) {
        public static SpecialtyDto from(Specialty s) { return new SpecialtyDto(s.getId(), s.getName()); }
    }

    /** Public view: no email, no license number. */
    public record DoctorSummary(Long id, String name, String specialty, String degree, int experienceYears,
                                BigDecimal consultationFee, String currency, String imageUrl,
                                boolean acceptingAppointments) {
        public static DoctorSummary from(DoctorProfile d) {
            return new DoctorSummary(d.getUserId(), d.getUser().getFullName(), d.getSpecialty().getName(),
                    d.getDegree(), d.getExperienceYears(), d.getConsultationFee(), d.getCurrency(),
                    d.getImageUrl(), d.isAcceptingAppointments());
        }
    }

    public record DoctorDetail(Long id, String name, String specialty, Long specialtyId, String degree,
                               int experienceYears, String about, BigDecimal consultationFee, String currency,
                               String imageUrl, String addressLine1, String addressLine2, String timezone,
                               boolean acceptingAppointments) {
        public static DoctorDetail from(DoctorProfile d) {
            return new DoctorDetail(d.getUserId(), d.getUser().getFullName(), d.getSpecialty().getName(),
                    d.getSpecialty().getId(), d.getDegree(), d.getExperienceYears(), d.getAbout(),
                    d.getConsultationFee(), d.getCurrency(), d.getImageUrl(), d.getAddressLine1(),
                    d.getAddressLine2(), d.getTimezone(), d.isAcceptingAppointments());
        }
    }

    /** Admin view adds approval data and contact email. */
    public record DoctorAdminView(Long id, String name, String email, String specialty, String degree,
                                  int experienceYears, String licenseReference, BigDecimal consultationFee,
                                  ApprovalStatus approvalStatus, boolean acceptingAppointments, String imageUrl) {
        public static DoctorAdminView from(DoctorProfile d) {
            return new DoctorAdminView(d.getUserId(), d.getUser().getFullName(), d.getUser().getEmail(),
                    d.getSpecialty().getName(), d.getDegree(), d.getExperienceYears(), d.getLicenseReference(),
                    d.getConsultationFee(), d.getApprovalStatus(), d.isAcceptingAppointments(), d.getImageUrl());
        }
    }

    public record UpdateDoctorProfileRequest(
            @Size(max = 2000) String about,
            @DecimalMin(value = "1.00") @DecimalMax(value = "100000.00") @Digits(integer = 8, fraction = 2) BigDecimal consultationFee,
            @Size(max = 200) String addressLine1,
            @Size(max = 200) String addressLine2,
            Boolean acceptingAppointments) {}
}
