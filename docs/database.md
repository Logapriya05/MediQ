# Database

PostgreSQL 16, built only by the Flyway files in `backend/src/main/resources/db/migration` (`ddl-auto=validate`, so the backend refuses
to start if entities and tables differ). Column names below are the real ones; a few descriptive columns are left out.

```mermaid
erDiagram
    users ||--o| patient_profiles : "has (patients)"
    users ||--o| doctor_profiles : "has (doctors)"
    specialties ||--o{ doctor_profiles : "groups"
    doctor_profiles ||--o{ doctor_schedules : "works"
    doctor_profiles ||--o{ schedule_exceptions : "is away"
    users ||--o{ appointments : "books (patient_id)"
    doctor_profiles ||--o{ appointments : "attends (doctor_id)"
    users |o--o{ appointments : "cancels (cancelled_by)"
    appointments ||--o{ payments : "is paid by"
    appointments ||--o{ email_messages : "is about"
    users ||--o{ email_messages : "receives"
    users ||--o{ notifications : "receives"
    users ||--o{ notification_deliveries : "is to receive"
    users |o--o{ audit_events : "acts (empty = system)"

    users {
        bigint id PK
        varchar email "unique, ignoring case"
        varchar password_hash "BCrypt"
        varchar full_name
        varchar role "PATIENT, DOCTOR, ADMIN"
        varchar status "ACTIVE, DISABLED"
        timestamptz disabled_at
        timestamptz erased_at
    }
    patient_profiles {
        bigint user_id PK, FK
        varchar phone
        varchar gender
        date date_of_birth
    }
    specialties {
        bigint id PK
        varchar name "unique, ignoring case"
    }
    doctor_profiles {
        bigint user_id PK, FK
        bigint specialty_id FK
        numeric consultation_fee
        varchar currency
        varchar license_reference "admins only"
        varchar timezone
        varchar approval_status "PENDING, APPROVED, REJECTED"
        boolean accepting_appointments
    }
    doctor_schedules {
        bigint id PK
        bigint doctor_id FK
        smallint weekday "1 = Monday"
        time start_time "doctor's local time"
        time end_time
        int slot_duration_minutes
    }
    schedule_exceptions {
        bigint id PK
        bigint doctor_id FK
        timestamptz start_at
        timestamptz end_at
        varchar exception_type "LEAVE, BLOCKED, HOLIDAY"
    }
    appointments {
        bigint id PK
        bigint patient_id FK
        bigint doctor_id FK
        timestamptz start_at
        timestamptz end_at
        varchar status
        varchar reason "health information"
        numeric fee "copied when booked"
        varchar currency
        timestamptz expires_at "unpaid hold"
        varchar idempotency_key "unique per patient"
        bigint cancelled_by FK
        bigint version
    }
    payments {
        bigint id PK
        bigint appointment_id FK
        varchar provider
        varchar internal_reference UK
        varchar provider_order_id "unique per provider"
        varchar provider_payment_id "unique per provider"
        varchar provider_refund_id "unique per provider"
        numeric amount
        varchar currency
        varchar status
        varchar idempotency_key "unique per appointment"
        timestamptz reconcile_next_at
    }
    payment_webhook_events {
        bigint id PK
        varchar provider "unique together with"
        varchar provider_event_id "this one"
        varchar status "RECEIVED, PROCESSED, IGNORED, REJECTED"
    }
    email_messages {
        bigint id PK
        bigint user_id FK
        bigint appointment_id FK
        varchar type
        varchar status "PENDING, SENT, SKIPPED, FAILED"
        int attempts
        varchar last_error
    }
    notification_deliveries {
        bigint id PK
        bigint user_id FK
        varchar message
        varchar status "PENDING, DELIVERED, FAILED"
        int attempts "failed ones"
        varchar last_error
        timestamptz delivered_at
    }
    notifications {
        bigint id PK
        bigint user_id FK
        varchar message
        boolean is_read
    }
    audit_events {
        bigint id PK
        bigint actor_id FK
        varchar action
        varchar entity_type
        bigint entity_id
        varchar metadata
    }
    booking_policy {
        smallint id PK "always 1"
        int payment_hold_minutes
        int cancellation_cutoff_hours
        int max_reschedules
    }
```

`payment_webhook_events` has no foreign key: an event is stored even when its order is unknown. There is no `appointment_slots` table;
the appointment row is the reservation (ADR-002).

## Rules the database enforces itself

| Rule | How |
|---|---|
| A doctor never has two active appointments that overlap | Exclusion constraint `ex_appointments_no_overlap` |
| A repeated booking request creates one appointment | Unique `(patient_id, idempotency_key)` |
| A webhook event counts once | Unique `(provider, provider_event_id)` |
| A provider order, payment or refund belongs to one payment row | Unique per provider |
| Statuses and roles have only known values | `CHECK` constraints |

Money is `NUMERIC(10,2)` with its currency next to it. All moments are `timestamptz` and handled as UTC; only weekly hours are local times.
