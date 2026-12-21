package com.mediq.auth;

import com.mediq.audit.AuditService;
import com.mediq.auth.AuthDtos.*;
import com.mediq.common.ApiException;
import com.mediq.common.RateLimiter;
import com.mediq.doctor.DoctorProfile;
import com.mediq.doctor.DoctorProfileRepository;
import com.mediq.doctor.SpecialtyRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.ZoneId;

import java.time.Duration;
import java.util.Locale;

@Service
public class AuthService {
    private final UserRepository users;
    private final PatientProfileRepository patients;
    private final DoctorProfileRepository doctors;
    private final SpecialtyRepository specialties;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private static final int MAX_FAILED_LOGINS = 10;
    private static final Duration FAILED_LOGIN_WINDOW = Duration.ofMinutes(15);

    private final AuditService audit;
    private final RateLimiter limiter;

    public AuthService(UserRepository users, PatientProfileRepository patients, DoctorProfileRepository doctors,
                       SpecialtyRepository specialties, PasswordEncoder passwordEncoder, JwtService jwtService,
                       AuditService audit, RateLimiter limiter) {
        this.limiter = limiter;
        this.users = users;
        this.patients = patients;
        this.doctors = doctors;
        this.specialties = specialties;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.audit = audit;
    }

    @Transactional
    public TokenResponse registerPatient(RegisterPatientRequest req) {
        User user = createUser(req.email(), req.password(), req.fullName(), Role.PATIENT);
        patients.save(new PatientProfile(user.getId()));
        audit.record(user.getId(), "USER_REGISTERED", "USER", user.getId(), "role=PATIENT");
        return token(user);
    }

    /** Doctors self-register but stay PENDING (invisible and unbookable) until an admin approves. */
    @Transactional
    public TokenResponse registerDoctor(RegisterDoctorRequest req) {
        var specialty = specialties.findById(req.specialtyId())
                .orElseThrow(() -> ApiException.badRequest("UNKNOWN_SPECIALTY", "Specialty does not exist"));
        String zone = req.timezone() == null || req.timezone().isBlank() ? "Asia/Kolkata" : req.timezone();
        try {
            ZoneId.of(zone);
        } catch (DateTimeException e) {
            throw ApiException.badRequest("INVALID_TIMEZONE", "Unknown time zone: " + zone);
        }
        User user = createUser(req.email(), req.password(), req.fullName(), Role.DOCTOR);
        DoctorProfile profile = new DoctorProfile(user, specialty, req.degree().trim(), req.experienceYears(),
                req.about().trim(), req.consultationFee(), req.licenseReference().trim(), zone);
        profile.setAddressLine1(req.addressLine1());
        profile.setAddressLine2(req.addressLine2());
        doctors.save(profile);
        audit.record(user.getId(), "USER_REGISTERED", "USER", user.getId(), "role=DOCTOR");
        return token(user);
    }

    @Transactional(readOnly = true)
    public TokenResponse login(LoginRequest req) {
        // Wrong passwords are also counted per account, so guessing from many IPs is stopped too.
        String failures = "login-failed|" + req.email().trim().toLowerCase(Locale.ROOT);
        limiter.check(failures, MAX_FAILED_LOGINS);
        // Same error for unknown email and wrong password: do not reveal which accounts exist.
        User user = users.findByEmailIgnoreCase(req.email().trim())
                .filter(u -> passwordEncoder.matches(req.password(), u.getPasswordHash()))
                .orElseThrow(() -> {
                    limiter.record(failures, FAILED_LOGIN_WINDOW);
                    return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password");
                });
        limiter.reset(failures);
        if (user.getStatus() != User.Status.ACTIVE) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "This account is disabled");
        }
        return token(user);
    }

    @Transactional(readOnly = true)
    public MeResponse me(Long userId) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
        return toMe(user);
    }

    @Transactional
    public MeResponse updateMe(Long userId, UpdateMeRequest req) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
        if (req.fullName() != null) user.setFullName(req.fullName());
        if (user.getRole() == Role.PATIENT) {
            PatientProfile p = patients.findById(userId).orElseGet(() -> patients.save(new PatientProfile(userId)));
            if (req.phone() != null) p.setPhone(req.phone());
            if (req.gender() != null) p.setGender(req.gender());
            if (req.dateOfBirth() != null) p.setDateOfBirth(req.dateOfBirth());
            if (req.addressLine1() != null) p.setAddressLine1(req.addressLine1());
            if (req.addressLine2() != null) p.setAddressLine2(req.addressLine2());
        }
        return toMe(user);
    }

    private User createUser(String email, String rawPassword, String fullName, Role role) {
        if (users.existsByEmailIgnoreCase(email.trim())) {
            throw ApiException.conflict("EMAIL_TAKEN", "An account with this email already exists");
        }
        return users.save(new User(email, passwordEncoder.encode(rawPassword), fullName, role));
    }

    private TokenResponse token(User user) {
        return new TokenResponse(jwtService.issue(user), "Bearer", jwtService.ttlSeconds(), toMe(user));
    }

    private MeResponse toMe(User user) {
        PatientProfile p = user.getRole() == Role.PATIENT ? patients.findById(user.getId()).orElse(null) : null;
        String approval = user.getRole() == Role.DOCTOR
                ? doctors.findById(user.getId()).map(d -> d.getApprovalStatus().name()).orElse(null) : null;
        return new MeResponse(user.getId(), user.getEmail(), user.getFullName(), user.getRole(),
                p == null ? null : p.getPhone(), p == null ? null : p.getGender(),
                p == null ? null : p.getDateOfBirth(), p == null ? null : p.getAddressLine1(),
                p == null ? null : p.getAddressLine2(), approval);
    }
}
