# Data retention

What MediQ keeps, for how long, and why. `RetentionJob` applies these rules once a day and shortly after each start.
The periods suit a demo with synthetic data. They are not legal advice: check local law on medical and payment records
before using MediQ with real patients.

| Data | Kept for | Then | Why |
|---|---|---|---|
| Visit reason and cancellation reason (health information) | 365 days after the appointment | Text cleared | Needed for the visit and follow-ups, not later |
| In-app notifications and their delivery records, finished emails, payment webhook events | 90 days | Deleted | Only useful while the appointment is current. Providers repeat a webhook for a few days at most |
| Audit events | 730 days | Deleted | To look into disputes and misuse |
| Patient account that stays disabled | 180 days after it was disabled | Name, email, password, phone, address, date of birth and visit reasons erased | Leaves time to undo a mistake |
| Appointments and payments (times, amounts, statuses) | Not deleted | | Records of what was booked and paid |
| Doctor profiles, active accounts | Until changed or disabled | | In use |

**Deleting a patient on request:** an admin disables the account under **Users**. The data is erased by the job after the
period above. An account with an upcoming appointment is not erased until that appointment is over or cancelled.
An erased account cannot be enabled again, but its email address can be used to register anew.

**Backups** are outside the application: erased data stays in a database backup until the backup itself expires.

## Settings

The periods are under `mediq.retention` in `application.yml`. None may be shorter than 30 days; the backend refuses to start
otherwise, because deleting cannot be undone. `MEDIQ_RETENTION_ENABLED=false` switches the job off. When a run changed
something, it writes one `RETENTION_APPLIED` audit event with the counts.
