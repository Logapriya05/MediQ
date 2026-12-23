# Architecture

## Components

```text
React + TypeScript (Vite)  ──/api──▶  Spring Boot 4 (one deployable, modular packages)
                                       ├─ auth          users, roles, JWT, /me
                                       ├─ doctor        specialties, doctor profiles, approval
                                       ├─ schedule      weekly rules, exceptions, slot generation
                                       ├─ appointment   booking, cancel, reschedule, expiry job, state machine
                                       ├─ payment       provider adapter, orders, webhooks, state machine
                                       ├─ notification  in-app messages and emails, both with an outbox + reminders
                                       ├─ audit         append-only audit events
                                       ├─ admin         approval, users, specialties, dashboards, audit views
                                       ├─ retention     daily deletion of old personal data
                                       └─ monitoring    request log, traffic statistics, job health, system page
                                              │
                                              ▼
                                       PostgreSQL 16 (Flyway)
```

`common` holds cross-cutting pieces: Problem Details error handler, configuration properties, Clock.

## Key flows

### Booking (the core invariant)

1. `POST /appointments` (PATIENT). `AppointmentService.book` runs in one transaction.
2. Take the doctor's lock (`pg_advisory_xact_lock`), so bookings for one doctor run one after another. Without it, racing inserts
   can deadlock and one user gets a server error instead of a `409`.
3. If this patient already used the request's `Idempotency-Key`, return that appointment and stop.
4. Load the doctor; must be APPROVED and accepting appointments.
5. `ScheduleService.findFreeSlotStartingAt` regenerates that day's slots from the weekly rules
   (doctor's zone), removes leave/blocked time and active appointments, and checks the requested start is one of them.
6. Insert the appointment as `PENDING_PAYMENT` with `expires_at = now + 15 min` (admins can change the hold), then `flush()`.
7. PostgreSQL's exclusion constraint `ex_appointments_no_overlap` rejects the INSERT if any active appointment
   of that doctor overlaps `[start_at, end_at)`. The service maps that to `409 SLOT_UNAVAILABLE`.

Adding leave or changing hours takes the same lock, so a booking and new leave cannot miss each other.

The slot check (5) alone is "check, then act": two requests can both see the slot free. The constraint (7) is enforced by the
database for every writer, across several backend instances. Measurements and alternatives: [double-booking.md](double-booking.md).

### Payment

```text
patient ──POST payment-order──▶ [tx1: lock appointment, create Payment CREATED]
                                [no tx: provider.createOrder()]          (no DB locks during network I/O)
                                [tx2: store provider order id, Payment PENDING]
provider ──webhook──▶ verify HMAC over raw body ─▶ parse
                       [tx: INSERT event ON CONFLICT DO NOTHING (dedupe)
                            lock appointment, lock payment
                            check amount + currency + order
                            Payment → CAPTURED; Appointment PENDING_PAYMENT → CONFIRMED
                            (or Payment → REFUND_PENDING, then refunded, if appointment already CANCELLED/EXPIRED)
                            audit + notification event]
```

The event row and the state change commit together. If processing throws, both roll back and the
provider's retry is processed normally.

Lock order is always **appointment, then payment** (booking/cancel/expiry/webhook), which avoids deadlocks.

If a webhook is late or cannot reach the server, the browser calls `POST /appointments/{id}/payment/sync` when checkout
closes. It sends no payment data: the backend asks the provider's API which payments the order has and runs the same
checks as for a webhook.

### When the hold runs out

The slot hold (15 minutes) is shorter than Stripe's shortest page lifetime (30 minutes). So before `AppointmentExpiryJob` releases a
slot, `PaymentReconciler.settleExpiredHolds` closes the payment page at Stripe and then asks whether it was paid. A payment made in the
last seconds still confirms the appointment. If Stripe does not answer, the slot stays blocked for up to 5 more minutes. After that it
is released, and a payment that still arrives is refunded. A cancellation closes the page within about a minute, in the background.
Razorpay orders cannot be closed, so there only the question and the refund apply.

If the page expires while the slot is still held, the next click on **Pay online** abandons that payment and starts a new one. A repeated
click never leads back to the payment page of a cancelled or expired appointment.

Creating the page sends Stripe an idempotency key made of the payment reference and a two-minute window, so a repeat after a lost answer gets
the first page. The window is short because Stripe also repeats a saved server error, which would otherwise block the patient.

### Reconciliation

`PaymentReconciler` covers the case where the webhook is lost and the browser never comes back. It runs every minute and asks
the provider about each order that is not known to be paid: every 2 minutes while the slot is held, then at growing
intervals until the order is 24 hours old. A capture it finds goes through the same checks as a webhook, so it confirms
the appointment, or is refunded if the hold has expired. "The provider did not answer" is never treated as "not paid":
such an order is asked about again, for up to 7 days, and then left to a person (`PAYMENT_RECONCILIATION_GAVE_UP`).

Calls to Stripe and Razorpay have timeouts (10 s to connect, 20 s to answer) and one Resilience4j circuit breaker per provider: when half of the
last 10 calls failed, further calls fail at once for 30 seconds instead of each holding a thread. Refused requests (4xx)
do not count.

### Refunds

```text
cancel / late capture ──▶ [tx: Payment → REFUND_PENDING]
RefundService (10 s) ──▶ [tx: claim row for 2 min] ─▶ [no tx: provider.refund(idempotency key)] ─▶ [tx: store result]
      processed → REFUNDED      pending → poll or refund.processed webhook      failed → REFUND_FAILED
```

Errors are retried with the same idempotency key and exponential backoff. After 8 attempts, or when the provider reports
a definitive failure, the payment becomes `REFUND_FAILED` and an admin can retry it with a new key.

### Emails and reminders

```text
confirm / reschedule / cancel ──▶ [same tx: INSERT email_messages; mark queued emails for the old time SKIPPED]
EmailSender (10 s) ──▶ [tx: claim row for 2 min, read appointment, render] ─▶ [no tx: SMTP] ─▶ [tx: SENT or retry]
```

A reminder is an outbox row whose `send_after` is `start_at` minus the lead time (`MEDIQ_REMINDER_HOURS`). Leads that have
already passed at confirmation are left out. Before sending, the worker checks that the appointment is still confirmed and
has not started, and after downtime sends only the closest due reminder. Failures back off for about an hour (8 attempts).
Emails leave out the visit reason and the specialty.

### Expiry

`AppointmentExpiryJob` runs every 60 s, finds `PENDING_PAYMENT` rows past `expires_at`, locks each, re-checks
it (a webhook may have confirmed it meanwhile), and moves it to `EXPIRED`, which frees the slot because the
exclusion constraint only covers active statuses.

### Monitoring

```text
request ──▶ RequestLogFilter: request id → MDC and X-Request-Id
              ▶ Spring Security ▶ RequestContext: user id → MDC ▶ controller, services (their log lines carry both)
            RequestLogFilter: one summary line; RequestStats counts it in the current minute
```

* `RequestStats` keeps 60 one-minute buckets in memory (counts by result and a latency histogram). p50 and p95 are
  interpolated inside a histogram bucket, so they are estimates.
* `BackgroundJobs` reads what Spring records about each `@Scheduled` method. The last run failed, or none started for the
  interval plus 10 minutes: `/actuator/health` turns `DOWN`.
* `GET /admin/system` combines both with Micrometer meters, queue sizes and the audit log. While the database is down it
  leaves out the parts that
  need it and still answers (after up to a minute: two connection timeouts of 30 s). Opening the page needs the database, because the
  frontend loads the user first; a page that is already open can be refreshed.

## State machines

Appointment:

```mermaid
stateDiagram-v2
    [*] --> PENDING_PAYMENT: patient books
    PENDING_PAYMENT --> CONFIRMED: provider confirms payment
    PENDING_PAYMENT --> CANCELLED: cancelled
    PENDING_PAYMENT --> EXPIRED: hold runs out
    CONFIRMED --> CANCELLED: cancelled, refund starts
    CONFIRMED --> COMPLETED: doctor marks as done
    CONFIRMED --> NO_SHOW: patient did not come
    CANCELLED --> [*]
    EXPIRED --> [*]
    COMPLETED --> [*]
    NO_SHOW --> [*]
```

Only `PENDING_PAYMENT` and `CONFIRMED` hold the doctor's time.

Payment:

```mermaid
stateDiagram-v2
    [*] --> CREATED: patient clicks Pay
    CREATED --> PENDING: provider order created
    CREATED --> FAILED
    PENDING --> AUTHORIZED
    PENDING --> CAPTURED
    PENDING --> FAILED: payment failed or appointment closed
    AUTHORIZED --> CAPTURED
    AUTHORIZED --> FAILED
    FAILED --> CAPTURED: later attempt or late payment
    CAPTURED --> REFUND_PENDING: cancelled or paid too late
    REFUND_PENDING --> REFUNDED
    REFUND_PENDING --> REFUND_FAILED
    REFUND_FAILED --> REFUND_PENDING: admin retries
    REFUND_FAILED --> REFUNDED: provider settled it after all
    REFUNDED --> [*]
```

Both are enforced in the entity (`transitionTo`), so no code path can skip them.

## Security model

* Stateless JWT (HS256, 2 h). Roles in the token; user id from `sub`. Each request checks that the account is still active.
* URL rules: `/admin/**` ADMIN, `/doctor/**` DOCTOR, booking endpoints PATIENT (`@PreAuthorize`).
* Ownership in services: non-owners get 404. Doctor endpoints never take a doctor id from the client.
* Webhook endpoint is public but requires a valid provider signature.
* Admin views of appointments omit the free-text `reason` (health information).
* `/actuator/**` needs ADMIN, except health, which shows anonymous callers only `UP` or `DOWN`.
* Passwords: BCrypt. Login errors do not reveal whether an email exists.

## Data model

| Migration | Adds |
|---|---|
| `V1__core_schema.sql` | `users`, `patient_profiles`, `specialties`, `doctor_profiles`, `doctor_schedules`, `schedule_exceptions`, `appointments`, `payments`, `payment_webhook_events`, `notifications`, `audit_events` |
| `V2__reference_specialties.sql` | The six specialties |
| `V3__refunds.sql` | Refund columns on `payments`, status `REFUND_FAILED` |
| `V4__email_outbox.sql` | `email_messages` |
| `V5__admin_reconciliation_retention.sql` | `booking_policy` (at most one row), `payments.reconcile_next_at`, `users.disabled_at` and `erased_at` |
| `V6__booking_idempotency.sql` | `appointments.idempotency_key` |
| `V7__notification_deliveries.sql` | `notification_deliveries` |

Important constraints and indexes: unique `lower(email)`; exclusion constraint on appointments; unique
`(provider, provider_event_id)`; unique provider order/payment ids; unique `(appointment_id, idempotency_key)`;
indexes for doctor availability, patient history, doctor calendar, pending-expiry and payment lookups.

There is no `appointment_slots` table: slots are computed from rules, and the appointment row itself is the
reservation (see DECISIONS.md, ADR-002).

ER diagram: [database.md](database.md). Class by class: [code-walkthrough.md](code-walkthrough.md).
