package com.mediq;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/** The migrations build the whole schema from nothing, and also upgrade a database that already holds data. */
class MigrationIT extends IntegrationTestBase {
    private static final String NAME = "mediq_migration_check";
    @Autowired Environment env;

    @Test
    void emptyDatabaseIsMigratedStepByStepWithDataInIt() {
        jdbc.execute("DROP DATABASE IF EXISTS " + NAME);
        jdbc.execute("CREATE DATABASE " + NAME);
        try {
            var empty = new DriverManagerDataSource(env.getProperty("spring.datasource.url").replaceFirst("/[^/?]+(\\?|$)", "/" + NAME + "$1"),
                    env.getProperty("spring.datasource.username"), env.getProperty("spring.datasource.password"));
            JdbcTemplate db = new JdbcTemplate(empty);
            assertThat(db.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'", Integer.class)).isZero();

            // Stop at V1, add a confirmed appointment as the first version would have, then upgrade.
            Flyway.configure().dataSource(empty).target("1").load().migrate();
            db.execute("""
                    INSERT INTO specialties (name) VALUES ('Old');
                    INSERT INTO users (email, password_hash, full_name, role) VALUES ('d@test', 'x', 'D', 'DOCTOR'), ('p@test', 'x', 'P', 'PATIENT');
                    INSERT INTO doctor_profiles (user_id, specialty_id, degree, experience_years, about, consultation_fee, license_reference)
                        VALUES (1, 1, 'MBBS', 1, 'x', 500, 'L');
                    INSERT INTO appointments (patient_id, doctor_id, start_at, end_at, status, fee, currency)
                        VALUES (2, 1, now() + interval '2 days', now() + interval '2 days 30 minutes', 'CONFIRMED', 500, 'INR')""");
            Flyway latest = Flyway.configure().dataSource(empty).load();
            latest.migrate();

            assertThat(latest.info().pending()).isEmpty();
            assertThat(Arrays.stream(latest.info().applied())).allMatch(m -> m.getState().isApplied() && !m.getState().isFailed());
            assertThat(latest.validateWithResult().validationSuccessful).isTrue();
            assertThat(db.queryForObject("SELECT count(*) FROM email_messages", Integer.class)).isEqualTo(2); // V4 adds its reminders
            assertThat(db.queryForObject("SELECT count(*) FROM pg_constraint WHERE conname = 'ex_appointments_no_overlap'", Integer.class)).isEqualTo(1);
        } finally {
            jdbc.execute("DROP DATABASE IF EXISTS " + NAME);
        }
    }
}
