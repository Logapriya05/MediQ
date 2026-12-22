package com.mediq.appointment;

import com.mediq.audit.AuditService;
import com.mediq.common.MediqProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The rules in force: what an admin saved, or the configured defaults. Read from the database, so all instances agree. */
@Service
public class BookingPolicyService {
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final BookingPolicy defaults;

    public BookingPolicyService(JdbcTemplate jdbc, AuditService audit, MediqProperties props) {
        this.jdbc = jdbc;
        this.audit = audit;
        var b = props.booking();
        this.defaults = new BookingPolicy(b.paymentHoldMinutes(), b.cancellationCutoffHours(), b.maxReschedules());
    }

    public BookingPolicy current() {
        return jdbc.query("SELECT payment_hold_minutes, cancellation_cutoff_hours, max_reschedules FROM booking_policy",
                (rs, i) -> new BookingPolicy(rs.getInt(1), rs.getInt(2), rs.getInt(3))).stream().findFirst().orElse(defaults);
    }

    /** Applies from now on: slots already held keep the deadline they were given. */
    @Transactional
    public BookingPolicy update(Long adminId, BookingPolicy next) {
        BookingPolicy before = current();
        if (next.equals(before)) return before;
        jdbc.update("""
                INSERT INTO booking_policy (id, payment_hold_minutes, cancellation_cutoff_hours, max_reschedules) VALUES (1, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET payment_hold_minutes = excluded.payment_hold_minutes,
                    cancellation_cutoff_hours = excluded.cancellation_cutoff_hours, max_reschedules = excluded.max_reschedules
                """, next.paymentHoldMinutes(), next.cancellationCutoffHours(), next.maxReschedules());
        audit.record(adminId, "BOOKING_POLICY_UPDATED", "BOOKING_POLICY", null, "from=" + describe(before) + ",to=" + describe(next));
        return next;
    }

    private static String describe(BookingPolicy p) {
        return "hold:" + p.paymentHoldMinutes() + "m/cutoff:" + p.cancellationCutoffHours() + "h/reschedules:" + p.maxReschedules();
    }
}
