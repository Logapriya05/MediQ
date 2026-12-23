# Who may call what

All paths start with `/api/v1`. `ApiAccessIT` reads this table and calls every endpoint as nobody, patient, doctor and admin, so the build
fails when a row is missing or wrong. The live description of requests and responses is at `/swagger-ui/index.html` on the backend.

* **everyone**: no token needed.
* **signed in**: any role. The last column says which records the caller can reach.
* **provider**: no token; the payment provider's signature is checked instead.
* Without a token the answer is `401`, with the wrong role `403`. Somebody else's record answers `404`, so ids are not confirmed.
* The caller's id always comes from the token. No endpoint takes "my" user id from the request.

## Accounts

| Endpoint | Access | Ownership and limits |
|---|---|---|
| `POST /auth/register` | everyone | Creates patients only; the role cannot be sent |
| `POST /auth/register-doctor` | everyone | Starts as `PENDING`: not listed, not bookable and without doctor functions until an admin approves |
| `POST /auth/login` | everyone | Same error for unknown email and wrong password; disabled accounts are refused |
| `GET /me` | signed in | Own account |
| `PATCH /me` | signed in | Own account; email, role and status cannot be changed |
| `GET /notifications` | signed in | Own notifications |
| `POST /notifications/{id}/read` | signed in | Own notification |

## Finding a doctor

| Endpoint | Access | Ownership and limits |
|---|---|---|
| `GET /specialties` | everyone | |
| `GET /doctors` | everyone | Approved, active doctors. No email, no license reference |
| `GET /doctors/{doctorId}` | everyone | Same |
| `GET /doctors/{doctorId}/availability` | everyone | Free times only, never who booked the others. At most 14 days per call |
| `GET /booking-policy` | signed in | |

## Appointments and payments

| Endpoint | Access | Ownership and limits |
|---|---|---|
| `POST /appointments` | patient | For themselves |
| `GET /appointments` | patient | Own appointments |
| `GET /appointments/{id}` | signed in | Patient: own. Doctor: with them. Admin: all, without the visit reason, and audited |
| `POST /appointments/{id}/cancel` | signed in | Same people. Patients only before the cut-off |
| `POST /appointments/{id}/reschedule` | patient | Own appointment, before the cut-off, limited number of times |
| `POST /appointments/{appointmentId}/payment-order` | patient | Own appointment; the server sets the amount |
| `GET /appointments/{appointmentId}/payment` | signed in | Whoever may see the appointment |
| `POST /appointments/{appointmentId}/payment/sync` | patient | Own appointment |
| `POST /payments/webhooks/{provider}` | provider | Signature over the raw body; each event counts once |
| `POST /dev/fake-payments/{appointmentId}/simulate` | patient | Own appointment. Local only: does not exist when `MEDIQ_FAKE_SIMULATOR_ENABLED=false`, as on the live demo |

## Doctors

Only for approved doctors (`ApprovedDoctorInterceptor`). While the profile is pending or rejected, everything here except reading the own
profile answers `403 DOCTOR_NOT_APPROVED`, and so do `GET /appointments/{id}` and `cancel` for that doctor. `AccessControlIT` checks it.

| Endpoint | Access | Ownership and limits |
|---|---|---|
| `GET /doctor/profile` | doctor | Own profile |
| `PATCH /doctor/profile` | doctor | About text, fee, address, accepting bookings. Not specialty, license or approval |
| `GET /doctor/schedule` | doctor | Own hours |
| `PUT /doctor/schedule` | doctor | Own hours |
| `GET /doctor/schedule-exceptions` | doctor | Own leave |
| `POST /doctor/schedule-exceptions` | doctor | Own leave |
| `DELETE /doctor/schedule-exceptions/{id}` | doctor | Own leave |
| `GET /doctor/appointments` | doctor | Appointments with them |
| `POST /doctor/appointments/{id}/complete` | doctor | With them, confirmed and started |
| `POST /doctor/appointments/{id}/no-show` | doctor | With them, confirmed and started |

## Admin

Every change below is written to the audit log. So is each look at the user list, the appointment list or one appointment.

| Endpoint | Access | Ownership and limits |
|---|---|---|
| `GET /admin/dashboard` | admin | Counts only |
| `GET /admin/doctors` | admin | Includes email and license reference |
| `POST /admin/doctors/{doctorId}/approve` | admin | |
| `POST /admin/doctors/{doctorId}/reject` | admin | |
| `GET /admin/appointments` | admin | Without the visit reason |
| `POST /admin/appointments/{appointmentId}/retry-refund` | admin | Only a refund that failed |
| `GET /admin/audit-events` | admin | |
| `GET /admin/users` | admin | |
| `POST /admin/users/{userId}/disable` | admin | Not other admins |
| `POST /admin/users/{userId}/enable` | admin | Not erased accounts |
| `POST /admin/specialties` | admin | |
| `PUT /admin/specialties/{id}` | admin | |
| `DELETE /admin/specialties/{id}` | admin | Only if no doctor uses it |
| `PUT /admin/booking-policy` | admin | Within fixed limits |
| `GET /admin/system` | admin | Numbers only, no personal data |

Outside `/api/v1`: `/actuator/health` answers everyone with `UP` or `DOWN`, the rest of `/actuator` needs an admin, and `/v3/api-docs` and
`/swagger-ui` are open because they describe the API and hold no data.
