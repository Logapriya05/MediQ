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

## 2026-12-22 — Live demo and Stripe test checkout

* The demo is online: https://mediq-web-uttb.onrender.com (Render and Neon). Merges to `main` redeploy it after CI passes.
* Stripe's test checkout page replaces the fake payment on the live site.

## 2026-12-22 — Documentation for handoff

* Added docs/double-booking.md, docs/code-walkthrough.md, state diagrams, a migration table and ADR-022 (the per-doctor lock).
* README and the other docs now match the live site and Stripe.
* Measured the booking safeguards in a scratch copy, 40 rounds of 12 simultaneous bookings: 0 double bookings with the real code, 40 of 40
  rounds double-booked with both the lock and the constraint removed.
* Ran the documented start commands (`docker compose up -d`, `./mvnw spring-boot:run`) and a smoke test with curl and fake payments:
  book → same slot again `409` → order → forged webhook `401` → signed webhook confirms → same webhook `DUPLICATE` → other patient `404` →
  patient on admin API `403` → reschedule → cancel → refunded. **Passed.**
* No application code changed. Last CI run on `main` (8461c0a): 116 backend and 37 frontend tests passed.
* The live backend answers and accepts requests from the live site's address.

**Next task**
* Pay once with a Stripe test card on the live site and check that the appointment is confirmed. **Not verified yet.**

## 2026-12-22 — Release checklist

* Compared the project with the implementation checklist and closed the gaps: safe repeats of a booking (V6), date search by real free slots,
  name search and sorting, metrics for bookings, payments and webhooks, OpenAPI, tested access table, ER diagram, backup and recovery,
  warnings when leave or new hours affect bookings, audit of admin reads, appointment details page, cancel dialog, keyboard access.
* Fixed: a booking made at the same moment as new leave could end up inside it.
* Upgraded React Router, Vite, Vitest and jsdom: `npm audit` went from 9 findings (3 critical, 3 high) to 0. Needs Node 22.12 or newer.
* 136 backend and 43 frontend tests pass. All three roles checked in the running app with a browser, with simulated payments. A backup was restored
  into an empty database and the backend started on it.
* **Not tested:** backup against the live Neon database; a full Stripe payment on the live site. Java libraries were not scanned for known vulnerabilities.

## 2026-12-23 — Stronger payments

* The Stripe page is closed before a slot is released, and a payment made in the last seconds still confirms the appointment (ADR-027).
* Fixed: a patient whose Stripe page had expired could not pay again; a repeated click could reopen the payment page of a cancelled or
  expired appointment; a refund already made in the Stripe dashboard ended as "refund failed".
* The site keeps checking after a network error, says at once when a late payment is refunded, and still checks after a new login.
* 146 backend and 46 frontend tests pass. **Not tested:** the real Stripe API, only a stub of it.

## 2026-12-23 — Safe repeats when creating a Stripe page

* Creating a Stripe checkout page now sends an idempotency key, so a repeat after a lost answer does not create a second page. A click that
  meets another one still being answered waits for it.
* Corrected the test counts in the README and the outdated "Known gap" in docs/double-booking.md.
* 148 backend and 46 frontend tests pass. **Not tested:** the real Stripe API, only a stub of it.

## 2026-12-23 — Message delivery, doctor approval, accessibility

* In-app messages have a delivery status and are repeated after a failure (migration V7). Doctor functions need an admin's approval.
* Accessibility audit of 37 screens and fixes: [docs/accessibility.md](docs/accessibility.md).
* 154 backend and 73 frontend tests pass. **Not tested:** a real screen reader.

## 2026-12-23 — Spring Boot 4.1

* Moved from Spring Boot 3.5.16 to 4.1.4, which closes the remaining known Spring vulnerabilities (ADR-028).
* 105 API calls sent to the old and the new version, on copies of one database, gave the same answers apart from the differences in ADR-028.
* 154 backend tests pass. **Not tested:** the real Stripe API, only a stub of it.
