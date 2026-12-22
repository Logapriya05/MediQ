-- Reconciliation: when to ask the provider about this order next. NULL = nothing left to check.
ALTER TABLE payments ADD COLUMN reconcile_next_at TIMESTAMPTZ;
UPDATE payments SET reconcile_next_at = now()
WHERE provider_order_id IS NOT NULL AND status IN ('PENDING', 'AUTHORIZED', 'FAILED') AND created_at > now() - INTERVAL '7 days';
CREATE INDEX ix_payments_reconcile_due ON payments (reconcile_next_at) WHERE reconcile_next_at IS NOT NULL;

-- Booking rules an admin can change at runtime. No row = the defaults from the configuration.
CREATE TABLE booking_policy (
    id                        SMALLINT PRIMARY KEY DEFAULT 1 CHECK (id = 1), -- at most one row
    payment_hold_minutes      INT NOT NULL CHECK (payment_hold_minutes BETWEEN 5 AND 120),
    cancellation_cutoff_hours INT NOT NULL CHECK (cancellation_cutoff_hours BETWEEN 0 AND 168),
    max_reschedules           INT NOT NULL CHECK (max_reschedules BETWEEN 0 AND 10)
);

-- "Dermatologist" and "dermatologist" are the same specialty.
CREATE UNIQUE INDEX ux_specialties_name_lower ON specialties (lower(name));

-- Retention: a patient account that stays disabled is erased some time after disabled_at.
ALTER TABLE users
    ADD COLUMN disabled_at TIMESTAMPTZ,
    ADD COLUMN erased_at   TIMESTAMPTZ;
UPDATE users SET disabled_at = now() WHERE status = 'DISABLED';
