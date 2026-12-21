package com.mediq.seed;

import com.mediq.auth.*;
import com.mediq.common.MediqProperties;
import com.mediq.doctor.ApprovalStatus;
import com.mediq.doctor.DoctorProfile;
import com.mediq.doctor.DoctorProfileRepository;
import com.mediq.doctor.SpecialtyRepository;
import com.mediq.schedule.DoctorSchedule;
import com.mediq.schedule.DoctorScheduleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalTime;

/**
 * Synthetic demo data, only when MEDIQ_SEED_DEMO_DATA=true. Idempotent (skips if the admin exists).
 * All people are fictional; the shared demo password comes from MEDIQ_DEMO_PASSWORD.
 */
@Component
@ConditionalOnProperty(name = "mediq.seed.enabled", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final UserRepository users;
    private final PatientProfileRepository patients;
    private final DoctorProfileRepository doctors;
    private final SpecialtyRepository specialties;
    private final DoctorScheduleRepository schedules;
    private final PasswordEncoder encoder;
    private final MediqProperties props;

    public DemoDataSeeder(UserRepository users, PatientProfileRepository patients, DoctorProfileRepository doctors,
                          SpecialtyRepository specialties, DoctorScheduleRepository schedules,
                          PasswordEncoder encoder, MediqProperties props) {
        this.users = users;
        this.patients = patients;
        this.doctors = doctors;
        this.specialties = specialties;
        this.schedules = schedules;
        this.encoder = encoder;
        this.props = props;
    }

    private record DemoDoctor(String name, String specialty, String degree, int years, int fee, String image) {}

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (users.existsByEmailIgnoreCase("admin@mediq.demo")) return;
        String hash = encoder.encode(props.seed().demoPassword());

        users.save(new User("admin@mediq.demo", hash, "MediQ Admin", Role.ADMIN));
        for (String[] p : new String[][]{{"asha@mediq.demo", "Asha Raman"}, {"vikram@mediq.demo", "Vikram Iyer"}}) {
            User u = users.save(new User(p[0], hash, p[1], Role.PATIENT));
            patients.save(new PatientProfile(u.getId()));
        }

        DemoDoctor[] demo = {
                new DemoDoctor("Dr. Meera Nair", "General physician", "MBBS", 8, 500, "/doctors/doc1.png"),
                new DemoDoctor("Dr. Arjun Menon", "Gynecologist", "MBBS, MS", 6, 700, "/doctors/doc2.png"),
                new DemoDoctor("Dr. Kavya Reddy", "Dermatologist", "MBBS, MD", 4, 600, "/doctors/doc3.png"),
                new DemoDoctor("Dr. Rahul Sharma", "Pediatrician", "MBBS, DCH", 10, 550, "/doctors/doc4.png"),
                new DemoDoctor("Dr. Priya Das", "Neurologist", "MBBS, DM", 12, 900, "/doctors/doc5.png"),
                new DemoDoctor("Dr. Sanjay Kumar", "Gastroenterologist", "MBBS, DM", 9, 800, "/doctors/doc6.png"),
        };
        int i = 0;
        for (DemoDoctor d : demo) {
            i++;
            String email = "doctor" + i + "@mediq.demo";
            User u = users.save(new User(email, hash, d.name(), Role.DOCTOR));
            DoctorProfile p = new DoctorProfile(u, specialties.findByNameIgnoreCase(d.specialty()).orElseThrow(),
                    d.degree(), d.years(),
                    d.name() + " focuses on preventive care, early diagnosis and clear treatment plans.",
                    BigDecimal.valueOf(d.fee()), "DEMO-LIC-" + (1000 + i), "Asia/Kolkata");
            p.setImageUrl(d.image());
            p.setAddressLine1("MediQ Clinic, Floor " + i);
            p.setAddressLine2("Anna Salai, Chennai");
            p.setApprovalStatus(ApprovalStatus.APPROVED);
            doctors.save(p);
            for (int weekday = 1; weekday <= 6; weekday++) {
                schedules.save(new DoctorSchedule(u.getId(), weekday, LocalTime.of(10, 0), LocalTime.of(13, 0), 30));
                schedules.save(new DoctorSchedule(u.getId(), weekday, LocalTime.of(16, 0), LocalTime.of(19, 0), 30));
            }
        }
        // One doctor waiting for approval, to demo the admin workflow.
        User pending = users.save(new User("newdoctor@mediq.demo", hash, "Dr. Nisha Paul", Role.DOCTOR));
        DoctorProfile np = new DoctorProfile(pending, specialties.findByNameIgnoreCase("Dermatologist").orElseThrow(),
                "MBBS, MD", 3, "Recently joined dermatologist.", BigDecimal.valueOf(650), "DEMO-LIC-2001", "Asia/Kolkata");
        np.setImageUrl("/doctors/doc7.png");
        doctors.save(np);
        log.info("Demo data seeded (synthetic users, *@mediq.demo)");
    }
}
