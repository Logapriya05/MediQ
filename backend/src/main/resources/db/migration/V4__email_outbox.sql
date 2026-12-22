-- Email outbox: rows are written in the same transaction as the appointment change, then sent by a background worker.
-- Reminders are ordinary rows whose send_after lies in the future.
CREATE TABLE email_messages (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    appointment_id  BIGINT       NOT NULL REFERENCES appointments (id) ON DELETE CASCADE,
    type            VARCHAR(40)  NOT NULL CHECK (type IN
        ('APPOINTMENT_CONFIRMED', 'APPOINTMENT_RESCHEDULED', 'APPOINTMENT_CANCELLED', 'APPOINTMENT_REMINDER')),
    status          VARCHAR(20)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'SENT', 'SKIPPED', 'FAILED')),
    send_after      TIMESTAMPTZ  NOT NULL,
    next_attempt_at TIMESTAMPTZ  NOT NULL,  -- send_after at first; later pushed back by claims and retries
    attempts        INT          NOT NULL DEFAULT 0,
    last_error      VARCHAR(300),
    sent_at         TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_email_messages_due ON email_messages (next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX ix_email_messages_appointment ON email_messages (appointment_id);

-- Appointments confirmed before this feature existed get the default reminders (24 h and 2 h before) too.
INSERT INTO email_messages (user_id, appointment_id, type, send_after, next_attempt_at)
SELECT a.patient_id, a.id, 'APPOINTMENT_REMINDER', a.start_at - h.lead, a.start_at - h.lead
FROM appointments a
CROSS JOIN (VALUES (INTERVAL '24 hours'), (INTERVAL '2 hours')) AS h (lead)
WHERE a.status = 'CONFIRMED' AND a.start_at - h.lead > now();
