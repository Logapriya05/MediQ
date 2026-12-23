-- In-app messages to deliver. Rows are written in the same transaction as the change they report, then copied into
-- notifications (what the user sees). A copy that fails is repeated, so a message is neither lost nor able to undo the change.
CREATE TABLE notification_deliveries (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    type            VARCHAR(40)  NOT NULL,
    message         VARCHAR(300) NOT NULL,
    status          VARCHAR(20)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'DELIVERED', 'FAILED')),
    next_attempt_at TIMESTAMPTZ  NOT NULL,
    attempts        INT          NOT NULL DEFAULT 0,  -- failed ones
    last_error      VARCHAR(300),
    delivered_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_notification_deliveries_due ON notification_deliveries (next_attempt_at) WHERE status = 'PENDING';
