# Known limitations (honest list)

Implemented and tested is listed in the README. These are **not** done yet:

* **Live payments.** Stripe and Razorpay work in test mode only; live keys are refused at startup.
* **Real Stripe payments.** The Stripe adapter, refunds and reconciliation are tested against a stub of Stripe's API. The live demo uses
  Stripe's test mode, but a complete card payment there has not been confirmed yet.
* **Partial refunds** are not supported. A partial refund made in the Razorpay dashboard is audited but not shown;
  a refund made in the Stripe dashboard is only noticed when the appointment is cancelled later (it is then not refunded twice).
* **Real Razorpay sandbox.** The adapter, webhooks, refunds and reconciliation are tested against a stub of Razorpay's API.
  They have not been run against the real sandbox, which needs the owner's test keys.
* **Reconciliation** asks about orders for 24 hours. If creating an order times out, the provider may keep an unused order
  (at Stripe only when the next click comes in a later two-minute window);
  nobody can pay it, so it is not cleaned up.
* **Rate limits** are counted in memory: each backend instance keeps its own count and a restart clears it. Running
  several instances needs a shared store such as Redis. Because wrong passwords are counted per account, someone can
  deliberately keep an account locked for up to 15 minutes at a time.
* **Monitoring** keeps its numbers in memory: per instance and cleared by a restart. There are no alerts, and no Prometheus
  or Grafana; Micrometer is already in place, so adding the Prometheus registry is the next step.
* **Token lifecycle.** Access tokens only (2 h); no refresh tokens. Disabling an account stops its tokens at once, but
  logging out only removes the token from the browser. The token is kept in `localStorage`.
* **Profile photos.** Doctor photos are static demo images; there is no upload feature (the old Prescripto app
  used Cloudinary).
* **Email** was tested against Mailpit only, not a real SMTP provider. Addresses are not verified at registration and
  there is no opt-out, so add both before sending to real users. An email can arrive twice if the app stops between
  the mail server accepting it and the result being stored. No SMS.
* **Leave and new hours keep existing appointments.** The doctor is told how many are affected and decides; nothing is cancelled or moved automatically.
* **Doctor search by date** computes free slots in the backend for every doctor who works that day. Fine for hundreds of doctors; thousands would need stored slots.
* **Rescheduling** is for patients only; doctor-initiated reschedule is not implemented.
* **Admin accounts** cannot be created or disabled in the app, only in the database. Disabling a user leaves their booked
  appointments in place; an admin cancels them separately.
* **DST edge cases**: slots in a DST gap are skipped, and a local hour that happens twice is offered once (the first one).
* **Data retention** periods suit a demo and were not checked against medical-records law. Patients cannot delete their own
  account; an admin disables it (see [data-retention.md](data-retention.md)).
* **Accessibility** was checked with tools, a keyboard and measurements, not with a real screen reader. A login ends after 2 hours without
  a warning. See [accessibility.md](accessibility.md).
* **Withdrawing a doctor's approval** closes their appointments to them but cancels nothing. An admin cancels what should not take place.
* **Frontend tests** run in a simulated browser (jsdom) with a scripted backend. There is no automated test of the real
  frontend and backend together, and styling is not tested.
