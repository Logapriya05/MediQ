# Deploy a free live demo

| Part | Host | Free plan, checked December 2026 |
|---|---|---|
| Frontend | Render static site | Always on |
| Backend | Render web service (Docker) | 512 MB RAM, 0.1 CPU; sleeps after 15 minutes without traffic; 750 hours a month |
| Database | Neon PostgreSQL | 1 GB, 100 compute hours a month, sleeps after 5 minutes idle, does not expire |

Render has a free PostgreSQL too, but it expires after 30 days, so the database is on Neon.
[`render.yaml`](../render.yaml) describes both Render services. Payments use Stripe in **test mode**: the real checkout page with test cards, and no real money.

## 1. Create the database (Neon)

1. Sign up at <https://console.neon.tech> with GitHub.
2. Create a project: name `mediq`, region **AWS Asia Pacific (Singapore)**.
3. Click **Connect**. Turn **Connection pooling off**, choose **Java** in the language list, show the password and copy the string.
   It starts with `jdbc:postgresql://` and its host does **not** contain `-pooler`.

The string contains the database password. Paste it only into Render.

## 2. Create the site and backend (Render)

1. Sign up at <https://dashboard.render.com> with GitHub and give Render access to the `MediQ` repository.
2. Click **New > Blueprint**, connect `MediQ`, and keep the branch `main`.
3. Fill in the three values it asks for:
   * `MEDIQ_DB_URL`: the string from Neon.
   * `MEDIQ_DEMO_PASSWORD`: a new password for the demo accounts. One of them is the admin, so do not reuse a personal
     password or the `Demo@12345` from this public repository.
   * `MEDIQ_STRIPE_SECRET_KEY`: the **test** secret key (`sk_test_...`) from the
     [Stripe Dashboard](https://dashboard.stripe.com/test/apikeys). The backend refuses live keys. To run without Stripe,
     first set `MEDIQ_PAYMENT_PROVIDER` to `fake` and `MEDIQ_FAKE_SIMULATOR_ENABLED` to `"true"` in `render.yaml`.
4. Click **Deploy Blueprint**. The first build takes several minutes. Render generates the JWT secret itself.

## 3. Check it

The current deployment is <https://mediq-web-uttb.onrender.com>, with the backend at <https://mediq-api-0e5s.onrender.com/actuator/health>.

1. Open the `mediq-web` service in Render and click its URL (`https://mediq-web….onrender.com`).
2. Log in as `asha@mediq.demo` with your demo password, book a slot, then **Pay online**. On Stripe's page
   use the test card `4000 0035 6000 0008` (India) or `4242 4242 4242 4242`, any future expiry date and any CVC
   ([all test cards](https://docs.stripe.com/testing)).
   The appointment should become confirmed.

The other demo accounts are listed in the [README](../README.md#demo-accounts-synthetic-only-when-mediq_seed_demo_datatrue).
Merges to `main` redeploy automatically once CI passes.

## What to expect

* **The first visit after a quiet spell is slow.** The backend took about 70 seconds to start in a container limited to
  512 MB and 0.1 CPU, and Render needs time to wake it. The site itself loads at once and shows a "Waking up the demo server" message.
  Open the link a few minutes before showing it to someone.
* **Do not add an uptime pinger.** While the backend is awake its background jobs keep the database awake too, and that
  would use up Neon's 100 hours before the month ends. The demo would then stop until the next month.
* **No emails are sent.** Confirmations and reminders by email are switched off (`MEDIQ_MAIL_ENABLED=false`), because the
  demo has no mail server. In-app notifications work.
* **Old data is deleted.** Once a day, and shortly after each start, a job applies [data-retention.md](data-retention.md),
  for example messages after 90 days. To switch it off, set `MEDIQ_RETENTION_ENABLED=false` under `mediq-api` > **Environment**.
* **Visitors share the demo.** Anyone with the demo password can log in as admin and see names and emails that visitors registered with,
  change the booking rules, and disable the demo doctors and patients. Enable them again under **Users**.
  Do not enter real patient data.

## Stripe webhooks (optional)

Payments work without this step, because the backend asks Stripe for the result when the patient comes back to the site.
If the patient pays and closes the tab, a background job finds the payment within minutes, but only while the backend is awake.
A webhook wakes the backend, so the appointment is confirmed at once. To use one, add an endpoint in the Stripe Dashboard (test mode) for
`https://<mediq-api address>/api/v1/payments/webhooks/stripe` with the events listed in the
[README](../README.md#stripe-test-mode), and put its signing secret in `MEDIQ_STRIPE_WEBHOOK_SECRET` on Render.

## If something goes wrong

| Symptom | Fix |
|---|---|
| Backend log says `MEDIQ_PAYMENT_PROVIDER=stripe needs MEDIQ_STRIPE_SECRET_KEY` | Add the Stripe test key under `mediq-api` > **Environment**. |
| Backend log says `Driver ... claims to not accept jdbcUrl` or `'url' must start with "jdbc"` | `MEDIQ_DB_URL` is not the **Java** string. Copy it again and change it under `mediq-api` > **Environment**. |
| Migration or lock errors in the backend log | The host contains `-pooler`. Turn connection pooling off in Neon and copy the string again. |
| Site loads but data never appears | Under `mediq-web` > **Environment**, `VITE_API_BASE_URL` must be the `mediq-api` URL, starting with `https://` and with no slash at the end. Correct it, then **Manual Deploy**. |
| Browser console shows a CORS error | Under `mediq-api` > **Environment**, set `MEDIQ_CORS_ORIGINS` to the exact address of the site. Also needed for a custom domain. |
| The demo password does not work | It is only used when the empty database is first filled. Changing it in Render later has no effect. To start over, empty the database (Neon **SQL Editor**: `DROP SCHEMA public CASCADE; CREATE SCHEMA public;`, which deletes all data) and restart `mediq-api`. |
