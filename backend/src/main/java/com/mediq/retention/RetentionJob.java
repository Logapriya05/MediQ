package com.mediq.retention;

import com.mediq.audit.AuditService;
import com.mediq.common.MediqProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

/**
 * Deletes personal data that is no longer needed. The rules and reasons are in docs/data-retention.md; keep both in step.
 * Appointments and payments stay as records of what was booked and paid, but lose their free text.
 * Runs once a day and shortly after each start, all in one transaction.
 */
@Component
@ConditionalOnProperty(name = "mediq.retention.enabled", havingValue = "true")
public class RetentionJob {
    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final MediqProperties.Retention rules;
    private final Clock clock;

    public RetentionJob(JdbcTemplate jdbc, AuditService audit, MediqProperties props, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.rules = props.retention();
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${mediq.retention.sweep-ms}", initialDelay = 120_000)
    @Transactional
    public void apply() {
        int notes = jdbc.update("""
                UPDATE appointments SET reason = NULL, cancellation_reason = NULL
                WHERE end_at < ? AND (reason IS NOT NULL OR cancellation_reason IS NOT NULL)
                """, before(rules.healthNotesDays()));
        int messages = jdbc.update("DELETE FROM notifications WHERE created_at < ?", before(rules.messagesDays()))
                + jdbc.update("DELETE FROM notification_deliveries WHERE status <> 'PENDING' AND created_at < ?", before(rules.messagesDays()))
                + jdbc.update("DELETE FROM email_messages WHERE status <> 'PENDING' AND created_at < ?", before(rules.messagesDays()))
                + jdbc.update("DELETE FROM payment_webhook_events WHERE received_at < ?", before(rules.messagesDays()));
        int auditRows = jdbc.update("DELETE FROM audit_events WHERE created_at < ?", before(rules.auditDays()));
        int patients = eraseDisabledPatients();

        if (notes + messages + auditRows + patients > 0) {
            String summary = "notes=" + notes + ",messages=" + messages + ",audit=" + auditRows + ",patients=" + patients;
            audit.record(null, "RETENTION_APPLIED", "SYSTEM", null, summary);
            log.info("Retention: {}", summary);
        }
    }

    /** The row stays, because appointments and payments refer to it, but nothing in it identifies the person any more. */
    private int eraseDisabledPatients() {
        List<Long> ids = jdbc.queryForList("""
                UPDATE users u SET email = 'erased-' || u.id || '@erased.invalid', full_name = 'Deleted patient',
                                   password_hash = '', erased_at = ?
                WHERE u.role = 'PATIENT' AND u.status = 'DISABLED' AND u.erased_at IS NULL AND u.disabled_at < ?
                  AND NOT EXISTS (SELECT 1 FROM appointments a
                                  WHERE a.patient_id = u.id AND a.status IN ('PENDING_PAYMENT', 'CONFIRMED') AND a.end_at > ?)
                RETURNING u.id
                """, Long.class, now(), before(rules.disabledPatientsDays()), now());
        for (Long id : ids) {
            jdbc.update("DELETE FROM patient_profiles WHERE user_id = ?", id);
            jdbc.update("DELETE FROM notifications WHERE user_id = ?", id);
            jdbc.update("DELETE FROM notification_deliveries WHERE user_id = ?", id);
            jdbc.update("DELETE FROM email_messages WHERE user_id = ?", id);
            jdbc.update("UPDATE appointments SET reason = NULL, cancellation_reason = NULL WHERE patient_id = ?", id);
        }
        return ids.size();
    }

    private Timestamp now() { return Timestamp.from(clock.instant()); }
    private Timestamp before(int days) { return Timestamp.from(clock.instant().minus(Duration.ofDays(days))); }
}
