<p align="center"><img src="frontend/public/logo-full.png" alt="MediQ: Care Today. Healthier Tomorrow." height="96"></p>

# MediQ — Doctor Appointment Booking (Java full stack)

MediQ lets patients find approved doctors, see live availability, hold a slot, pay, and get a confirmed
appointment. Doctors manage their weekly hours and leave; admins approve doctors, manage users,
specialties and booking rules, and review an audit log.

It is the Java rewrite of my earlier MERN project *Prescripto* (renamed, new MediQ logo, re-themed from blue to the logo's deep teal and leaf green).
The focus is backend correctness: **a slot can never be double-booked**, appointment and payment states are
explicit state machines, and payments are confirmed **only** by what the provider itself says (a signature-verified webhook or a server-to-server lookup).

![Home](docs/screenshots/home.png)

## Live demo

**<https://mediq-web-uttb.onrender.com>** (free hosting: after a quiet spell the backend needs about a minute to wake up)

Register as a patient with made-up details, pick a doctor and book a slot. **Pay online** opens Stripe's checkout page in test mode:
use the test card `4000 0035 6000 0008`, any future date and any CVC. No real money moves. Please do not enter real health information.

## Stack

| Layer | Choice |
|---|---|
| Backend | Java 21, Spring Boot 3.5, Spring Web, Spring Data JPA, Spring Security (JWT, HS256), Bean Validation |
| Database | PostgreSQL 16, Flyway migrations (`ddl-auto=validate`) |
| Frontend | React 18 + TypeScript, Vite, Tailwind CSS, React Router |
| Tests | JUnit 5, Spring Boot Test, MockMvc, Testcontainers (real PostgreSQL); Vitest and Testing Library for the frontend |
| Dev/CI | Docker Compose (Postgres and Mailpit by default; app containers behind a profile), GitHub Actions |

Architecture: a **modular monolith** (`auth`, `doctor`, `schedule`, `appointment`, `payment`, `notification`,
`audit`, `admin`, `monitoring`, `retention`). See [docs/architecture.md](docs/architecture.md).

## The interesting parts

* **Double-booking is impossible, enforced by PostgreSQL.** `appointments` has an exclusion constraint
  `EXCLUDE USING gist (doctor_id WITH =, tstzrange(start_at, end_at) WITH &&) WHERE (status IN ('PENDING_PAYMENT','CONFIRMED'))`.
  It also blocks *overlapping* ranges of different lengths, not just identical start times. The service still
  re-validates the slot for a friendly error, and maps a constraint violation to `409 SLOT_UNAVAILABLE`.
  A test fires 12 simultaneous bookings for one slot: exactly 1 succeeds. [How it works, with measurements](docs/double-booking.md).
* **Payments:** the server computes the amount; the provider order is created outside any DB transaction;
  the webhook is verified (HMAC-SHA256, constant-time compare) over the raw body, deduplicated with
  `INSERT ... ON CONFLICT DO NOTHING`, amount/currency/order are checked, and only then do states change.
  A late "captured" event for a cancelled/expired appointment never revives it; the payment is refunded instead.
* **Repeating a request is safe:** a booking sent twice with one `Idempotency-Key` (double click, lost answer) returns the first appointment.
* **Refunds** run in a background worker with idempotency keys, exponential backoff and an admin retry, so a slow
  provider never blocks a cancellation and a retry never refunds twice.
* **Lost webhooks are found.** A background job asks the provider about unconfirmed orders and confirms or refunds what it
  finds. A Resilience4j circuit breaker stops calls to a provider that is down.
* **Emails** (confirmation, reschedule, cancellation, and reminders 24 h and 2 h before) go through a transactional
  outbox: the row commits together with the appointment change and a worker sends it with retries, so a mail outage
  never affects a booking. Moving or cancelling an appointment drops its queued reminders.
* **Ownership:** patients see only their appointments, doctors only theirs, and a doctor's schedule is always
  the caller's own (the id comes from the JWT, never from the URL). Non-owners get 404, not 403.
* **Monitoring:** health checks notice a stuck background job, one request id links a response to its log lines, and an
  admin page shows traffic, latency and queues. See [Monitoring](#monitoring).
* **Time zones:** weekly hours are stored in the doctor's local time; every slot is converted to a UTC instant
  for that specific date (DST-safe). All timestamps are `timestamptz`.

## Run it locally (Windows, 8 GB RAM friendly)

Prerequisites: JDK 21, Node 22.12+, Docker Desktop. Maven is not needed: the repo has a wrapper (`mvnw`).

```powershell
# 1. Settings + PostgreSQL + mail catcher (from the repo root)
copy .env.example .env          # macOS/Linux: cp .env.example .env
docker compose up -d

# 2. Backend (new terminal); reads ../.env and seeds synthetic demo data on first start
cd backend
.\mvnw spring-boot:run          # macOS/Linux: ./mvnw spring-boot:run
#   -> http://localhost:8080/actuator/health  returns {"status":"UP"}

# 3. Frontend (new terminal)
cd frontend
npm install
npm run dev
#   -> http://localhost:5173
```

**Port already in use?** Change `MEDIQ_DB_PORT`, `MEDIQ_SERVER_PORT`, `MEDIQ_DEV_PORT` or `MEDIQ_WEB_PORT`, `MEDIQ_MAILPIT_SMTP_PORT` or `MEDIQ_MAILPIT_UI_PORT` in `.env`.
Docker Compose, the backend, the tests and the Vite proxy all read that one file.

Stop: `Ctrl+C` in the backend/frontend terminals, then `docker compose down` (add `-v` to also delete the data).

Everything in containers instead: `docker compose --profile app up -d --build` then open http://localhost:8081 (`MEDIQ_WEB_PORT`)
(needs `MEDIQ_JWT_SECRET` in `.env`).

### Demo accounts (synthetic, only when `MEDIQ_SEED_DEMO_DATA=true`)

Password for all on your machine: `Demo@12345` (from `MEDIQ_DEMO_PASSWORD`). The live demo uses a different one.

| Role | Email |
|---|---|
| Patient | `asha@mediq.demo`, `vikram@mediq.demo` |
| Doctor | `doctor1@mediq.demo` … `doctor6@mediq.demo` |
| Doctor awaiting approval | `newdoctor@mediq.demo` |
| Admin | `admin@mediq.demo` |

Demo flow: log in as a patient, open a doctor, pick a slot, **Book**, then **Pay online** → **Pay (test success)**.
The test checkout asks the backend to send a *signed* webhook through the real webhook code path; the page then
polls until the backend confirms.

### Emails

`docker compose up -d` also starts [Mailpit](https://mailpit.axllent.org), a local inbox that catches everything MediQ
sends: open http://localhost:8025. Nothing leaves your machine. To see a reminder without waiting a day, set
`MEDIQ_REMINDER_HOURS` so that one falls due in a few minutes, restart the backend and book a slot.

To send real emails, fill in the `MEDIQ_MAIL_*` SMTP settings in `.env` (see `.env.example`). Use your own address for
test accounts then: the seeded `*@mediq.demo` addresses do not exist and would bounce.

![Reminder email in Mailpit](docs/screenshots/reminder_email.png)

### Stripe test mode

The default provider is an offline fake. To use Stripe's hosted checkout page instead (no real money moves):

1. Copy the **test** secret key from the [Stripe Dashboard](https://dashboard.stripe.com/test/apikeys).
2. In `.env` set `MEDIQ_PAYMENT_PROVIDER=stripe` and `MEDIQ_STRIPE_SECRET_KEY`. Restart the backend. Live keys are refused at startup.
3. Pay with a [test card](https://docs.stripe.com/testing), such as `4000 0035 6000 0008` (India), any future date and any CVC.

The backend asks Stripe for the result when the patient returns to the site. Webhooks are optional: send
`checkout.session.completed`, `checkout.session.async_payment_succeeded`, `checkout.session.async_payment_failed` and
`checkout.session.expired` to `https://<public-host>/api/v1/payments/webhooks/stripe` and set `MEDIQ_STRIPE_WEBHOOK_SECRET`.

### Razorpay Test Mode

To use Razorpay's sandbox (no real money moves; Razorpay asks for a PAN at sign-up):

1. Razorpay Dashboard, **Test Mode** > Account & Settings > API Keys: generate a key.
2. In `.env` set `MEDIQ_PAYMENT_PROVIDER=razorpay`, `MEDIQ_RAZORPAY_KEY_ID`, `MEDIQ_RAZORPAY_KEY_SECRET` and a random
   `MEDIQ_RAZORPAY_WEBHOOK_SECRET`. Restart the backend. Live keys are refused at startup.
3. Pay with one of [Razorpay's test cards](https://razorpay.com/docs/payments/payments/test-card-details/) or the UPI id `success@razorpay`.

Payments and refunds already work like this on localhost: when checkout closes, the backend asks Razorpay's API for the
result, and the refund worker polls. To also receive **webhooks**, Razorpay needs a public HTTPS URL (it rejects
`localhost`): expose the backend port with a tunnel, then add a webhook in the dashboard for
`https://<public-host>/api/v1/payments/webhooks/razorpay` with the same secret and the events `payment.authorized`,
`payment.captured`, `payment.failed`, `refund.processed` and `refund.failed`.

## Deployment

The [live demo](#live-demo) runs on free hosting from Render and Neon, set up by [render.yaml](render.yaml). Steps: [docs/deploy.md](docs/deploy.md).

## Tests

```bash
cd backend
./mvnw test     # 154 tests: unit + integration against a throwaway PostgreSQL (needs Docker running)
cd ../frontend
npm test        # 73 tests: pages, accessibility, API client, time zones (Vitest, Testing Library)
npm run build   # TypeScript type-check + production build
```

Testcontainers starts and removes the test database, so your demo data is never touched. To use an existing database
instead, set `MEDIQ_TEST_DB_URL` as a real environment variable, for example to the `mediq_test` database that Docker
Compose creates. The tests truncate every table in it.

## Monitoring

Log in as the admin and open **System** (`/admin/system`): health, requests and response times per minute for the last
hour, business activity, background jobs, queues, memory and the busiest endpoints.

![System page](docs/screenshots/admin_system.png)

| URL on the backend | Who | Answers |
|---|---|---|
| `/actuator/health/liveness` | public | Is the process alive? |
| `/actuator/health/readiness` | public | Can it take traffic? Used by Render |
| `/actuator/health` | public; parts only for admins | Is everything it needs working (database, background jobs, disk)? `503` if not |
| `/actuator/metrics` | admin token | Every Micrometer metric, e.g. `/actuator/metrics/hikaricp.connections.active` |

MediQ's own metrics, each with an `outcome` tag: `mediq.bookings` (time and count, including `conflict`), `mediq.payments`, `mediq.webhooks`
(including `duplicate` and `invalid_signature`).

**Logs:** each request writes one line, and every line written while handling it has the same `requestId` and `userId`.
The id is also in the `X-Request-Id` response header and in error bodies, so a reported error can be found in the logs.
Logs are plain text on your machine and JSON ([ECS](https://www.elastic.co/docs/reference/ecs)) in the Docker image; set
`LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs` to see JSON locally. Query strings, request bodies and email addresses are not in the request lines.

## Rate limits

| What | Limit | Counted per |
|---|---|---|
| Login | 20 per minute | IP |
| Wrong passwords | 10 per 15 minutes, cleared by a successful login | account |
| Registration | 10 per hour | IP |
| Booking and rescheduling | 10 per minute | user |
| Payment order / payment sync | 10 / 30 per minute | user |

Exceeding one returns `429 RATE_LIMITED` with a `Retry-After` header.

## API

Base path `/api/v1`. Errors are RFC 7807 Problem Details with a stable `code` (e.g. `SLOT_UNAVAILABLE`).
Full examples: [docs/api-examples.md](docs/api-examples.md). Who may call what: [docs/api-access.md](docs/api-access.md).
OpenAPI: `/v3/api-docs`, with a page to try it at `/swagger-ui/index.html` on the backend.

| Area | Endpoints |
|---|---|
| Auth | `POST /auth/register`, `POST /auth/register-doctor`, `POST /auth/login`, `GET /me`, `PATCH /me` |
| Discovery | `GET /specialties`, `GET /doctors?specialty=&name=&date=&sort=&page=&size=`, `GET /doctors/{id}`, `GET /doctors/{id}/availability?from=&to=` |
| Appointments | `POST /appointments`, `GET /appointments`, `GET /appointments/{id}`, `POST /appointments/{id}/cancel`, `POST /appointments/{id}/reschedule` |
| Payments | `POST /appointments/{id}/payment-order`, `GET /appointments/{id}/payment`, `POST /appointments/{id}/payment/sync`, `POST /payments/webhooks/{provider}` |
| Doctor | `GET/PUT /doctor/schedule`, `GET/POST /doctor/schedule-exceptions`, `DELETE /doctor/schedule-exceptions/{id}`, `GET /doctor/appointments`, `POST /doctor/appointments/{id}/complete`, `POST /doctor/appointments/{id}/no-show`, `GET/PATCH /doctor/profile` |
| Admin | `GET /admin/dashboard`, `GET /admin/doctors`, `POST /admin/doctors/{id}/approve`, `POST /admin/doctors/{id}/reject`, `GET /admin/appointments`, `POST /admin/appointments/{id}/retry-refund`, `GET /admin/audit-events`, `GET /admin/system`, `GET /admin/users?role=&status=&q=`, `POST /admin/users/{id}/disable`, `POST /admin/users/{id}/enable`, `POST /admin/specialties`, `PUT/DELETE /admin/specialties/{id}`, `PUT /admin/booking-policy` |
| Other | `GET /booking-policy`, `GET /notifications`, `POST /notifications/{id}/read`, dev-only `POST /dev/fake-payments/{appointmentId}/simulate` |

## Environment variables

See [.env.example](.env.example). Key ones: `MEDIQ_DB_URL`, `MEDIQ_DB_USER`, `MEDIQ_DB_PASSWORD`,
`MEDIQ_JWT_SECRET` (32+ chars), `MEDIQ_FAKE_WEBHOOK_SECRET`, `MEDIQ_FAKE_SIMULATOR_ENABLED` (`true` only for
local dev and the fake-payment demo), `MEDIQ_PAYMENT_PROVIDER`, `MEDIQ_STRIPE_*`, `MEDIQ_RAZORPAY_*`, `MEDIQ_SEED_DEMO_DATA`, `MEDIQ_PAYMENT_HOLD_MINUTES`, `MEDIQ_CANCEL_CUTOFF_HOURS`, `MEDIQ_CORS_ORIGINS`,
`MEDIQ_MAIL_*`, `MEDIQ_REMINDER_HOURS`, `MEDIQ_APP_URL` (links in emails), `MEDIQ_RETENTION_ENABLED`. An admin can override the hold and cut-off under **Settings**; saved values win.

## Screenshots

| Booking | Test checkout | Confirmed |
|---|---|---|
| ![](docs/screenshots/appointment.png) | ![](docs/screenshots/checkout.png) | ![](docs/screenshots/paid.png) |

| Admin: doctor approval | Doctor: weekly schedule |
|---|---|
| ![](docs/screenshots/admin_doctors.png) | ![](docs/screenshots/doctor_schedule.png) |

| Admin: users | Admin: booking rules and specialties |
|---|---|
| ![](docs/screenshots/admin_users.png) | ![](docs/screenshots/admin_settings.png) |

## Data retention

Old personal data is deleted by a daily job. Rules and periods: [docs/data-retention.md](docs/data-retention.md).

## Limitations

Honest list in [docs/known-limitations.md](docs/known-limitations.md). Highlights: payments are
test mode only (Stripe or Razorpay), refunds are always for the full amount, and rate limits are counted
in memory, so they hold for a single backend instance.

## Project docs

| Document | Content |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Components, main flows, state diagrams, tables |
| [docs/double-booking.md](docs/double-booking.md) | How a slot can never be booked twice, with measurements |
| [docs/code-walkthrough.md](docs/code-walkthrough.md) | What each module does and why |
| [docs/database.md](docs/database.md) | ER diagram and the rules the database enforces |
| [docs/api-access.md](docs/api-access.md) | Who may call each endpoint (checked by a test) |
| [docs/accessibility.md](docs/accessibility.md) | What was checked and fixed, and what was not |
| [docs/operations.md](docs/operations.md) | Migrations, backup and recovery |
| [docs/release-checklist.md](docs/release-checklist.md) | Every requirement with its proof |
| [docs/api-examples.md](docs/api-examples.md) | Requests and responses |
| [docs/deploy.md](docs/deploy.md) | Hosting the demo |
| [DECISIONS.md](DECISIONS.md) | Architecture decisions and alternatives |
| [DAILY_LOG.md](DAILY_LOG.md) | What was done when, and what was tested |
