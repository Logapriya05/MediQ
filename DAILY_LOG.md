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
