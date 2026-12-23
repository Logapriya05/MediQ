# Code walkthrough

Where to find things, and why they are built that way. All paths are under `backend/src/main/java/com/mediq/`.
Diagrams: [architecture.md](architecture.md). The booking guarantee: [double-booking.md](double-booking.md).

## Reading order

1. `appointment/AppointmentStatus.java`: the states and allowed moves.
2. `appointment/AppointmentService.java`: `book`, `cancel`, `reschedule`.
3. `backend/src/main/resources/db/migration/V1__core_schema.sql`: the `appointments` table and its constraint.
4. `payment/PaymentService.java`: `createOrder`, `handleWebhook`, `apply`.
5. `auth/SecurityConfig.java`: who may call what. Every endpoint: [api-access.md](api-access.md).

## One request from start to end

`POST /api/v1/appointments`:

1. `RequestLogFilter` gives the request an id, which appears in every log line and in the response.
2. Spring Security checks the JWT signature and expiry. `ActiveAccountValidator` checks that the account is not disabled.
3. `RateLimitInterceptor` counts the call (`@RateLimited` on the controller method).
4. `AppointmentController` turns the JSON into a validated DTO, and `@PreAuthorize` checks the role. The patient id comes from the token (`CurrentUser`), never from the body.
5. `AppointmentService.book` runs in a transaction: doctor lock, idempotency key, slot check, insert, audit row.
6. The transaction commits and the response is a DTO, not the JPA entity.
7. If anything throws, `GlobalExceptionHandler` answers with Problem Details and a stable `code`.

## Modules

### auth

* **Does:** registration, login, tokens, the caller's profile.
* **Classes:** `AuthService` (BCrypt, same error for unknown email and wrong password), `JwtService` (issues the token),
  `SecurityConfig` (URL rules), `CurrentUser` (caller's id and role).
* **Database:** unique index on `lower(email)`, so `A@x.com` and `a@x.com` cannot both register.
* **Failure:** a disabled account stops working on its next request, although the token is still valid. If the database is down
  this check passes; only the admin system page can answer then.
* **Spring concept:** the *security filter chain* runs before any controller. Role rules for whole URL areas live there; "is this my
  appointment?" needs data, so it is checked in the services.

### doctor and schedule

* **Does:** doctor search and approval; weekly hours, leave, free slots.
* **Classes:** `SlotGenerator` (plain Java, no Spring or database, so it is easy to unit test), `ScheduleService` (loads the
  rules, leave and appointments and calls it), `TimeRange` (overlap test: `a.start < b.end && b.start < a.end`).
* **Why:** slots are computed, not stored, so new weekly hours apply at once and nothing has to be regenerated.
* **Time zones:** weekly hours are local times; each slot becomes a UTC instant using the doctor's zone *on that date*. A local
  time skipped by a clock change is not offered.

### appointment

* **Does:** booking, cancelling, rescheduling, outcomes, expiry of unpaid holds.
* **Classes:** `AppointmentService`, `Appointment` (`transitionTo` is the only way to change the status),
  `AppointmentExpiryJob`, `BookingPolicyService` (rules an admin can change).
* **Transactions:** each operation is one transaction. State changes first lock the row (`findByIdForUpdate`), so a cancellation
  and a payment for the same appointment run one after the other.
* **Failures:** slot taken → `409 SLOT_UNAVAILABLE`; move not allowed → `409 INVALID_STATE_TRANSITION`; someone else's
  appointment → `404`, so ids of other people's appointments are not confirmed.
* **Spring concept:** `@Transactional` works through a *proxy* around the bean. A call from one method to another in the same class
  skips the proxy, so the annotation would have no effect there.

### payment

* **Does:** orders, webhooks, reconciliation, refunds.
* **Classes:** `PaymentProvider` (interface; implementations `Fake`, `Stripe`, `Razorpay`), `PaymentService`, `WebhookEventStore`
  (deduplication), `PaymentReconciler` (finds payments nobody reported), `RefundService`, `ProviderCircuitBreaker`.
* **Transactions:** the provider is never called inside one. `createOrder` is: transaction, network call, transaction. It
  uses `TransactionTemplate`, because `@Transactional` covers a whole method and cannot leave out the call in the middle.
* **Database:** unique `(provider, provider_event_id)`, unique order and payment ids, unique `(appointment_id, idempotency_key)`.
* **Failures:**

| What happens | Result |
|---|---|
| Same webhook twice, even at the same moment | `INSERT ... ON CONFLICT DO NOTHING` lets one through |
| Webhook and browser check report the same payment under different event ids | The second sees that the payment is already captured and changes nothing |
| Forged webhook | `401` before the database is touched |
| Wrong amount or currency | Recorded as `REJECTED`, no state change |
| Webhook lost and browser closed | `PaymentReconciler` asks the provider |
| Payment after the hold expired | Refunded; the appointment stays `EXPIRED` |
| Backend stops in the middle of a refund | Repeated with the same idempotency key, so the money is returned once |

### notification

* **Does:** in-app messages and emails.
* **Classes:** `NotificationService` (stores the message in the caller's transaction), `NotificationDeliverer` (puts it into the user's list
  after the commit, repeats failures), `EmailOutbox` (writes the email row in the
  appointment's transaction), `EmailSender` (sends later, with retries).
* **Why an outbox:** a message must not get lost, and a failed delivery must not undo the booking. So the row "to deliver" commits together
  with the booking, and the delivery happens afterwards. This is the *transactional outbox* pattern. An in-app message arrives exactly
  once, because message and mark are saved in one transaction. An email can arrive twice after a crash.

### audit, admin, monitoring, retention

* `AuditService.record` uses `Propagation.MANDATORY`: it fails without a surrounding transaction, so an audit row exists
  exactly when the change was committed.
* `admin`: approval, users, specialties, booking rules. Admins do not see the visit reason.
* `monitoring`: request log, response times, health of background jobs.
* `retention`: deletes old personal data once a day ([rules](data-retention.md)).

## Patterns used more than once

* **Claim, call, store** (`RefundService`, `PaymentReconciler`, `EmailSender`): a short transaction reserves the row for two minutes,
  the network call runs without a transaction, and another short transaction stores the result. After a crash the reservation runs out and
  the work is repeated.
* **One lock order:** appointment first, then payment. If two operations took them in opposite order, they could deadlock.
* **`Clock` as a bean:** no code calls `Instant.now()` directly for business rules, so time can be controlled in tests.
