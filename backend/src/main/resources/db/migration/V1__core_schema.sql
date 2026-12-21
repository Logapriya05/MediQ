-- MediQ core schema. All timestamps are stored as timestamptz (UTC instants).
-- btree_gist lets us combine "doctor_id =" and "time range &&" in one exclusion constraint.
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    email         VARCHAR(254) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    full_name     VARCHAR(120) NOT NULL,
    role          VARCHAR(20)  NOT NULL CHECK (role IN ('PATIENT', 'DOCTOR', 'ADMIN')),
    status        VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'DISABLED')),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_users_email_lower ON users (lower(email));

CREATE TABLE patient_profiles (
    user_id       BIGINT PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    phone         VARCHAR(20),
    gender        VARCHAR(20),
    date_of_birth DATE,
    address_line1 VARCHAR(200),
    address_line2 VARCHAR(200)
);

CREATE TABLE specialties (
    id   BIGSERIAL PRIMARY KEY,
    name VARCHAR(80) NOT NULL UNIQUE
);

CREATE TABLE doctor_profiles (
    user_id           BIGINT PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    specialty_id      BIGINT        NOT NULL REFERENCES specialties (id),
    degree            VARCHAR(80)   NOT NULL,
    experience_years  INT           NOT NULL CHECK (experience_years >= 0),
    about             VARCHAR(2000) NOT NULL,
    consultation_fee  NUMERIC(10, 2) NOT NULL CHECK (consultation_fee > 0),
    currency          VARCHAR(3)       NOT NULL DEFAULT 'INR',
    image_url         VARCHAR(300),
    address_line1     VARCHAR(200),
    address_line2     VARCHAR(200),
    license_reference VARCHAR(60)   NOT NULL,
    timezone          VARCHAR(60)   NOT NULL DEFAULT 'Asia/Kolkata',
    approval_status   VARCHAR(20)   NOT NULL DEFAULT 'PENDING' CHECK (approval_status IN ('PENDING', 'APPROVED', 'REJECTED')),
    accepting_appointments BOOLEAN  NOT NULL DEFAULT TRUE
);
CREATE INDEX ix_doctor_profiles_specialty ON doctor_profiles (specialty_id) WHERE approval_status = 'APPROVED';

-- Weekly rules, expressed in the doctor's local time zone (doctor_profiles.timezone).
CREATE TABLE doctor_schedules (
    id                    BIGSERIAL PRIMARY KEY,
    doctor_id             BIGINT   NOT NULL REFERENCES doctor_profiles (user_id) ON DELETE CASCADE,
    weekday               SMALLINT NOT NULL CHECK (weekday BETWEEN 1 AND 7), -- ISO: 1 = Monday
    start_time            TIME     NOT NULL,
    end_time              TIME     NOT NULL,
    slot_duration_minutes INT      NOT NULL CHECK (slot_duration_minutes BETWEEN 5 AND 240),
    CHECK (end_time > start_time)
);
CREATE INDEX ix_doctor_schedules_doctor ON doctor_schedules (doctor_id, weekday);

CREATE TABLE schedule_exceptions (
    id             BIGSERIAL PRIMARY KEY,
    doctor_id      BIGINT      NOT NULL REFERENCES doctor_profiles (user_id) ON DELETE CASCADE,
    start_at       TIMESTAMPTZ NOT NULL,
    end_at         TIMESTAMPTZ NOT NULL,
    exception_type VARCHAR(20) NOT NULL CHECK (exception_type IN ('LEAVE', 'BLOCKED', 'HOLIDAY')),
    reason         VARCHAR(200),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (end_at > start_at)
);
CREATE INDEX ix_schedule_exceptions_doctor_time ON schedule_exceptions (doctor_id, start_at, end_at);

CREATE TABLE appointments (
    id                  BIGSERIAL PRIMARY KEY,
    patient_id          BIGINT        NOT NULL REFERENCES users (id),
    doctor_id           BIGINT        NOT NULL REFERENCES doctor_profiles (user_id),
    start_at            TIMESTAMPTZ   NOT NULL,
    end_at              TIMESTAMPTZ   NOT NULL,
    status              VARCHAR(20)   NOT NULL CHECK (status IN ('PENDING_PAYMENT', 'CONFIRMED', 'CANCELLED', 'COMPLETED', 'NO_SHOW', 'EXPIRED')),
    reason              VARCHAR(500),
    fee                 NUMERIC(10, 2) NOT NULL,
    currency            VARCHAR(3)       NOT NULL,
    expires_at          TIMESTAMPTZ,
    reschedule_count    INT           NOT NULL DEFAULT 0,
    cancelled_at        TIMESTAMPTZ,
    cancelled_by        BIGINT REFERENCES users (id),
    cancellation_reason VARCHAR(300),
    version             BIGINT        NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (end_at > start_at),
    -- THE booking invariant: a doctor can never hold two active appointments whose
    -- time ranges overlap. Enforced by PostgreSQL, so it holds under any concurrency.
    CONSTRAINT ex_appointments_no_overlap EXCLUDE USING gist (
        doctor_id WITH =,
        tstzrange(start_at, end_at, '[)') WITH &&
    ) WHERE (status IN ('PENDING_PAYMENT', 'CONFIRMED'))
);
CREATE INDEX ix_appointments_patient ON appointments (patient_id, start_at DESC);
CREATE INDEX ix_appointments_doctor ON appointments (doctor_id, start_at);
CREATE INDEX ix_appointments_pending_expiry ON appointments (expires_at) WHERE status = 'PENDING_PAYMENT';

CREATE TABLE payments (
    id                  BIGSERIAL PRIMARY KEY,
    appointment_id      BIGINT        NOT NULL REFERENCES appointments (id),
    provider            VARCHAR(20)   NOT NULL,
    internal_reference  VARCHAR(40)   NOT NULL UNIQUE,
    provider_order_id   VARCHAR(100),
    provider_payment_id VARCHAR(100),
    amount              NUMERIC(10, 2) NOT NULL,
    currency            VARCHAR(3)       NOT NULL,
    status              VARCHAR(20)   NOT NULL CHECK (status IN ('CREATED', 'PENDING', 'AUTHORIZED', 'CAPTURED', 'FAILED', 'REFUND_PENDING', 'REFUNDED')),
    idempotency_key     VARCHAR(100),
    version             BIGINT        NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_payments_provider_order ON payments (provider, provider_order_id) WHERE provider_order_id IS NOT NULL;
CREATE UNIQUE INDEX ux_payments_provider_payment ON payments (provider, provider_payment_id) WHERE provider_payment_id IS NOT NULL;
CREATE UNIQUE INDEX ux_payments_idempotency ON payments (appointment_id, idempotency_key) WHERE idempotency_key IS NOT NULL;
CREATE INDEX ix_payments_appointment ON payments (appointment_id);

CREATE TABLE payment_webhook_events (
    id                BIGSERIAL PRIMARY KEY,
    provider          VARCHAR(20)  NOT NULL,
    provider_event_id VARCHAR(100) NOT NULL,
    event_type        VARCHAR(50)  NOT NULL,
    received_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    processed_at      TIMESTAMPTZ,
    status            VARCHAR(20)  NOT NULL CHECK (status IN ('RECEIVED', 'PROCESSED', 'IGNORED', 'REJECTED')),
    detail            VARCHAR(300),
    CONSTRAINT ux_webhook_event UNIQUE (provider, provider_event_id)
);

CREATE TABLE notifications (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    type       VARCHAR(40)  NOT NULL,
    message    VARCHAR(300) NOT NULL,
    is_read    BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_notifications_user ON notifications (user_id, created_at DESC);

CREATE TABLE audit_events (
    id          BIGSERIAL PRIMARY KEY,
    actor_id    BIGINT REFERENCES users (id),
    action      VARCHAR(50)  NOT NULL,
    entity_type VARCHAR(40)  NOT NULL,
    entity_id   BIGINT,
    metadata    VARCHAR(1000),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_audit_events_created ON audit_events (created_at DESC);
CREATE INDEX ix_audit_events_entity ON audit_events (entity_type, entity_id);
