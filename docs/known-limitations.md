# Known limitations (honest list)

Implemented and tested is listed in the README. These are **not** done yet:

* **Live payments.** Stripe and Razorpay work in test mode only; live keys are refused at startup.
* **Partial refunds** are not supported. A partial refund made in the Razorpay dashboard is audited but not shown;
  refunds made in the Stripe dashboard are not noticed.
* **Provider reconciliation.** An order is checked with the provider when checkout closes. If the browser is closed first
  AND the webhook never arrives, nothing re-checks that order on a schedule.
* **Rate limits** are counted in memory: each backend instance keeps its own count and a restart clears it. Running
  several instances needs a shared store such as Redis. Because wrong passwords are counted per account, someone can
  deliberately keep an account locked for up to 15 minutes at a time.
* **Monitoring** keeps its numbers in memory: per instance and cleared by a restart. There are no alerts, and no Prometheus
  or Grafana; Micrometer is already in place, so adding the Prometheus registry is the next step.
* **Token lifecycle.** Access tokens only (2 h); no refresh tokens or server-side revocation. The token is kept
  in `localStorage`.
* **Profile photos.** Doctor photos are static demo images; there is no upload feature (the old Prescripto app
  used Cloudinary).
* **Email** was tested against Mailpit only, not a real SMTP provider. Addresses are not verified at registration and
  there is no opt-out, so add both before sending to real users. An email can arrive twice if the app stops between
  the mail server accepting it and the result being stored. No SMS.
* **Rescheduling** is limited to 2 times and to patients; doctor-initiated reschedule is not implemented.
* **Admin** can approve/reject doctors and view/cancel appointments; editing specialties, disabling users and
  appointment-policy settings are not implemented.
* **DST edge cases**: slots in a DST gap are skipped and ambiguous times use the earlier offset (unit-tested),
  but there are no end-to-end tests with non-IST doctors yet.
* **Retention policy** for appointment data is not defined; demo data is synthetic.
* **Frontend tests**: none yet (only the TypeScript type-check and production build).
