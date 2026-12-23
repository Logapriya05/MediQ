# Architecture decisions

## ADR-001 Modular monolith, one Spring Boot app
* **Context:** booking, payments and schedules share one database transaction boundary.
* **Decision:** one deployable with packages per module (`auth`, `doctor`, `schedule`, `appointment`, `payment`, ...).
* **Alternatives:** microservices (needs distributed transactions/sagas for booking+payment; no benefit at this scale).
* **Consequences:** simple local run on an 8 GB laptop; module boundaries are by package convention, not enforced.

## ADR-002 Database exclusion constraint for the booking invariant; no materialised slot table
* **Context:** two concurrent requests must never both reserve overlapping time for one doctor.
* **Decision:** `EXCLUDE USING gist (doctor_id WITH =, tstzrange(start_at,end_at) WITH &&) WHERE status IN (active)`
  on `appointments`. Slots are generated on the fly from weekly rules; the appointment row is the reservation.
* **Alternatives:** (a) unique `(doctor_id, start_at)`: misses overlaps when durations differ or schedules change;
  (b) pre-generated `appointment_slots` rows with `SELECT ... FOR UPDATE` / optimistic version: works, but needs a
  generator job, cleanup, and regeneration when schedules change; (c) application lock: breaks with 2+ instances.
* **Consequences:** correct for any duration; needs PostgreSQL `btree_gist` (trusted extension, created by Flyway).
  Ties the project to PostgreSQL, which is acceptable.

## ADR-003 Appointment status and payment status are separate state machines
* **Decision:** `AppointmentStatus` and `PaymentStatus` enums with explicit allowed transitions, enforced in
  the entities' `transitionTo` methods.
* **Consequences:** a delayed capture for a cancelled/expired appointment cannot revive it; policy: payment goes to
  `REFUND_PENDING` and the event is audited.

## ADR-004 Payment-required booking with a 15-minute hold
* **Context:** spec asks to define payment-required vs pay-at-clinic.
* **Decision:** online payment is required. Booking creates `PENDING_PAYMENT` with `expires_at`; a scheduled job
  expires unpaid holds and frees the slot.
* **Alternatives:** pay-at-clinic (no payment flow to demonstrate); hold without expiry (slots locked forever).

## ADR-005 Webhook processing: verify, dedupe, validate, transition in one transaction
* **Decision:** HMAC verified over the raw body (constant-time compare) before any DB access; dedupe via
  `INSERT ... ON CONFLICT DO NOTHING` on `(provider, provider_event_id)`; event row and state change commit together.
* **Alternatives:** catch unique-violation (aborts the PostgreSQL transaction); dedupe in memory (lost on restart).
* **Consequences:** duplicates and concurrent duplicate deliveries have exactly one effect (tested with 8 threads).

## ADR-006 Provider calls outside DB transactions
* **Decision:** payment order creation is split into tx1 (reserve internal record) → provider call → tx2 (store order id),
  using `TransactionTemplate`.
* **Consequences:** no row locks held during network I/O; a crash between steps leaves a `CREATED` payment that the
  next request completes.

## ADR-007 Stateless JWT with Spring Security's resource server
* **Decision:** HS256 tokens issued by the app with `NimbusJwtEncoder`; validated by `oauth2ResourceServer().jwt()`.
* **Alternatives:** server sessions (CSRF handling, sticky state), hand-written JWT filter (more code to get wrong).
* **Consequences:** no extra JWT library; no refresh tokens yet (see known limitations).

## ADR-008 Fake payment provider + dev simulator instead of a sandbox
* **Decision:** `PaymentProvider` interface with `FakePaymentProvider` (Razorpay-like HMAC scheme). A dev-only endpoint
  (`MEDIQ_FAKE_SIMULATOR_ENABLED`) signs an event and pushes it through the real webhook path, so the UI demo works offline.
* **Consequences:** browser never marks payment success; swapping in Razorpay means one new adapter class.
* **Update 2026-12-22:** Razorpay (ADR-011) and Stripe (ADR-016) adapters were added. The fake stays the default for local use and tests.

## ADR-009 Rebrand Prescripto → MediQ, green theme, React + TypeScript rewrite
* **Context:** owner asked to rename the old MERN app, switch the theme from blue (#5F6FFF) to green and move to Java full stack.
* **Decision:** new name MediQ (chosen by owner). Logo supplied by the owner (heart + stethoscope + cross,
  tagline "Care Today. Healthier Tomorrow."). Theme taken from it: primary deep teal `#0B5E55` (hover `#084840`),
  accent leaf green `#22A33A`, teal-to-green gradients on the hero and banner. Kept the old layout and images; rewrote all pages in TypeScript
  against the new API; merged the separate admin app into the same React app with role-aware navigation.
* **Consequences:** one frontend to maintain; old repos untouched.

## ADR-010 Integration tests against a real PostgreSQL database
* **Decision:** `*IT` tests run with `mvn test` against `MEDIQ_TEST_DB_URL` (default local `mediq_test`), truncating tables per test.
* **Alternatives:** H2 (no exclusion constraints / row-lock semantics, would prove nothing); Testcontainers (preferred,
  planned for Phase 2, but no Docker in the build environment).
* **Update 2026-12-22:** Testcontainers is now the default; `MEDIQ_TEST_DB_URL` is an optional override.

## ADR-011 Razorpay adapter without its SDK, plus a server-side payment lookup
* **Context:** ADR-008 left the real provider open. Razorpay cannot deliver webhooks to `localhost`.
* **Decision:** `RazorpayPaymentProvider` uses Spring's `RestClient` for the few endpoints needed. Webhooks stay the main
  path (deduplicated by `X-Razorpay-Event-Id`); `payment/sync` asks Razorpay's API when checkout closes. The browser's
  checkout response is never used, not even its signature.
* **Consequences:** the sandbox works on a laptop without a tunnel. Only Test Mode keys are accepted.

## ADR-012 Refunds run in a background worker, not inside the cancellation
* **Decision:** cancelling commits `REFUND_PENDING`; `RefundService` claims due rows, calls the provider outside any
  transaction with an idempotency key, and stores the result.
* **Alternatives:** refund inside the cancel request (provider outage blocks cancellation; a rollback after a successful
  refund loses track of money); a message broker (not worth it for one job at this scale).
* **Consequences:** refunds take a few seconds to show; the UI refreshes while one is pending.

## ADR-013 Transactional outbox for emails; reminders are scheduled rows
* **Context:** emails must not be lost after a commit, sent for a rolled-back change, or able to block a booking.
* **Decision:** `EmailOutbox` inserts into `email_messages` inside the appointment's transaction; `EmailSender` delivers
  later, outside any transaction, with retries. Reminders are rows with a future `send_after`.
* **Alternatives:** send after commit (lost if the app stops or SMTP is down); a job that scans appointments for due
  reminders (needs extra bookkeeping to know what was sent and when a booking was confirmed); a message broker or Quartz
  (more infrastructure for one job).
* **Consequences:** delivery is at least once, so a crash at the wrong moment can repeat an email. Emails are rendered
  when sent, so the table stores no address or text.

## ADR-014 Free demo on Render and Neon
* **Decision:** `render.yaml` runs the backend image and a static frontend; PostgreSQL is on Neon. The browser calls the
  backend directly (CORS), and the image carries a class-data archive (CDS) to shorten starts on 0.1 CPU.
* **Alternatives:** Render's free PostgreSQL (expires after 30 days); serving the frontend from Spring Boot (one URL, but
  the whole site would be down while the backend wakes).
* **Consequences:** the first request after 15 idle minutes waits for a start; the frontend explains the wait and retries
  reads, never writes. Client IPs for rate limits come from `CF-Connecting-IP`, because a visitor can fake `X-Forwarded-For`.

## ADR-015 Monitoring inside the app; probes do not check the database
* **Decision:** liveness and readiness cover only the process. The full `/actuator/health` adds the database and the
  background jobs. An admin page shows recent traffic from a small in-memory history; there is no monitoring server.
* **Why the probes leave the database out:** Render restarts a service whose health check fails. A restart does not repair
  a database, it only adds a slow start to the outage.
* **Alternatives:** Prometheus and Grafana (the usual choice for production, but two more servers do not fit the free
  hosting); reading everything from Micrometer (it has totals since the start, no history).
* **Consequences:** numbers are per instance and a restart clears them, except business activity, which comes from the
  audit log. The page refreshes only on request, because an open tab that polls would keep the free demo awake.

## ADR-016 Stripe's hosted checkout page for the live demo
* **Context:** the demo should show a real card page. Razorpay needs a PAN before it gives test keys.
* **Decision:** `StripePaymentProvider` creates a Checkout Session as the provider order and the browser is redirected to
  Stripe. On return the backend asks Stripe for the session; the return URL itself proves nothing. Webhooks are optional.
* **Alternatives:** Stripe Elements inside our page (more frontend code, and card fields on our site).
* **Consequences:** a session lives at least 30 minutes but a slot is held for 15, so a late payment is refunded
  automatically. Without a webhook, a patient who pays and closes the tab is only confirmed at the next check (ADR-017).

## ADR-017 Reconciliation by polling, with a circuit breaker around provider calls
* **Context:** a payment stays unknown if the webhook is lost and the browser is closed.
* **Decision:** `PaymentReconciler` polls the provider for unpaid orders and feeds what it finds into the webhook code path.
  Stripe and Razorpay calls go through a Resilience4j circuit breaker (core module only).
* **Alternatives:** Resilience4j retries (the workers already retry with backoff, and retrying inside a user's request only makes
  it slower); extending the hold until the provider answers (an outage would block doctors' calendars).
* **Consequences:** an unpaid order costs about 20 API calls. Money that arrives after the hold expired is refunded, not
  used to revive the appointment (ADR-003).

## ADR-018 Booking rules in the database, with the configuration as default
* **Decision:** hold time, change cut-off and reschedule limit are one `booking_policy` row, read for each use.
* **Alternatives:** environment variables only (a restart for each change); caching (instances could disagree for a while).
* **Consequences:** changes apply at once to existing appointments too, except the payment deadline, which is stored
  with each appointment. Once saved, the environment variables no longer have an effect.

## ADR-019 Disabling a user takes effect on the next request and cancels nothing
* **Context:** tokens are valid for 2 hours, too long for a blocked account.
* **Decision:** every authenticated request checks the account status in the database (one primary-key lookup). If the
  database is down the check passes, because only the admin system page works then. Appointments stay booked. Admin accounts cannot
  be disabled.
* **Alternatives:** wait for the token to expire; a revocation list (another store to keep in step); cancelling
  appointments automatically (refunds cannot be undone, disabling can).

## ADR-020 Retention job with erasure instead of deleting rows
* **Decision:** a daily job applies docs/data-retention.md. A long-disabled patient's row is overwritten, not deleted,
  because appointments and payments refer to it.
* **Consequences:** history and totals stay correct without identifying the person. The periods were chosen for a demo.

## ADR-021 Frontend tests drive the whole app against a scripted `fetch`
* **Decision:** Vitest, Testing Library and jsdom. Tests open a URL, click as a user would, and check what is shown and sent.
* **Alternatives:** testing components alone (misses routing and sign-in); Playwright against the real stack (closest to
  reality, but CI would have to start the database, backend and browser).

## ADR-022 A per-doctor lock in front of the exclusion constraint
* **Context:** the constraint (ADR-002) is correct, but inserts that race for one slot can wait on each other. PostgreSQL then ends
  the deadlock by cancelling one, and the user sees a server error.
* **Decision:** `book` and `reschedule` first take `pg_advisory_xact_lock(doctorId)`, which is released when the transaction ends.
* **Alternatives:** catch the deadlock and retry (more code, and slower when many people want one slot); `SELECT ... FOR UPDATE`
  on the doctor's row (also blocks profile edits and approval).
* **Consequences:** losers get a clean `409`. Bookings for one doctor run one at a time; different doctors do not affect each other.
  The constraint stays the guarantee. Measured in docs/double-booking.md.

## ADR-023 Idempotency key for bookings, stored on the appointment
* **Context:** when the answer to a booking is lost, a repeat said "slot no longer available", although the patient's own booking had worked.
* **Decision:** optional `Idempotency-Key` header, unique per patient. A repeat returns the appointment in its current state with `200`.
  The same key with another doctor or time is refused. The visit reason is not compared.
* **Alternatives:** treating any same-patient, same-slot request as a repeat (hides real mistakes); a table of stored responses (keeps health
  text a second time and needs cleaning up).

## ADR-024 Date search computes availability instead of guessing from the weekday
* **Context:** the filter returned doctors who work on that weekday, even when fully booked or on leave.
* **Decision:** load the hours, leave and bookings of all candidates in three queries, run `SlotGenerator`, then page in memory.
* **Consequences:** always agrees with the booking page. Cost grows with the number of doctors working that day (known-limitations.md).

## ADR-025 Leave and new hours warn, they do not cancel
* **Decision:** the answer says how many booked appointments fall outside the new hours or inside the leave. Both take the doctor's lock.
* **Alternatives:** refusing the change (a sick doctor could not take leave); cancelling automatically (starts refunds nobody confirmed).

## ADR-026 The access table is documentation that a test executes
* **Decision:** `ApiAccessIT` reads docs/api-access.md and calls each endpoint in every role. OpenAPI comes from the controllers (springdoc).
* **Consequences:** a new endpoint without a documented rule fails the build. The API description is public; it holds no data.

## ADR-027 Close the payment page before releasing the slot
* **Context:** a Stripe page lives at least 30 minutes, the slot hold 15. A patient could pay for a slot that was already gone and had to
  wait for a refund.
* **Decision:** close the page at Stripe, ask whether it was paid, and only then release the slot. Without an answer, wait up to 5 minutes.
* **Alternatives:** a 30-minute hold (blocks slots longer for everyone); refund only (correct, but the patient pays for nothing).
* **Consequences:** the expiry job calls the provider, outside any transaction. A Stripe outage can block a slot for 5 more minutes.
  Late payments are still refunded, because the free demo backend can be asleep when a hold ends.

## ADR-028 Spring Boot 4.1 instead of staying on 3.5
* **Context:** free support for Spring Boot 3.5 ended in June 2026, so fixes for new Spring vulnerabilities reach paying customers only.
* **Decision:** Spring Boot 4.1.4 with Spring Framework 7 and Jackson 3. The version overrides for security fixes are gone.
* **Alternatives:** staying on 3.5 (the open findings did not affect MediQ, but the next one might); 4.0 (free support ends in
  December 2026); 4.2 (only one patch release so far).
* **Consequences:** Jackson 3 is stricter: text after the JSON, or a missing `true`/`false` value, is now answered with 400. Error answers no
  longer contain `"type": "about:blank"`, which is the default meaning when `type` is absent. The database does not change.

## ADR-029 In-app messages go through an outbox too
* **Context:** they were written after the commit, and a failure was only logged. A crash or a database error at that moment lost the message.
* **Decision:** the business transaction stores a row in `notification_deliveries`. After the commit it is copied into `notifications`; a job
  repeats failures up to 8 times over about an hour. The copy and the `DELIVERED` mark commit together, so nothing arrives twice.
* **Alternatives:** writing `notifications` directly in the business transaction (simplest, but then a problem with that table would undo a paid
  booking); a message broker (another system to run).
* **Consequences:** status, attempts and the kind of error are stored per message. Counts are on the System page.

## ADR-030 Doctor functions start with the approval
* **Context:** pending doctors could already edit profile and hours. The project's checklist asks for the approval to be checked first.
* **Decision:** one interceptor covers all of `/api/v1/doctor/**`; only reading the own profile is open. The status is read on each request, so
  approving and rejecting count at once. The doctor gets an in-app message about the decision.
* **Alternatives:** a check in each service method (easy to forget in a new one); the status inside the token (stale for up to 2 hours).
* **Consequences:** what the admin checked cannot change before the decision. A doctor whose approval is withdrawn can no longer see or
  cancel booked appointments; patients and admins still can.
