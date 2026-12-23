# Operations: migrate, back up, recover

For hosting see [deploy.md](deploy.md). The commands below were run on 2026-12-22 against PostgreSQL 16 in Docker: a dump was restored
into an empty database, row counts matched, and the backend started on the copy. They have **not** been run against the live Neon database.

## Migrations

* The backend runs new Flyway files when it starts, before it takes traffic. If one fails, PostgreSQL rolls that file back and the backend
  does not start; on Render the previous version keeps running.
* Never edit a file that was already merged. Add the next `V<n>__description.sql`.
* There are no "down" files. To undo a change, add a new migration that reverses it.
* Keep a change compatible with the version before it (add columns first, remove them in a later release), so the code can be rolled back
  alone. V6 only adds an optional column and an index, and V7 only a table, so the previous version still works on them.
* `MigrationIT` builds the schema from an empty database and upgrades a V1 database that holds data.

## Back up

What exists already: Neon keeps the change history of the free plan for 6 hours, up to 1 GB
([Neon docs](https://neon.com/docs/postgres/backup-restore/history-window), checked 2026-12-22). That covers a mistake noticed at once, not one
from last week, and not the loss of the Neon account. So also take a dump before every migration, and once a week if the data matters.

Without a dump, Neon can also hold one manual snapshot on the free plan (Backup & Restore > Create). It does not expire, but it is lost with
the Neon account. The live database has one, taken 2026-12-22 after migration V6. On 2026-12-23 it was restored
into a separate branch (Restore > Multi-step restore, which leaves the live branch unchanged). The row counts of users, appointments, payments,
doctor hours, notifications, audit events and migrations matched the live database. The backend was not started on that copy.

Taking a dump:

```bash
# Connection string from Neon (Connect > connection pooling off > psql). It contains the password: do not commit it.
export SOURCE='postgresql://user:password@host/dbname?sslmode=require'
docker run --rm -e SOURCE -v "$PWD:/out" postgres:16-alpine sh -c \
  'pg_dump "$SOURCE" --format=custom --no-owner --no-privileges --file=/out/mediq-$(date +%Y%m%d).dump'
```

`pg_dump` must not be older than the server; use the matching `postgres:<version>` image. In PowerShell write `$env:SOURCE = '...'` and put
the `docker run` command on one line. Local database: `docker compose exec -T postgres pg_dump -U mediq -Fc --no-owner --no-privileges mediq > mediq.dump` (in Git Bash or
Linux; PowerShell damages binary output).

A dump holds personal data and password hashes. Keep it encrypted, outside the repository, and delete it after 30 days: erased patients
([data-retention.md](data-retention.md)) are still in it.

## Restore

Always into a **new, empty** database, so the damaged one stays available:

```bash
export TARGET='postgresql://user:password@host/new_database?sslmode=require'
docker run --rm -e TARGET -v "$PWD:/in" postgres:16-alpine sh -c \
  'pg_restore --dbname="$TARGET" --no-owner --no-privileges --exit-on-error --single-transaction /in/mediq-YYYYMMDD.dump'
```

1. Check it: `SELECT count(*) FROM appointments;` and `SELECT max(installed_rank) FROM flyway_schema_history;`.
2. Point `MEDIQ_DB_URL` at the new database (Render: `mediq-api` > **Environment**) and restart. Newer migrations run by themselves.
3. Open `/actuator/health` and log in.

After a restore the retention job erases again whatever is due. Accounts that were disabled after the dump are active again: disable them again.

## Which problem, which action

| Problem | Action |
|---|---|
| In-app messages "gave up" on the System page | The reason is in `notification_deliveries.last_error`. Once fixed, repeat them: `UPDATE notification_deliveries SET status = 'PENDING', attempts = 0, next_attempt_at = now() WHERE status = 'FAILED';` |
| New version is broken, data is fine | Render > `mediq-api` > **Rollback** to the last good deploy, then fix on a branch |
| Migration failed | Nothing was changed. Read the backend log, fix the file in a new commit |
| Data deleted or changed by mistake, less than 6 hours ago | Neon [instant restore](https://neon.com/docs/postgres/backup-restore/branch-restore) to a time just before |
| Same, longer ago | Restore the last dump into a new database |
| Payments made after the restore point | They are missing in MediQ but exist at Stripe. Compare with the Stripe dashboard (test mode) and refund there; MediQ only re-checks orders it still knows |
| Secret leaked | Change it in Render and restart. A new `MEDIQ_JWT_SECRET` signs everyone out; for the database, reset the password in Neon first |
