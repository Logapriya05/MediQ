-- Refund execution. MediQ only does full refunds, so one refund per payment fits on the payment row.
ALTER TABLE payments
    ADD COLUMN provider_refund_id     VARCHAR(100),
    ADD COLUMN refund_round           INT NOT NULL DEFAULT 0,  -- part of the idempotency key; +1 only after a definitive failure
    ADD COLUMN refund_attempts        INT NOT NULL DEFAULT 0,
    ADD COLUMN refund_next_attempt_at TIMESTAMPTZ,
    ADD COLUMN refund_last_error      VARCHAR(300),
    ADD COLUMN refunded_at            TIMESTAMPTZ;

ALTER TABLE payments DROP CONSTRAINT payments_status_check;
ALTER TABLE payments ADD CONSTRAINT payments_status_check CHECK (status IN
    ('CREATED', 'PENDING', 'AUTHORIZED', 'CAPTURED', 'FAILED', 'REFUND_PENDING', 'REFUND_FAILED', 'REFUNDED'));

CREATE UNIQUE INDEX ux_payments_provider_refund ON payments (provider, provider_refund_id) WHERE provider_refund_id IS NOT NULL;
CREATE INDEX ix_payments_refund_due ON payments (refund_next_attempt_at) WHERE status = 'REFUND_PENDING';
