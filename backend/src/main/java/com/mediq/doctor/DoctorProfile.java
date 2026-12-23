package com.mediq.doctor;

import com.mediq.auth.User;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.ZoneId;

@Entity
@Table(name = "doctor_profiles")
public class DoctorProfile {
    @Id
    @Column(name = "user_id")
    private Long userId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "specialty_id")
    private Specialty specialty;

    @Column(nullable = false)
    private String degree;

    @Column(name = "experience_years", nullable = false)
    private int experienceYears;

    @Column(nullable = false)
    private String about;

    @Column(name = "consultation_fee", nullable = false)
    private BigDecimal consultationFee;

    @Column(nullable = false)
    private String currency = "INR";

    @Column(name = "image_url")
    private String imageUrl;

    @Column(name = "address_line1")
    private String addressLine1;

    @Column(name = "address_line2")
    private String addressLine2;

    @Column(name = "license_reference", nullable = false)
    private String licenseReference;

    @Column(nullable = false)
    private String timezone = "Asia/Kolkata";

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false)
    private ApprovalStatus approvalStatus = ApprovalStatus.PENDING;

    @Column(name = "accepting_appointments", nullable = false)
    private boolean acceptingAppointments = true;

    protected DoctorProfile() {}

    public DoctorProfile(User user, Specialty specialty, String degree, int experienceYears, String about,
                         BigDecimal consultationFee, String licenseReference, String timezone) {
        this.user = user;
        this.specialty = specialty;
        this.degree = degree;
        this.experienceYears = experienceYears;
        this.about = about;
        this.consultationFee = consultationFee;
        this.licenseReference = licenseReference;
        this.timezone = timezone;
    }

    public boolean isApproved() { return approvalStatus == ApprovalStatus.APPROVED; }

    /** Patients can see this doctor: approved by an admin AND the account is not disabled. */
    public boolean isListed() {
        return isApproved() && user.isActive();
    }

    /** Bookable = listed AND currently accepting appointments. */
    public boolean isBookable() { return isListed() && acceptingAppointments; }

    public ZoneId zoneId() { return ZoneId.of(timezone); }

    public Long getUserId() { return userId; }
    public User getUser() { return user; }
    public Specialty getSpecialty() { return specialty; }
    public String getDegree() { return degree; }
    public int getExperienceYears() { return experienceYears; }
    public String getAbout() { return about; }
    public void setAbout(String about) { this.about = about; }
    public BigDecimal getConsultationFee() { return consultationFee; }
    public void setConsultationFee(BigDecimal consultationFee) { this.consultationFee = consultationFee; }
    public String getCurrency() { return currency; }
    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
    public String getAddressLine1() { return addressLine1; }
    public void setAddressLine1(String addressLine1) { this.addressLine1 = addressLine1; }
    public String getAddressLine2() { return addressLine2; }
    public void setAddressLine2(String addressLine2) { this.addressLine2 = addressLine2; }
    public String getLicenseReference() { return licenseReference; }
    public String getTimezone() { return timezone; }
    public ApprovalStatus getApprovalStatus() { return approvalStatus; }
    public void setApprovalStatus(ApprovalStatus approvalStatus) { this.approvalStatus = approvalStatus; }
    public boolean isAcceptingAppointments() { return acceptingAppointments; }
    public void setAcceptingAppointments(boolean acceptingAppointments) { this.acceptingAppointments = acceptingAppointments; }
}
