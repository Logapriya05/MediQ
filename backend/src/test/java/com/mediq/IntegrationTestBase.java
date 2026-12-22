package com.mediq;

import com.mediq.auth.*;
import com.mediq.doctor.ApprovalStatus;
import com.mediq.doctor.DoctorProfile;
import com.mediq.doctor.DoctorProfileRepository;
import com.mediq.doctor.SpecialtyRepository;
import com.mediq.schedule.DoctorSchedule;
import com.mediq.schedule.DoctorScheduleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.*;

/**
 * Integration tests run against a real PostgreSQL (the exclusion constraint and row locks are
 * PostgreSQL features, so an in-memory DB would prove nothing).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTestBase {
    /**
     * One throwaway PostgreSQL for the whole test run; Testcontainers removes it afterwards.
     * Set MEDIQ_TEST_DB_URL to use an existing EMPTY database instead: these tests truncate every table.
     */
    private static final PostgreSQLContainer<?> POSTGRES = System.getenv("MEDIQ_TEST_DB_URL") == null
            ? new PostgreSQLContainer<>("postgres:16-alpine") : null;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        if (POSTGRES != null) {
            POSTGRES.start(); // does nothing when already running
            registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.datasource.username", POSTGRES::getUsername);
            registry.add("spring.datasource.password", POSTGRES::getPassword);
        } else {
            registry.add("spring.datasource.url", () -> System.getenv("MEDIQ_TEST_DB_URL"));
            registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("MEDIQ_DB_USER", "mediq"));
            registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("MEDIQ_DB_PASSWORD", "mediq"));
        }
    }

    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected UserRepository users;
    @Autowired protected PatientProfileRepository patients;
    @Autowired protected DoctorProfileRepository doctors;
    @Autowired protected SpecialtyRepository specialties;
    @Autowired protected DoctorScheduleRepository schedules;
    @Autowired protected PasswordEncoder encoder;
    @Autowired protected JwtService jwtService;
    @Autowired protected org.springframework.transaction.support.TransactionTemplate tx;

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("""
                TRUNCATE payment_webhook_events, payments, appointments, schedule_exceptions, doctor_schedules,
                         notifications, audit_events, doctor_profiles, patient_profiles, users RESTART IDENTITY CASCADE
                """);
        jdbc.execute("DELETE FROM booking_policy");
        jdbc.execute("DELETE FROM specialties WHERE id > 6"); // keeps the six from V2
    }

    protected User patient(String email) {
        User u = users.save(new User(email, encoder.encode("Password1!"), "Patient " + email, Role.PATIENT));
        patients.save(new PatientProfile(u.getId()));
        return u;
    }

    protected User admin() {
        return users.save(new User("admin@test", encoder.encode("Password1!"), "Admin", Role.ADMIN));
    }

    /** Approved doctor in UTC, working every day 08:00-20:00 in 30-minute slots, fee 500 INR. */
    protected User doctor(String email) {
        return doctor(email, ApprovalStatus.APPROVED);
    }

    protected User doctor(String email, ApprovalStatus status) {
        User u = users.save(new User(email, encoder.encode("Password1!"), "Dr " + email, Role.DOCTOR));
        tx.executeWithoutResult(s -> createDoctorProfile(users.getReferenceById(u.getId()), status));
        for (int d = 1; d <= 7; d++) {
            schedules.save(new DoctorSchedule(u.getId(), d, LocalTime.of(8, 0), LocalTime.of(20, 0), 30));
        }
        return u;
    }

    private void createDoctorProfile(User u, ApprovalStatus status) {
        DoctorProfile p = new DoctorProfile(u, specialties.findAll().get(0), "MBBS", 5, "About",
                new BigDecimal("500.00"), "LIC-" + u.getId(), "UTC");
        p.setApprovalStatus(status);
        doctors.save(p);
    }

    /** Tomorrow at the given UTC time: always in the future and outside the cancellation cut-off. */
    protected static Instant tomorrowAt(int hour, int minute) {
        return LocalDate.now(ZoneOffset.UTC).plusDays(1).atTime(hour, minute).toInstant(ZoneOffset.UTC);
    }

    protected String bearer(User u) {
        return "Bearer " + jwtService.issue(u);
    }

    protected static CurrentUser as(User u) {
        return new CurrentUser(u.getId(), u.getRole());
    }
}
