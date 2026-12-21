# Known limitations (honest list)

Implemented and tested is listed in the README. These are **not** done yet:

* **Live payments.** Razorpay works in Test Mode only; live keys are refused at startup.
* **Partial refunds** are not supported. A partial refund made in the Razorpay dashboard is audited but not shown.
* **Provider reconciliation.** An order is checked with Razorpay when checkout closes. If the browser is closed first
  AND the webhook never arrives, nothing re-checks that order on a schedule.
* **Rate limiting** on login, registration, booking and payment initiation is not implemented.
* **Testcontainers.** Integration tests use a local PostgreSQL database (`mediq_test`) instead of
  Testcontainers, because this was built in an environment without Docker. CI uses a PostgreSQL service container.
* **Docker images** (`backend/Dockerfile`, `frontend/Dockerfile`, `--profile app`) were written but not built
  in the development environment (no Docker daemon there). The default `docker compose up -d` (PostgreSQL only)
  uses the stock `postgres:16-alpine` image.
* **Token lifecycle.** Access tokens only (2 h); no refresh tokens or server-side revocation. The token is kept
  in `localStorage`.
* **Profile photos.** Doctor photos are static demo images; there is no upload feature (the old Prescripto app
  used Cloudinary).
* **Notifications** are in-app records only; no email/SMS.
* **Rescheduling** is limited to 2 times and to patients; doctor-initiated reschedule is not implemented.
* **Admin** can approve/reject doctors and view/cancel appointments; editing specialties, disabling users and
  appointment-policy settings are not implemented.
* **DST edge cases**: slots in a DST gap are skipped and ambiguous times use the earlier offset (unit-tested),
  but there are no end-to-end tests with non-IST doctors yet.
* **Retention policy** for appointment data is not defined; demo data is synthetic.
* **Frontend tests**: none yet (only the TypeScript type-check and production build).
