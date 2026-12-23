# Release checklist

Checked on 2026-12-22 against the code of this version. "Proof" names the test or file that shows it. Test classes are under `backend/src/test`.

**Still open**

* A complete card payment on Stripe's test page on the live site. Stripe is tested against a stub of its API. The only payment in the live
  database (checked 2026-12-23) is from the simulator, before Stripe was switched on: payment captured, appointment confirmed.
* Three known Spring Framework 6.2.19 vulnerabilities stay open: CVE-2026-59281, CVE-2026-47890 and CVE-2026-47884. The
  6.2 fixes are for paying customers only; the free fix is Spring Framework 7.0.9, which means moving to Spring Boot 4.
  They need HTML form errors, server-sent event fragments and `XsltView`, and MediQ's JSON API uses none of these.

The Java libraries were scanned on 2026-12-22 against the OSV database: 25 findings, 22 of them fixed by the version
overrides in `backend/pom.xml`. `npm audit` reports none for the frontend.

## Roles and journeys

| Requirement | Proof |
|---|---|
| Patient registers, searches, books, pays, reschedules, cancels, sees history | Run in a browser with simulated payments; `booking.test.tsx` |
| Doctor manages profile, hours, leave and own appointments | Same run; `ScheduleImpactIT` |
| Admin approves doctors, manages users and specialties, reads the audit log | Same run; `AdminManagementIT` |
| Role and ownership rules for each endpoint | [api-access.md](api-access.md), checked by `ApiAccessIT` |
| Patient A cannot reach patient B, doctor A cannot reach doctor B | `AccessControlIT`, `RescheduleIT` |
| Admin access is explicit and audited, including reading patient data | `UserAdminService.list`, `AppointmentService.listAll` and `get` |

## Architecture

| Requirement | Proof |
|---|---|
| Modular monolith: auth and patient profiles, doctor, schedule, appointment, payment, notification, audit, admin | [architecture.md](architecture.md), ADR-001 |
| Thin controllers, rules in services, database as source of truth | [code-walkthrough.md](code-walkthrough.md) |
| No provider call inside a transaction | `PaymentService.createOrder`, `RefundService.process`, ADR-006 |
| Notifications never undo a booking | `InAppNotificationIT`, `AppointmentEmailIT` |
| Delivery status, retries and error of each in-app message and email | `InAppNotificationIT`, `AppointmentEmailIT`; counts on the admin page **System** |

## Security and privacy

| Requirement | Proof |
|---|---|
| BCrypt, signed tokens valid for 2 hours, disabled accounts stop at once | `AuthService`, `JwtService`, `AdminManagementIT` |
| Rate limits for login, registration, booking, payment | `RateLimitIT` |
| Validation; no mass assignment | Request records contain only fields the caller may set |
| Doctor approval before patients can see or book | `AccessControlIT` |
| Doctor functions only after approval: schedule, leave, appointments, profile changes | `AccessControlIT`. A pending or rejected doctor can only read the own profile |
| License reference only for admins | `DoctorDtos` |
| No health text in logs, audit, emails or admin views | `MonitoringIT`, `AccessControlIT`, `EmailTemplates` |
| HTTPS, secrets outside Git, made-up demo data | [deploy.md](deploy.md), `.env.example`, `DemoDataSeeder` |
| Retention and deletion | [data-retention.md](data-retention.md), `RetentionJobIT` |

## Doctors and schedules

| Requirement | Proof |
|---|---|
| Search by specialty, name and date with a really free slot; paging; fixed sort orders | `DoctorSearchIT` |
| Weekly rules, slot length, leave, holidays, blocked time | `SlotGeneratorTest` |
| Time zones, clock changes, day boundaries | `TimeZoneIT`, `SlotGeneratorTest` |
| Past times and times outside the schedule are refused | `ConcurrentBookingIT`, `SlotGeneratorTest` |
| Schedule changes do not silently affect confirmed appointments | `ScheduleImpactIT` |
| Availability query limited to 14 days and indexed | `ScheduleService.availability`, `V1__core_schema.sql` |

## Appointments and booking

| Requirement | Proof |
|---|---|
| State machine; illegal moves refused | `StateMachineTest`, diagram in [architecture.md](architecture.md) |
| Who may trigger each move | [api-access.md](api-access.md); confirming and expiring are done by the system only |
| Cancellation stores reason, actor and time | `Appointment.cancel` |
| Unpaid holds expire; a late payment never revives them | `ConcurrentBookingIT`, `PaymentWebhookIT` |
| Reschedule: free slot, limit, cut-off | `RescheduleIT` |
| Simultaneous bookings: exactly one succeeds, others get `409` | `ConcurrentBookingIT`, [double-booking.md](double-booking.md) |
| Overlaps with different lengths refused by the database | `ConcurrentBookingIT` |
| Repeated request returns the first appointment | `BookingIdempotencyIT` |

## Payments

| Requirement | Proof |
|---|---|
| Provider interface; fake provider in tests; CI has no real keys | `PaymentProvider`, `ci.yml` |
| Server sets the amount; order creation can be repeated | `PaymentWebhookIT` |
| Signature, amount, currency and order checked | `PaymentWebhookIT`, `StripePaymentIT`, `RazorpayPaymentIT` |
| Duplicate, simultaneous, late and out-of-order events | `PaymentWebhookIT` |
| Lost webhook, provider timeout, reconciliation | `StripePaymentIT`, `RazorpayPaymentIT`, `ProviderCircuitBreakerTest` |
| Refunds happen once and can be retried | `RazorpayPaymentIT`, `StripePaymentIT` |
| Nobody can pay for a released slot; a last-second payment still counts | `StripePaymentIT` (page closed before release) |
| An expired payment page is replaced; simultaneous clicks share one payment | `StripePaymentIT` |
| Creating a Stripe page twice within a short window gives one page | `StripePaymentIT` (idempotency key) |
| No card data | Cards are typed on the provider's page; no column exists for them ([database.md](database.md)) |

## Database, API, frontend

| Requirement | Proof |
|---|---|
| Flyway from an empty database, and upgrade with data | `MigrationIT` |
| Constraints, indexes, decimal money with currency, UTC | [database.md](database.md) |
| OpenAPI, consistent errors, paging | `/v3/api-docs`, `ApiAccessIT`, `GlobalExceptionHandler` |
| Conflict refreshes the free times; the payment redirect proves nothing | `booking.test.tsx` |
| Loading, empty and error states; keyboard use of menus and dialogs | `booking.test.tsx`, `management.test.tsx`, `access.test.tsx` |
| Accessible forms and validation | [accessibility.md](accessibility.md), `accessibility.test.tsx`. Not tried with a real screen reader |

`appointment_slots` from the suggested tables does not exist on purpose: the appointment row is the reservation (ADR-002).

## Operations

| Requirement | Proof |
|---|---|
| Docker Compose with health check, Dockerfiles, `.env.example` | Repository root |
| CI builds and tests both parts | `.github/workflows/ci.yml` |
| Health endpoint, JSON logs with a request id | `MonitoringIT` |
| Metrics: booking conflicts and time, payment results, webhook duplicates and failures | `BusinessMetricsIT`, admin page **System** |
| Deployment, migration, backup, recovery | [deploy.md](deploy.md), [operations.md](operations.md); live snapshot restored into a separate branch, row counts matched |
| Decisions and diagrams match the code | [DECISIONS.md](../DECISIONS.md), [architecture.md](architecture.md), [database.md](database.md) |
