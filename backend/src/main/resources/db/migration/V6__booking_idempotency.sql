-- A booking request can carry an Idempotency-Key. Repeating it (double click, lost answer) returns the first appointment.
ALTER TABLE appointments ADD COLUMN idempotency_key VARCHAR(100);
CREATE UNIQUE INDEX ux_appointments_idempotency ON appointments (patient_id, idempotency_key) WHERE idempotency_key IS NOT NULL;
