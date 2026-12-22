# Daily log

## 2026-12-21 — Work packages 1–3 (Day 1–3 MVP) in one session

**Starting point:** the old site was Prescripto (MERN: `prescripto-frontend`, `prescripto-admin`, `prescripto-backend`,
MongoDB, Stripe). No Java code existed. New repo `mediq` created from scratch; old repos left untouched.

**Completed**
* Branding: name MediQ (owner's choice), owner's MediQ logo (background made transparent, favicon cut from the heart mark), theme from the logo: deep teal #0B5E55 + leaf green #22A33A, specialty icons recoloured.
* Day 1: Spring Boot 3.5 / Java 21 / Maven, Flyway schema, health endpoint, JWT auth with PATIENT/DOCTOR/ADMIN,
  BCrypt, `/me`, doctor self-registration + admin approval, specialty/doctor discovery, Problem Details errors,
  synthetic demo seeder, `.env.example`, Docker Compose, CI workflow.
* Day 2: weekly schedules (doctor zone), leave/blocked exceptions, slot generation (DST-aware), availability API,
  appointment state machine, booking guarded by a PostgreSQL exclusion constraint, cancellation with cut-off,
  controlled rescheduling, expiry job, ownership checks.
* Day 3: payment adapter + fake provider, server-created orders with idempotency keys, HMAC-verified webhooks with
  dedupe and amount/currency/order validation, late/duplicate/out-of-order handling, patient history, doctor
  calendar, admin dashboard/approval/appointments/audit, in-app notifications.
* Frontend: React + TypeScript port of every Prescripto page plus doctor and admin areas.

**Commands actually run**
* `mvn test` → 35 tests, 0 failures (unit: slot generation incl. DST, state machines, HMAC; integration on
  PostgreSQL 16: 12-thread concurrent booking, overlap constraint, expiry, webhooks incl. 8-thread duplicate
  delivery, access control).
* `npm run build` → type-check and build OK.
* Manual smoke test (curl + headless Chrome): patient books → `PENDING_PAYMENT` → order → signed webhook →
  `CONFIRMED`/`CAPTURED`; duplicate webhook → `DUPLICATE`; bad signature → 401; another patient → 404;
  patient on admin API → 403; cancel paid → `REFUND_PENDING`. **Day-3 acceptance smoke test passed.**

**Blockers / not verified**
* Docker images were not built (no Docker daemon in the build environment). Needs one run on the owner's laptop.

**Next task**
* Phase 2, highest value first: Testcontainers for the IT suite, then rate limiting, then Razorpay test-mode adapter
  (needs keys) and refund execution.

## 2026-12-22 — Local run, Razorpay Test Mode, refunds, rate limits

* Ran the project on the Windows laptop for the first time. Fixed CRLF in the database init script, port clashes
  (all ports now come from `.env`), and a PostgreSQL deadlock that turned some racing bookings into a 500.
* Razorpay Test Mode adapter with verified webhooks and a server-side payment lookup; background refund worker with
  idempotency keys, backoff and an admin retry. Tested against a stub of Razorpay's API. **Not yet tested against the
  real sandbox**: that needs the owner's test keys.
* Phase 2 started: rate limits on login, registration, booking and payments; integration tests run on Testcontainers.
* 51 backend tests pass.
* Free demo deployment prepared (`render.yaml`, docs/deploy.md). Tested in a container with the free plan's limits
  (512 MB, 0.1 CPU): starts in about 70 s, uses about 225 MB, booking and test payment work. **Not yet deployed.**

## 2026-12-21 — Appointment emails and reminders

* Email outbox (V4 migration), confirmation, reschedule and cancellation emails to patient and doctor, reminders to the
  patient 24 h and 2 h before. Mailpit added to Docker Compose; SMTP settings in `.env`.
* The patient reschedule flow already existed; added the integration tests it was missing.
* 68 backend tests and the frontend build pass. Checked in the running app: book, pay, reschedule, reminder, cancel, with
  every email arriving in Mailpit. **Not tested:** a real SMTP provider.

## 2026-12-22 — Health checks, structured logs and a system page

* Health check for the background jobs, health details for admins only, `/actuator/metrics` behind an admin token.
* Request ids in responses, errors and logs; one log line per request; JSON logs in the Docker image.
* Admin **System** page: health, traffic and response times of the last hour, activity, jobs, queues, busiest endpoints.
* Fixed: unknown URLs, wrong HTTP methods and wrong content types were answered with 500; they now get 404, 405 and 415.
* 80 backend tests and the frontend build pass. Checked in the running app, including with the database stopped.

## 2026-12-22 — Remaining Phase 2 features

* Payment reconciliation job and a circuit breaker around Stripe and Razorpay calls (V5 migration).
* Admin pages **Users** (search, disable, enable) and **Settings** (booking rules, specialties).
* Retention policy (docs/data-retention.md) and the daily job that applies it.
* End-to-end time zone tests with doctors in New York and Auckland, including both clock changes.
* First frontend tests, also run in CI.
* Fixed: a payment that Razorpay already refunded could have confirmed an appointment; the slot picker could show a day twice
  or skip one around a clock change; leave was read in the computer's time zone instead of the doctor's.
* 116 backend and 37 frontend tests pass. Checked in the running app with a browser. **Not tested:** the real Razorpay sandbox,
  and reconciliation against the real Stripe API (only against a stub).

**Next task**
* Put the live demo online (docs/deploy.md); needs the owner's Neon and Render sign-ins.
