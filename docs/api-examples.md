# API examples

Real requests and responses captured from a local run (demo data, `Asia/Kolkata` doctors).
Base URL `http://localhost:8080/api/v1`. Errors use RFC 7807 Problem Details with a `code`.

## Log in

```bash
curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"asha@mediq.demo","password":"Demo@12345"}'
```
```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
  "tokenType": "Bearer",
  "expiresInSeconds": 7200,
  "user": { "id": 2, "email": "asha@mediq.demo", "fullName": "Asha Raman", "role": "PATIENT", "...": "..." }
}
```
Use it as `Authorization: Bearer <accessToken>` below (`$TOKEN`).

## Availability (public)

```bash
curl -s "http://localhost:8080/api/v1/doctors/6/availability?from=2026-12-23&to=2026-12-23"
```
```json
{
  "doctorId": 6,
  "timezone": "Asia/Kolkata",
  "slots": [
    { "startAt": "2026-12-23T04:30:00Z", "endAt": "2026-12-23T05:00:00Z" },
    { "startAt": "2026-12-23T05:00:00Z", "endAt": "2026-12-23T05:30:00Z" }
  ]
}
```
`04:30Z` is 10:00 in Asia/Kolkata. `from`/`to` are dates in the doctor's zone (max 14 days).

## Book a slot

```bash
curl -s -X POST http://localhost:8080/api/v1/appointments -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"doctorId":6,"startAt":"2026-12-23T04:30:00Z","reason":"Skin rash"}'
```
`201 Created`
```json
{
  "id": 4, "doctorId": 6, "doctorName": "Dr. Kavya Reddy", "doctorSpecialty": "Dermatologist",
  "doctorTimezone": "Asia/Kolkata", "patientId": 2, "patientName": "Asha Raman",
  "startAt": "2026-12-23T04:30:00Z", "endAt": "2026-12-23T05:00:00Z",
  "status": "PENDING_PAYMENT", "reason": "Skin rash", "fee": 600.0, "currency": "INR",
  "expiresAt": "2026-12-21T19:10:06.576Z", "paymentStatus": null, "rescheduleCount": 0
}
```
The fee comes from the doctor's profile; the client cannot send a price.

Add `-H 'Idempotency-Key: <random text>'` to make a repeat safe: the same key returns the same appointment with `200` instead of `201`.
The same key for another slot or doctor is `409 IDEMPOTENCY_KEY_REUSED`.

Booking the same slot again without that key (any patient):
```json
{ "type": "about:blank", "title": "Conflict", "status": 409,
  "detail": "This slot is no longer available", "instance": "/api/v1/appointments", "code": "SLOT_UNAVAILABLE" }
```

Validation error (`{}` body):
```json
{ "title": "Bad Request", "status": 400, "detail": "Request validation failed", "code": "VALIDATION_FAILED",
  "errors": { "startAt": "must not be null", "doctorId": "must not be null" } }
```

## Create a payment order

```bash
curl -s -X POST http://localhost:8080/api/v1/appointments/4/payment-order \
  -H "Authorization: Bearer $TOKEN" -H 'Idempotency-Key: appt-4'
```
```json
{ "id": 4, "appointmentId": 4, "provider": "fake", "providerOrderId": "order_fake_21463ba562de4f84aa3c",
  "amount": 600.0, "currency": "INR", "status": "PENDING" }
```
Repeating the call with the same `Idempotency-Key` returns the same order. With Stripe, the answer also has a `checkoutUrl`:
the browser goes there to pay.

After the patient comes back, the browser asks the backend to check. It sends no payment data; the backend asks the provider:

```bash
curl -s -X POST http://localhost:8080/api/v1/appointments/4/payment/sync -H "Authorization: Bearer $TOKEN"
```
The answer is the payment as above. Its `status` stays `PENDING` until the provider reports the payment as captured.

## Provider webhook (what the payment provider sends)

```bash
BODY='{"id":"evt_doc_1","type":"payment.captured","data":{"orderId":"order_fake_21463ba562de4f84aa3c","paymentId":"pay_123","amountMinor":60000,"currency":"INR"}}'
SIG=$(printf '%s' "$BODY" | openssl dgst -sha256 -hmac "$MEDIQ_FAKE_WEBHOOK_SECRET" | awk '{print $2}')
curl -s -X POST http://localhost:8080/api/v1/payments/webhooks/fake \
  -H 'Content-Type: application/json' -H "X-MediQ-Signature: $SIG" -d "$BODY"
```
| Case | Response |
|---|---|
| First delivery | `200 {"outcome":"PROCESSED","detail":"Payment captured, appointment confirmed"}` |
| Same event again | `200 {"outcome":"DUPLICATE","detail":"Event already received"}` |
| Wrong signature | `401 {"code":"INVALID_SIGNATURE", ...}` |
| Wrong amount/currency | `200 {"outcome":"REJECTED","detail":"Amount or currency mismatch"}` (recorded, no state change) |
| Capture after cancel/expiry | `200 {"outcome":"PROCESSED","detail":"Late payment; refund pending"}` |

Duplicates and rejections answer 200 so the provider stops retrying; the outcome is stored in
`payment_webhook_events`.

## Reschedule

```bash
curl -s -X POST http://localhost:8080/api/v1/appointments/4/reschedule -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"newStartAt":"2026-12-25T05:00:00Z"}'
```
`200` with the appointment: new `startAt` and `endAt`, same `status`, `rescheduleCount` 1. When the rules do not allow it, the answer is `409`:
`SLOT_UNAVAILABLE`, `RESCHEDULE_WINDOW_CLOSED` (by default less than 2 hours before the start) or `RESCHEDULE_LIMIT_REACHED` (by default after 2 moves).

## Check status, then cancel

```bash
curl -s http://localhost:8080/api/v1/appointments/4/payment -H "Authorization: Bearer $TOKEN"
# {"id":4,"appointmentId":4,"provider":"fake","providerOrderId":"order_fake_...","amount":600.00,"currency":"INR","status":"CAPTURED",...}

curl -s -X POST http://localhost:8080/api/v1/appointments/4/cancel -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"reason":"Feeling better"}'
# status CANCELLED, paymentStatus REFUND_PENDING (REFUNDED a few seconds later)
```

## Access control examples

| Request | Result |
|---|---|
| Another patient's `GET /appointments/4` | `404 NOT_FOUND` (existence not revealed) |
| Patient `GET /admin/dashboard` | `403 FORBIDDEN` |
| No token on `GET /appointments` | `401 UNAUTHORIZED` |
| Patient `PUT /doctor/schedule` | `403 FORBIDDEN` |

## Doctor: replace weekly schedule

```bash
curl -s -X PUT http://localhost:8080/api/v1/doctor/schedule -H "Authorization: Bearer $DOCTOR_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"rules":[{"weekday":1,"startTime":"09:00","endTime":"12:00","slotDurationMinutes":20}]}'
```
Overlapping blocks on the same day return `400 OVERLAPPING_SCHEDULE`.

## Admin: users, specialties and booking rules

```bash
curl -s "http://localhost:8080/api/v1/admin/users?role=PATIENT&q=vikram" -H "Authorization: Bearer $ADMIN_TOKEN"
curl -s -X POST http://localhost:8080/api/v1/admin/users/3/disable -H "Authorization: Bearer $ADMIN_TOKEN"
curl -s -X POST http://localhost:8080/api/v1/admin/specialties -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H 'Content-Type: application/json' -d '{"name":"Cardiologist"}'
curl -s -X PUT http://localhost:8080/api/v1/admin/booking-policy -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H 'Content-Type: application/json' -d '{"paymentHoldMinutes":20,"cancellationCutoffHours":2,"maxReschedules":2}'
```
| Case | Response |
|---|---|
| Disabled user's old token | `401 UNAUTHORIZED` |
| Disabled user logs in | `403 ACCOUNT_DISABLED` |
| Disable an admin | `409 ADMIN_PROTECTED` |
| Delete a specialty that doctors use | `409 SPECIALTY_IN_USE` |
| Same name in other capitals | `409 SPECIALTY_EXISTS` |
